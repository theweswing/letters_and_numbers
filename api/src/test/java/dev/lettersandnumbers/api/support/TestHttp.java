package dev.lettersandnumbers.api.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One instance = one browser session: it remembers the {@code ln_player} cookie a call receives and
 * replays it on the next one — exactly how two different players (two {@code TestHttp} instances)
 * or one returning player (reusing the same instance) actually behaves.
 *
 * <p>The cookie is tracked by hand rather than via {@code java.net.CookieManager}: the cookie is
 * {@code Secure} (docs/06-SECURITY.md §2.1, correctly), and the JDK's {@code CookieManager} — going
 * strictly by RFC 6265 rather than the browser convention that treats {@code localhost} as a secure
 * context — silently refuses to store a {@code Secure} cookie received over the plain {@code
 * http://} these tests run over. That silently broke every test beyond the first request: each one
 * minted a brand new anonymous player instead of continuing the same session.
 *
 * <p>Every mutating request carries {@code Sec-Fetch-Site: same-origin} so {@link
 * dev.lettersandnumbers.api.security.OriginCheckFilter} never gets in the way of a test that isn't
 * exercising it specifically.
 */
public final class TestHttp {

  private static final ObjectMapper MAPPER =
      new ObjectMapper().registerModule(new JavaTimeModule());
  private static final String COOKIE_NAME = "ln_player";

  private final String baseUrl;
  private final HttpClient client;
  private final AtomicReference<String> cookieValue = new AtomicReference<>();

  public TestHttp(int port) {
    this.baseUrl = "http://localhost:" + port + "/api/v1";
    this.client = HttpClient.newHttpClient();
  }

  public ApiResponse post(String path) {
    return send(request(path, "POST", BodyPublishers.noBody(), true));
  }

  public ApiResponse post(String path, Object body) {
    return send(request(path, "POST", jsonBody(body), true));
  }

  /** For deliberately testing the origin check itself. */
  public ApiResponse postCrossOrigin(String path, Object body) {
    return send(request(path, "POST", jsonBody(body), false));
  }

  public ApiResponse get(String path) {
    return send(request(path, "GET", BodyPublishers.noBody(), true));
  }

  private HttpRequest request(String path, String method, BodyPublisher body, boolean sameOrigin) {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create(baseUrl + path))
            .method(method, body)
            .header("Content-Type", "application/json");
    if (sameOrigin) {
      builder.header("Sec-Fetch-Site", "same-origin");
    } else {
      builder.header("Sec-Fetch-Site", "cross-site").header("Origin", "http://evil.example.com");
    }
    String cookie = cookieValue.get();
    if (cookie != null) {
      builder.header("Cookie", COOKIE_NAME + "=" + cookie);
    }
    return builder.build();
  }

  private static BodyPublisher jsonBody(Object body) {
    try {
      return BodyPublishers.ofString(MAPPER.writeValueAsString(body));
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private ApiResponse send(HttpRequest request) {
    try {
      HttpResponse<String> response = client.send(request, BodyHandlers.ofString());
      response.headers().allValues("Set-Cookie").forEach(this::captureCookie);
      return new ApiResponse(response.statusCode(), response.headers(), response.body());
    } catch (IOException | InterruptedException e) {
      throw new RuntimeException(e);
    }
  }

  private void captureCookie(String setCookieHeader) {
    if (!setCookieHeader.startsWith(COOKIE_NAME + "=")) {
      return;
    }
    String rest = setCookieHeader.substring((COOKIE_NAME + "=").length());
    int end = rest.indexOf(';');
    cookieValue.set(end < 0 ? rest : rest.substring(0, end));
  }

  /** A response, with a typed-decode convenience since every response here is JSON or empty. */
  public record ApiResponse(int status, java.net.http.HttpHeaders headers, String body) {

    public <T> T as(Class<T> type) {
      try {
        return MAPPER.readValue(body, type);
      } catch (IOException e) {
        throw new RuntimeException("Failed to parse response body as " + type + ": " + body, e);
      }
    }
  }
}
