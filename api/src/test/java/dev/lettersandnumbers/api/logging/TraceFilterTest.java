package dev.lettersandnumbers.api.logging;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TraceFilterTest {

  private final TraceFilter filter = new TraceFilter();
  private final FilterChain noop = (req, res) -> {};

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void generatesATraceIdWhenNoHeadersArePresent() throws Exception {
    var request = get("/api/v1/letters/412/start");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, noop);

    String traceId = response.getHeader(TraceFilter.TRACE_ID_RESPONSE_HEADER);
    assertThat(traceId).matches("^[0-9a-f]{32}$");
  }

  @Test
  void propagatesAWellFormedInboundTraceparent() throws Exception {
    var request = get("/api/v1/letters/412/submit");
    String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
    request.addHeader("traceparent", "00-" + traceId + "-00f067aa0ba902b7-01");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, noop);

    assertThat(response.getHeader(TraceFilter.TRACE_ID_RESPONSE_HEADER)).isEqualTo(traceId);
  }

  @Test
  void discardsAMalformedInboundTraceparentRatherThanPropagatingIt() throws Exception {
    var request = get("/api/v1/letters/412/submit");
    request.addHeader("traceparent", "not-a-real-traceparent; DROP TABLE player;");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, noop);

    String traceId = response.getHeader(TraceFilter.TRACE_ID_RESPONSE_HEADER);
    assertThat(traceId).matches("^[0-9a-f]{32}$");
    assertThat(traceId).doesNotContain("DROP TABLE");
  }

  @Test
  void acceptsABareCorrelationIdAsAFallback() throws Exception {
    var request = get("/api/v1/letters/412/submit");
    String traceId = "abcdef0123456789abcdef0123456789";
    request.addHeader("X-Correlation-Id", traceId);
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, noop);

    assertThat(response.getHeader(TraceFilter.TRACE_ID_RESPONSE_HEADER)).isEqualTo(traceId);
  }

  @Test
  void clearsMdcAfterTheRequestCompletes() throws Exception {
    var request = get("/api/v1/letters/412/start");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, noop);

    assertThat(MDC.get("traceId")).isNull();
    assertThat(MDC.get("spanId")).isNull();
  }

  @Test
  void skipsActuatorRoutes() {
    var request = get("/api/v1/actuator/health");

    assertThat(filter.shouldNotFilter(request)).isTrue();
  }

  private static MockHttpServletRequest get(String uri) {
    var request = new MockHttpServletRequest("GET", uri);
    request.setContextPath("/api/v1");
    return request;
  }
}
