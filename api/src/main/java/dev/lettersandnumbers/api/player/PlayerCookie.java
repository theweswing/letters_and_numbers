package dev.lettersandnumbers.api.player;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Reads and writes the {@code ln_player} cookie. Writes the {@code Set-Cookie} header directly
 * rather than {@code jakarta.servlet.http.Cookie} — full control over every mandatory attribute in
 * one readable string, no dependence on which Cookie-API attribute methods a given servlet
 * container version happens to expose. docs/06-SECURITY.md §2.1.
 */
final class PlayerCookie {

  static final String NAME = "ln_player";

  // 400 days — the browser's own Max-Age cap, and the absolute token lifetime ceiling
  // (docs/06-SECURITY.md §2.1).
  private static final long MAX_AGE_SECONDS = 400L * 24 * 60 * 60;

  private PlayerCookie() {}

  static String read(HttpServletRequest request) {
    if (request.getCookies() == null) {
      return null;
    }
    for (var cookie : request.getCookies()) {
      if (NAME.equals(cookie.getName())) {
        return cookie.getValue();
      }
    }
    return null;
  }

  static void write(HttpServletResponse response, String token) {
    response.addHeader(
        "Set-Cookie",
        NAME
            + "="
            + token
            + "; Path=/; Max-Age="
            + MAX_AGE_SECONDS
            + "; HttpOnly; Secure; SameSite=Lax");
  }
}
