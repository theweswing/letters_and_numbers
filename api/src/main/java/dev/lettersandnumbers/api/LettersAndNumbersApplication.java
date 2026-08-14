package dev.lettersandnumbers.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * {@code UserDetailsServiceAutoConfiguration} is excluded: it exists to hand out a random
 * generated-password in-memory user for form login, which this app never has — every request is
 * authenticated from the {@code ln_player} cookie by {@link
 * dev.lettersandnumbers.api.player.PlayerCookieAuthFilter}, docs/06-SECURITY.md §2.1. Leaving the
 * autoconfiguration in place is harmless (nothing can reach it) but logs a spurious generated
 * password on every startup and creates an unused bean, so it's excluded rather than ignored.
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class LettersAndNumbersApplication {

  public static void main(String[] args) {
    SpringApplication.run(LettersAndNumbersApplication.class, args);
  }
}
