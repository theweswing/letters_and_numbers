package dev.lettersandnumbers.api.security;

import java.time.Duration;

/**
 * Behind an interface so the in-memory implementation (correct at our single-instance scale) is a
 * one-line swap for a distributed one later, or for delegating to Cloudflare rate limiting entirely
 * — docs/09-SCALING.md §3.2. Never call a concrete rate-limiting library directly from application
 * code; go through this.
 */
public interface RateLimiter {

  /**
   * @return true if the call under {@code key} is allowed; false if the {@code capacity} per {@code
   *     period} budget is exhausted.
   */
  boolean tryConsume(String key, int capacity, Duration period);
}
