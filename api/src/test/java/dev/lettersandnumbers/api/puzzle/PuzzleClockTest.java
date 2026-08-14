package dev.lettersandnumbers.api.puzzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

/**
 * CLAUDE.md non-negotiable #11 / #13: dates resolve through {@link PuzzleClock}, DST-aware, correct
 * regardless of the container's default zone. Every fixed {@link Clock} here reports UTC
 * explicitly, matching what the container actually runs — the whole point of the class under test
 * is that this must not matter.
 */
class PuzzleClockTest {

  private static final ZoneId EASTERN = ZoneId.of("America/New_York");

  @Test
  void todayResolvesInEasternTimeNotContainerUtc() {
    // 11:30pm Eastern on 2026-06-14 is already 2026-06-15 in UTC — if today() ever leaked the
    // container's UTC default, this would return the wrong date.
    Instant lateEasternEvening = ZonedDateTime.of(2026, 6, 14, 23, 30, 0, 0, EASTERN).toInstant();
    var clock = new PuzzleClock(Clock.fixed(lateEasternEvening, ZoneOffset.UTC));

    assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 6, 14));
  }

  @Test
  void todayCrossesEasternMidnightExactlyAtTheBoundary() {
    Instant justBeforeMidnight = ZonedDateTime.of(2026, 6, 14, 23, 59, 59, 0, EASTERN).toInstant();
    Instant justAfterMidnight = ZonedDateTime.of(2026, 6, 15, 0, 0, 1, 0, EASTERN).toInstant();

    assertThat(new PuzzleClock(Clock.fixed(justBeforeMidnight, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 6, 14));
    assertThat(new PuzzleClock(Clock.fixed(justAfterMidnight, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 6, 15));
  }

  @Test
  void todayIsCorrectOnBothSidesOfTheSpringForwardTransition() {
    // 2026-03-08: America/New_York springs forward (EST -> EDT), a 23-hour day.
    Instant beforeTransition = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, EASTERN).toInstant();
    Instant afterTransition = ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, EASTERN).toInstant();

    assertThat(new PuzzleClock(Clock.fixed(beforeTransition, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 3, 8));
    assertThat(new PuzzleClock(Clock.fixed(afterTransition, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 3, 8));
  }

  @Test
  void todayIsCorrectOnBothSidesOfTheFallBackTransition() {
    // 2026-11-01: America/New_York falls back (EDT -> EST), a 25-hour day.
    Instant beforeTransition = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, EASTERN).toInstant();
    Instant afterTransition = ZonedDateTime.of(2026, 11, 1, 23, 30, 0, 0, EASTERN).toInstant();

    assertThat(new PuzzleClock(Clock.fixed(beforeTransition, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 11, 1));
    assertThat(new PuzzleClock(Clock.fixed(afterTransition, ZoneOffset.UTC)).today())
        .isEqualTo(LocalDate.of(2026, 11, 1));
  }

  @Test
  void nextDropInstantIsMidnightEasternTheFollowingDay() {
    Instant now = ZonedDateTime.of(2026, 6, 14, 12, 0, 0, 0, EASTERN).toInstant();
    var clock = new PuzzleClock(Clock.fixed(now, ZoneOffset.UTC));

    Instant expectedDrop = ZonedDateTime.of(2026, 6, 15, 0, 0, 0, 0, EASTERN).toInstant();
    assertThat(clock.nextDropInstant()).isEqualTo(expectedDrop);
  }

  @Test
  void theDropIntervalIsTwentyThreeHoursAcrossSpringForward() {
    Instant beforeDrop = ZonedDateTime.of(2026, 3, 7, 12, 0, 0, 0, EASTERN).toInstant();
    var clock = new PuzzleClock(Clock.fixed(beforeDrop, ZoneOffset.UTC));

    Instant march8Drop = clock.nextDropInstant();
    Instant march9Drop =
        new PuzzleClock(Clock.fixed(march8Drop.plusSeconds(1), ZoneOffset.UTC)).nextDropInstant();

    assertThat(Duration.between(march8Drop, march9Drop)).isEqualTo(Duration.ofHours(23));
  }

  @Test
  void theDropIntervalIsTwentyFiveHoursAcrossFallBack() {
    Instant beforeDrop = ZonedDateTime.of(2026, 10, 31, 12, 0, 0, 0, EASTERN).toInstant();
    var clock = new PuzzleClock(Clock.fixed(beforeDrop, ZoneOffset.UTC));

    Instant nov1Drop = clock.nextDropInstant();
    Instant nov2Drop =
        new PuzzleClock(Clock.fixed(nov1Drop.plusSeconds(1), ZoneOffset.UTC)).nextDropInstant();

    assertThat(Duration.between(nov1Drop, nov2Drop)).isEqualTo(Duration.ofHours(25));
  }
}
