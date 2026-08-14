package dev.lettersandnumbers.api.player;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Signs and verifies the {@code ln_player} cookie's JWT — docs/01-ARCHITECTURE.md §5,
 * docs/06-SECURITY.md §2.1. A signed-only JWT (no encryption) is explicitly sufficient per §2.1:
 * the player id alone is pseudonymous, not sensitive.
 *
 * <p>Supports a current and a previous signing key simultaneously so key rotation doesn't log every
 * player out: new tokens are always signed with the current key; verification tries the current key
 * first and falls back to the previous one. The configured key strings are SHA-256-hashed into a
 * fixed 256-bit key regardless of their length, so a short local-dev default still satisfies
 * HS256's minimum key size — production sets a real ≥32-byte CSPRNG value via {@code
 * JWT_SIGNING_KEY} (docs/06-SECURITY.md §9).
 */
@Component
public class PlayerCookieCodec {

  public record Decoded(UUID playerId, Instant issuedAt) {}

  private final SecretKey currentKey;
  private final SecretKey previousKey; // nullable — no rotation configured yet

  public PlayerCookieCodec(
      @Value("${jwt.signing-key}") String signingKey,
      @Value("${jwt.previous-key:}") String previousKeyRaw) {
    this.currentKey = keyFrom(signingKey);
    this.previousKey = previousKeyRaw.isBlank() ? null : keyFrom(previousKeyRaw);
  }

  public String encode(UUID playerId, Instant issuedAt) {
    return Jwts.builder()
        .header()
        .keyId("current")
        .and()
        .subject(playerId.toString())
        .issuedAt(Date.from(issuedAt))
        .signWith(currentKey, Jwts.SIG.HS256)
        .compact();
  }

  /**
   * Empty if the token is missing, malformed, expired, or signed by neither key — never throws. A
   * malformed cookie is treated exactly like a missing one: mint a fresh player.
   */
  public Optional<Decoded> decode(String token) {
    if (token == null || token.isBlank()) {
      return Optional.empty();
    }
    Optional<Decoded> withCurrent = tryDecode(token, currentKey);
    if (withCurrent.isPresent() || previousKey == null) {
      return withCurrent;
    }
    return tryDecode(token, previousKey);
  }

  private Optional<Decoded> tryDecode(String token, SecretKey key) {
    try {
      Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
      UUID playerId = UUID.fromString(claims.getSubject());
      Instant issuedAt = claims.getIssuedAt().toInstant();
      return Optional.of(new Decoded(playerId, issuedAt));
    } catch (JwtException | IllegalArgumentException e) {
      // IllegalArgumentException covers a subject that isn't a valid UUID — treat the same
      // as any other malformed token.
      return Optional.empty();
    }
  }

  private static SecretKey keyFrom(String raw) {
    try {
      byte[] hashed =
          MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
      return Keys.hmacShaKeyFor(hashed);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 not available", e);
    }
  }
}
