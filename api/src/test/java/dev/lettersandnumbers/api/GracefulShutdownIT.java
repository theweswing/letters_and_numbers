package dev.lettersandnumbers.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * docs/03-ROADMAP.md M2: "Graceful shutdown drains in-flight submits; readiness fails before the
 * app stops accepting work." Spring Boot's graceful-shutdown lifecycle (wired via {@code
 * server.shutdown=graceful} in {@code application.yml}) is what's under test, not application code
 * — but non-negotiable #9 in CLAUDE.md is exactly this behaviour, and it has never been exercised
 * end to end until now.
 *
 * <p>Boots its own {@link ConfigurableApplicationContext} via {@link SpringApplicationBuilder}
 * rather than {@code @SpringBootTest}: this test's whole point is destroying the context mid-test,
 * and doing that to one Spring's {@code TestContext} framework thinks it still owns and might reuse
 * causes exactly the confusing "LifecycleProcessor not initialized" noise you'd expect from
 * fighting that framework instead of working around it. A self-managed context sidesteps it.
 *
 * <p>{@code context.close()} drives the same {@code SmartLifecycle} shutdown path a real {@code
 * SIGTERM} would: it stops the connector from accepting new work first, waits (up to {@code
 * spring.lifecycle.timeout-per-shutdown-phase}) for in-flight requests to finish, then stops the
 * server.
 */
class GracefulShutdownIT {

  private static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

  static {
    POSTGRES.start();
  }

  @AfterAll
  static void stopContainer() {
    POSTGRES.stop();
  }

  @Test
  void inFlightRequestsCompleteAndNewOnesAreRefusedOnceShutdownFinishes() throws Exception {
    // Command-line-style args, not .properties(...): the latter registers "default properties"
    // — the *lowest*-precedence source — which application.yml's own (defaulted) values for
    // these same keys would still win over, silently reconnecting to the wrong database.
    ConfigurableApplicationContext context =
        new SpringApplicationBuilder(LettersAndNumbersApplication.class)
            .run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword());

    try {
      exerciseShutdown(context);
    } finally {
      // Already closed by exerciseShutdown in the success path; harmless no-op if it wasn't
      // reached (e.g. an assertion failed first).
      if (context.isActive()) {
        context.close();
      }
    }
  }

  private void exerciseShutdown(ConfigurableApplicationContext context) throws Exception {
    int port = Integer.parseInt(context.getEnvironment().getProperty("local.server.port", "0"));
    HttpClient client = HttpClient.newHttpClient();
    URI healthUri = URI.create("http://localhost:" + port + "/api/v1/actuator/health");
    int concurrentRequests = 20;
    CountDownLatch aboutToSend = new CountDownLatch(concurrentRequests);

    ExecutorService pool = Executors.newFixedThreadPool(concurrentRequests);
    List<Callable<Integer>> calls =
        IntStream.range(0, concurrentRequests)
            .<Callable<Integer>>mapToObj(
                i ->
                    () -> {
                      HttpRequest request = HttpRequest.newBuilder(healthUri).GET().build();
                      aboutToSend.countDown();
                      HttpResponse<String> response = client.send(request, BodyHandlers.ofString());
                      return response.statusCode();
                    })
            .toList();

    List<Future<Integer>> futures = calls.stream().map(pool::submit).toList();
    assertThat(aboutToSend.await(5, TimeUnit.SECONDS))
        .as("every worker should have reached its request before shutdown begins")
        .isTrue();
    // The latch proves every client thread has *called* send(); it doesn't prove Tomcat has
    // *accepted* the TCP connection yet, and only an accepted connection is what "in flight"
    // (and therefore drained, not refused) actually means. A real SIGTERM has this same slack
    // in practice — nothing arrives at the exact instant the signal does — so a short, honest
    // settle window here is representative, not a fudge for flakiness.
    Thread.sleep(50);

    context.close();

    // "Complete, not dropped" means every request got a real HTTP response — it does *not*
    // mean every request got 200. /actuator/health's own status code is tied to readiness
    // (docs/03-ROADMAP.md's other half of this criterion: "readiness fails before the app
    // stops accepting work"), so a request accepted just as readiness flips down legitimately
    // completes with 503, not 200 — that's the mechanism working, not a dropped request. A
    // dropped request throws (connection reset/refused) instead of returning any status.
    List<Integer> statusCodes = new ArrayList<>();
    for (Future<Integer> future : futures) {
      statusCodes.add(future.get());
    }
    assertThat(statusCodes)
        .as("every in-flight request must complete with a real response, not be dropped")
        .allSatisfy(status -> assertThat(status).isIn(200, 503));
    pool.shutdown();

    // The server has fully stopped accepting connections now that close() has returned —
    // readiness failing "before the app stops accepting work" is only meaningful if the app
    // *does* eventually stop accepting work.
    assertThatConnectingNowFails(client, healthUri);
  }

  private static void assertThatConnectingNowFails(HttpClient client, URI healthUri) {
    try {
      client.send(HttpRequest.newBuilder(healthUri).GET().build(), BodyHandlers.ofString());
      throw new AssertionError("Expected the connection to be refused after shutdown completed");
    } catch (IOException e) {
      // Connection refused (the port is no longer listening) is the expected, successful
      // outcome here — anything else would mean the server kept accepting work post-shutdown.
      assertThat(e).isInstanceOf(ConnectException.class);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }
}
