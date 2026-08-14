package dev.lettersandnumbers.core.letters;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class WordValidatorTest {

  @Test
  void validatesOnlyWordsInTheGivenSet() {
    var validator = new WordValidator(Set.of("darkens", "snake", "sand"));

    assertThat(validator.isValid("darkens")).isTrue();
    assertThat(validator.isValid("DARKENS")).isTrue();
    assertThat(validator.isValid("banana")).isFalse();
  }
}
