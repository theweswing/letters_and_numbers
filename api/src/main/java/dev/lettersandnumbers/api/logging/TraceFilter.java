package dev.lettersandnumbers.api.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Wraps every request: establishes the trace context, guarantees the {@code request.start} / {@code
 * request.end} pair (the {@code end} line is emitted from a {@code finally} block so a thrown
 * request still produces one — non-negotiable #9 in CLAUDE.md), and stamps {@code X-Trace-Id} on
 * every response.
 *
 * <p>Registered explicitly (see {@link LoggingConfig}) rather than picked up as a
 * {@code @Component}, so its filter order and URL pattern are deliberate rather than default.
 *
 * <p><b>Route field, a known M0 approximation:</b> the templated route (e.g. {@code
 * /letters/{puzzleId}/submit}) is only known once Spring MVC has resolved a handler, which happens
 * *inside* {@code chain.doFilter}. {@code request.start} is emitted before that, so its {@code
 * route} is the raw URI; {@code request.end} re-reads the handler-mapping attribute and gets the
 * real template when one exists. No real routes exist yet at M0 — the only traffic is the excluded
 * actuator endpoint — so this doesn't bite until M2 adds endpoints. If it turns out to matter
 * sooner, move the start line into a {@code HandlerInterceptor#preHandle} instead, but keep the
 * {@code end} line here: it's the one that must never be skipped, including for requests that never
 * reach a handler (a 404 never invokes an interceptor).
 */
public class TraceFilter extends OncePerRequestFilter {

  static final String TRACE_ID_MDC_KEY = "traceId";
  static final String SPAN_ID_MDC_KEY = "spanId";
  static final String PARENT_SPAN_ID_MDC_KEY = "parentSpanId";
  static final String TRACE_ID_RESPONSE_HEADER = "X-Trace-Id";
  private static final int N_PLUS_ONE_THRESHOLD = 20;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // docs/07-LOGGING-AND-MONITORING.md §9: health checks and metrics scrapes are excluded
    // from request logging entirely, or they dominate the volume.
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return path.startsWith("/actuator");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    TraceParent inbound = TraceParent.parse(request.getHeader("traceparent")).orElse(null);
    String correlationId = request.getHeader("X-Correlation-Id");

    String traceId;
    String parentSpanId = null;
    if (inbound != null) {
      traceId = inbound.traceId();
      parentSpanId = inbound.parentSpanId();
    } else if (TraceIds.isValidTraceId(correlationId)) {
      traceId = correlationId;
    } else {
      // Missing, malformed, or oversized — never propagate a client-controlled string
      // unfiltered into every log line for this request. Generate instead.
      traceId = TraceIds.newTraceId();
    }
    String spanId = TraceIds.newSpanId();

    MDC.put(TRACE_ID_MDC_KEY, traceId);
    MDC.put(SPAN_ID_MDC_KEY, spanId);
    if (parentSpanId != null) {
      MDC.put(PARENT_SPAN_ID_MDC_KEY, parentSpanId);
    }
    response.setHeader(TRACE_ID_RESPONSE_HEADER, traceId);

    String method = request.getMethod();
    long startNanos = System.nanoTime();
    DbTimingContext dbTiming = DbTimingContext.start();
    SafeLog.requestStart(method, request.getRequestURI());

    try {
      chain.doFilter(request, response);
    } finally {
      long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
      String route = resolvedRoute(request);
      SafeLog.requestEnd(
          method,
          route,
          response.getStatus(),
          durationMs,
          dbTiming.queries(),
          dbTiming.totalMillis(),
          dbTiming.readMillis(),
          dbTiming.writeMillis());
      // docs/07-LOGGING-AND-MONITORING.md §6.2: catches a lazy-loading N+1 the moment it ships.
      if (dbTiming.queries() > N_PLUS_ONE_THRESHOLD) {
        SafeLog.dbNPlusOneSuspected(route, dbTiming.queries());
      }
      DbTimingContext.clear();

      MDC.remove(TRACE_ID_MDC_KEY);
      MDC.remove(SPAN_ID_MDC_KEY);
      MDC.remove(PARENT_SPAN_ID_MDC_KEY);
    }
  }

  private static String resolvedRoute(HttpServletRequest request) {
    Object bestMatchingPattern =
        request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return bestMatchingPattern != null ? bestMatchingPattern.toString() : request.getRequestURI();
  }
}
