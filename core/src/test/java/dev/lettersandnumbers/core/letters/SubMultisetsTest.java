package dev.lettersandnumbers.core.letters;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SubMultisetsTest {

  @Test
  void enumeratesAllSubMultisetsOfADistinctLetterSignature() {
    // 3 distinct letters -> 2^3 = 8 sub-multisets, including empty and the full set.
    List<String> subs = SubMultisets.of("abc");

    assertThat(subs).hasSize(8);
    assertThat(subs).containsExactlyInAnyOrder("", "a", "b", "c", "ab", "ac", "bc", "abc");
  }

  @Test
  void repeatedLettersReduceTheCount() {
    // "aab": a can appear 0,1,2 times (3 choices), b can appear 0,1 times (2 choices) -> 6.
    List<String> subs = SubMultisets.of("aab");

    assertThat(subs).hasSize(6);
    assertThat(subs).containsExactlyInAnyOrder("", "a", "aa", "b", "ab", "aab");
  }

  @Test
  void neverProducesDuplicates() {
    // Heavy repeats: i:4, s:4, p:2, m:1. Must be a sorted signature, not the raw word — the
    // grouping-into-runs step assumes equal letters are contiguous.
    List<String> subs = SubMultisets.of(Signature.of("mississippi"));

    assertThat(subs).doesNotHaveDuplicates();
  }

  @Test
  void nineDistinctLettersHaveExactly512SubMultisets() {
    // docs/02-CONTENT-GENERATION.md §2.2: "at most 2^9 = 512 sub-multisets" — exactly 512
    // when all nine letters are distinct, since every character run then has 2 choices.
    List<String> subs = SubMultisets.of("abcdefghi");

    assertThat(subs).hasSize(512);
  }

  @Test
  void emptySignatureHasOnlyTheEmptySubMultiset() {
    assertThat(SubMultisets.of("")).containsExactly("");
  }
}
