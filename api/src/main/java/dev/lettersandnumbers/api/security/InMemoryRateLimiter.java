package dev.lettersandnumbers.api.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Correct given the single-instance deployment this app runs on today (docs/09-SCALING.md §3.2) — a
 * stage-3 (multi-replica) deployment would under-enforce limits by a factor of N replicas, which is
 * exactly why this sits behind {@link RateLimiter} rather than being called directly. Buckets live
 * in a bounded, self-evicting cache — never a bare {@code Map}, which would grow forever as new
 * keys (players, hashed IPs) show up.
 */
@Component
public class InMemoryRateLimiter implements RateLimiter {

  private final Cache<String, Bucket> buckets =
      Caffeine.newBuilder().maximumSize(200_000).expireAfterAccess(Duration.ofHours(1)).build();

  @Override
  public boolean tryConsume(String key, int capacity, Duration period) {
    Bucket bucket = buckets.get(key, k -> newBucket(capacity, period));
    return bucket.tryConsume(1);
  }

  private static Bucket newBucket(int capacity, Duration period) {
    Bandwidth limit = Bandwidth.classic(capacity, Refill.greedy(capacity, period));
    return Bucket.builder().addLimit(limit).build();
  }
}
