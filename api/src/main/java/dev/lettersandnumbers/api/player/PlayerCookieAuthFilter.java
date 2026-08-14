package dev.lettersandnumbers.api.player;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Establishes player identity from the {@code ln_player} cookie on every request — docs/01
 * -ARCHITECTURE.md §5. No login, no session store: a missing or invalid cookie transparently mints
 * a fresh anonymous player rather than rejecting the request, so a client never has to special-case
 * "call {@code POST /session} first." {@code POST /session} still exists as an explicit, idempotent
 * way for a client to establish identity before its first gameplay call and fetch the player
 * summary payload.
 *
 * <p>Sliding renewal: a token older than 24h is reissued on the response, extending the absolute
 * 400-day lifetime without the player noticing.
 *
 * <p>The resolved identity becomes the request's {@link
 * org.springframework.security.core.Authentication} principal (a bare {@link UUID}, via {@link
 * PreAuthenticatedAuthenticationToken}) — docs/01-ARCHITECTURE.md §2 names Spring Security with a
 * custom cookie-token filter as the chosen shape; controllers read it with
 * {@code @AuthenticationPrincipal UUID playerId}.
 */
public class PlayerCookieAuthFilter extends OncePerRequestFilter {

  private static final Duration RENEWAL_THRESHOLD = Duration.ofHours(24);

  private final PlayerCookieCodec codec;
  private final PlayerService playerService;
  private final Clock clock;

  public PlayerCookieAuthFilter(PlayerCookieCodec codec, PlayerService playerService, Clock clock) {
    this.codec = codec;
    this.playerService = playerService;
    this.clock = clock;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    UUID playerId = resolveOrMintPlayerId(request, response);

    MDC.put("playerId", playerId.toString());
    SecurityContextHolder.getContext()
        .setAuthentication(
            new PreAuthenticatedAuthenticationToken(
                playerId, null, List.of(new SimpleGrantedAuthority("ROLE_PLAYER"))));
    try {
      chain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
      MDC.remove("playerId");
    }
  }

  private UUID resolveOrMintPlayerId(HttpServletRequest request, HttpServletResponse response) {
    String token = PlayerCookie.read(request);
    var decoded = codec.decode(token);

    if (decoded.isPresent() && playerService.exists(decoded.get().playerId())) {
      UUID playerId = decoded.get().playerId();
      Instant issuedAt = decoded.get().issuedAt();
      if (Duration.between(issuedAt, clock.instant()).compareTo(RENEWAL_THRESHOLD) > 0) {
        playerService.touch(playerId);
        PlayerCookie.write(response, codec.encode(playerId, clock.instant()));
      }
      return playerId;
    }

    Player minted = playerService.mint();
    PlayerCookie.write(response, codec.encode(minted.getId(), clock.instant()));
    return minted.getId();
  }
}
