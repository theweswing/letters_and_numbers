package dev.lettersandnumbers.api.logging;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * {@code ipHash = HMAC-SHA256(dailySalt, ip)}, first 12 hex chars —
 * docs/07-LOGGING-AND-MONITORING.md §5.2. The salt rotates daily (derived from the UTC date plus a
 * pepper), so hashes are correlatable within a day for abuse investigation and useless for tracking
 * beyond it. Never log a raw IP address anywhere — this is the approved substitute.
 */
@Component
public class IpHasher {

  private final Clock clock;
  private final String pepper;

  public IpHasher(
      Clock clock,
      @Value("${security.ip-hash-pepper:local-development-only-ip-hash-pepper}") String pepper) {
    this.clock = clock;
    this.pepper = pepper;
  }

  public String hash(String ip) {
    if (ip == null || ip.isBlank()) {
      return "unknown";
    }
    String dailySalt = LocalDate.now(clock.withZone(ZoneOffset.UTC)) + ":" + pepper;
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(dailySalt.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] digest = mac.doFinal(ip.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder();
      for (byte b : digest) {
        hex.append(String.format("%02x", b));
      }
      return hex.substring(0, 12);
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HmacSHA256 not available", e);
    }
  }
}
