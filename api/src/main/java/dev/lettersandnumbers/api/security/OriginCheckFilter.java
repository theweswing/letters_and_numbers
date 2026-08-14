package dev.lettersandnumbers.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Belt-and-braces CSRF defence alongside {@code SameSite=Lax} — docs/06-SECURITY.md §7. Every
 * state-changing request must be same-origin. {@code Sec-Fetch-Site} is checked first (sent by all
 * current browsers and unambiguous); {@code Origin} is the fallback for the rare client that omits
 * it. A request with neither header is not something a browser navigation or fetch produces, so it
 * is rejected too.
 */
public class OriginCheckFilter extends OncePerRequestFilter {

  private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
  private static final Set<String> SAFE_FETCH_SITES = Set.of("same-origin", "none");

  private final String allowedOrigin;

  public OriginCheckFilter(String allowedOrigin) {
    this.allowedOrigin = allowedOrigin;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (SAFE_METHODS.contains(request.getMethod()) || isSameOrigin(request)) {
      chain.doFilter(request, response);
      return;
    }
    response.sendError(HttpServletResponse.SC_FORBIDDEN, "Cross-origin request rejected");
  }

  private boolean isSameOrigin(HttpServletRequest request) {
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (fetchSite != null) {
      return SAFE_FETCH_SITES.contains(fetchSite);
    }

    String origin = request.getHeader("Origin");
    if (origin == null) {
      return false;
    }
    return URI.create(origin).toString().equals(URI.create(allowedOrigin).toString());
  }
}
