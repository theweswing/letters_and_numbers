package dev.lettersandnumbers.api.support;

import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Adds a second, {@code @Primary} {@link Clock} bean — a {@link MutableClock} a test can advance —
 * alongside {@link dev.lettersandnumbers.api.config.ClockConfig}'s real one.
 * {@code @Import(TestClockConfig.class)} on any test that needs to jump past a round's deadline
 * without a 63-second {@code Thread.sleep}. Deliberately a distinct bean (not a same-name override,
 * which needs {@code allow-bean-definition-overriding} and depends on fragile registration-order
 * luck to win) — {@code @Primary} is what makes every {@code @Autowired Clock} injection in the app
 * resolve to this one instead, cleanly. Starts at the real current instant so puzzle-date
 * resolution ({@code PuzzleClock.today()}) still lines up with "today" as scheduled by the test's
 * own fixtures.
 */
@TestConfiguration
public class TestClockConfig {

  @Bean
  @Primary
  public Clock mutableTestClock() {
    return new MutableClock(Instant.now());
  }
}
