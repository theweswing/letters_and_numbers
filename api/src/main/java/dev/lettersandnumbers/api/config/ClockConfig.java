package dev.lettersandnumbers.api.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The one {@link Clock} bean in the app. Everything that needs "now" is injected this, never {@code
 * Instant.now()} or {@code LocalDate.now()} directly — that's what makes {@link
 * dev.lettersandnumbers.api.puzzle.PuzzleClock} (and anything else time-sensitive) swappable in
 * tests. System default is UTC regardless of the container's platform zone; puzzle-day resolution
 * applies the Eastern zone explicitly on top of this, never relies on the JVM's default zone
 * (CLAUDE.md non-negotiable #11).
 */
@Configuration
public class ClockConfig {

  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }
}
