package dev.lettersandnumbers.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * M0's one end-to-end check: the app starts against a real Postgres, Flyway runs the baseline
 * migration cleanly, and the health endpoint the roadmap's "done when" checklist names is actually
 * reachable at the path it names.
 *
 * <p>Runs under surefire, not failsafe — see the comment on the surefire plugin in {@code
 * api/pom.xml}. Also uses the JDK's {@link HttpClient} rather than a Spring test client: Spring
 * Boot 4 dropped {@code TestRestTemplate} in favour of {@code RestTestClient}, which is oriented
 * around MockMvc/router-function setups rather than a real running server.
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
class HealthCheckIT {

  private static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @AfterAll
  static void stopContainer() {
    POSTGRES.stop();
  }

  @LocalServerPort private int port;

  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  void healthEndpointIsUpUnderTheDocumentedPath() throws Exception {
    var request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/actuator/health"))
            .GET()
            .build();

    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  @Test
  void flywayActuallyRanTheBaselineMigration() throws Exception {
    // Spring Boot 4 dropped Flyway autoconfiguration entirely — config.FlywayConfig runs it
    // by hand. This asserts the schema is actually there, not just that the app started
    // (with zero @Entity classes today, Hibernate's ddl-auto=validate has nothing to check
    // and would happily start against an empty database either way).
    try (var connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("select to_regclass('public.letter_set')")) {
      rs.next();
      assertThat(rs.getString(1))
          .as("letter_set table should exist after Flyway migration")
          .isEqualTo("letter_set");
    }
  }
}
