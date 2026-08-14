package dev.lettersandnumbers.core.letters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WordListTest {

  @Test
  void containsIsCaseInsensitive() {
    var list = new WordList(List.of("darkens", "abasement"));

    assertThat(list.contains("darkens")).isTrue();
    assertThat(list.contains("DARKENS")).isTrue();
    assertThat(list.contains("nope")).isFalse();
  }

  @Test
  void indexesWordsBySignature() {
    var list = new WordList(List.of("abasement", "entamebas", "darkens"));

    assertThat(list.wordsWithSignature("aabeemnst"))
        .containsExactlyInAnyOrder("abasement", "entamebas");
    assertThat(list.wordsWithSignature("adeknrs")).containsExactly("darkens");
    assertThat(list.wordsWithSignature("zzzzzzzzz")).isEmpty();
  }

  @Test
  void rejectsWordsOutsideTheIngestedShape() {
    assertThatThrownBy(() -> new WordList(List.of("a")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WordList(List.of("toolongforletterstile")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WordList(List.of("Has Spaces")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WordList(List.of("digit1")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void deduplicatesAndSizesCorrectly() {
    var list = new WordList(List.of("cat", "cat", "dog"));

    assertThat(list.size()).isEqualTo(2);
    assertThat(list.words()).isEqualTo(Set.of("cat", "dog"));
  }
}
