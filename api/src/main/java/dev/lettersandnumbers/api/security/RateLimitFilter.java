package dev.lettersandnumbers.api.security;

import dev.lettersandnumbers.api.logging.IpHasher;
import dev.lettersandnumbers.api.logging.SafeLog;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Applies the per-route limits from docs/06-SECURITY.md §8. Runs after {@link
 * dev.lettersandnumbers.api.player.PlayerCookieAuthFilter} in the chain, so the resolved player id
 * is already on the security context for every route except {@code POST /session} (rate-limited by
 * IP instead — a client's very first request, before it has a player identity worth limiting by, is
 * exactly the case this route exists to protect).
 */
public class RateLimitFilter extends OncePerRequestFilter {

  private final RateLimiter rateLimiter;
  private final IpHasher ipHasher;

  public RateLimitFilter(RateLimiter rateLimiter, IpHasher ipHasher) {
    this.rateLimiter = rateLimiter;
    this.ipHasher = ipHasher;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return path.startsWith("/actuator");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Limit limit = limitFor(request);
    String key = limit.byIp() ? "ip:" + request.getRemoteAddr() : "player:" + currentPlayerId();

    if (rateLimiter.tryConsume(key, limit.capacity(), limit.period())) {
      chain.doFilter(request, response);
    } else {
      String limitKey = limit.byIp() ? "ip" : "player";
      String ipHash = limit.byIp() ? ipHasher.hash(request.getRemoteAddr()) : null;
      SafeLog.securityRateLimited(templatedRoute(request), limitKey, ipHash);
      response.setHeader("Retry-After", Long.toString(limit.period().toSeconds()));
      response.sendError(429);
    }
  }

  private record Limit(int capacity, Duration period, boolean byIp) {}

  private static Limit limitFor(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    String method = request.getMethod();

    if ("POST".equals(method) && path.equals("/session")) {
      return new Limit(20, Duration.ofHours(1), true);
    }
    if ("POST".equals(method) && (path.endsWith("/start") || path.endsWith("/submit"))) {
      return new Limit(30, Duration.ofMinutes(1), false);
    }
    return new Limit(120, Duration.ofMinutes(1), false);
  }

  private static UUID currentPlayerId() {
    return (UUID) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
  }

  private static String templatedRoute(HttpServletRequest request) {
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return pattern != null ? pattern.toString() : request.getRequestURI();
  }
}
