package dev.lettersandnumbers.api.puzzle;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/**
 * The single place puzzle-day resolution happens — docs/01-ARCHITECTURE.md §3.2,
 * docs/00-OVERVIEW.md §2.3. The puzzle day boundary is 00:00 {@code America/New_York}, DST-aware.
 * Never {@code LocalDate.now()} with the platform default zone, which is UTC in the container and
 * would silently serve tomorrow's puzzle up to five hours early.
 */
@Component
public class PuzzleClock {

  private static final ZoneId PUZZLE_ZONE = ZoneId.of("America/New_York");

  private final Clock clock;

  public PuzzleClock(Clock clock) {
    this.clock = clock;
  }

  /**
   * Server-authoritative "now" — every timestamp in a round derives from this, never from the
   * client.
   */
  public Instant now() {
    return clock.instant();
  }

  /** Today's puzzle date, in the puzzle's zone — not the container's. */
  public LocalDate today() {
    return LocalDate.now(clock.withZone(PUZZLE_ZONE));
  }

  /**
   * The instant tomorrow's puzzle becomes available — what the client's "next puzzle in HH:MM:SS"
   * countdown derives from, not the browser's midnight.
   */
  public Instant nextDropInstant() {
    return today().plusDays(1).atStartOfDay(PUZZLE_ZONE).toInstant();
  }
}
