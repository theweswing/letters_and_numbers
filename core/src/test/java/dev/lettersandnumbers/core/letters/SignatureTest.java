package dev.lettersandnumbers.core.letters;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SignatureTest {

  @Test
  void sortsLettersAlphabetically() {
    assertThat(Signature.of("darkens")).isEqualTo("adeknrs");
    assertThat(Signature.of("abasement")).isEqualTo("aabeemnst");
  }

  @Test
  void anagramsShareASignature() {
    assertThat(Signature.of("abasement")).isEqualTo(Signature.of("entamebas"));
  }

  @Test
  void isCaseInsensitive() {
    assertThat(Signature.of("DARKENS")).isEqualTo(Signature.of("darkens"));
  }
}
