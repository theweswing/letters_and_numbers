package dev.lettersandnumbers.api.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A {@link Clock} a test can advance on demand — the whole reason {@link
 * dev.lettersandnumbers.api.config.ClockConfig} injects a {@code Clock} everywhere instead of
 * calling {@code Instant.now()} directly. Lets a round-expiry test jump straight past the deadline
 * instead of sleeping 63 real seconds.
 */
public final class MutableClock extends Clock {

  private final AtomicReference<Instant> now;
  private final ZoneId zone;

  public MutableClock(Instant start) {
    this(new AtomicReference<>(start), ZoneId.of("UTC"));
  }

  // Shares the same AtomicReference as the clock it was derived from, so a `withZone()`'d copy
  // (which is what PuzzleClock.today() calls on every invocation) keeps tracking live advances
  // made through the original bean rather than freezing at the instant it was derived.
  private MutableClock(AtomicReference<Instant> now, ZoneId zone) {
    this.now = now;
    this.zone = zone;
  }

  public void advanceTo(Instant instant) {
    now.set(instant);
  }

  public void advanceBy(java.time.Duration duration) {
    now.updateAndGet(current -> current.plus(duration));
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId newZone) {
    return new MutableClock(now, newZone);
  }

  @Override
  public Instant instant() {
    return now.get();
  }
}
