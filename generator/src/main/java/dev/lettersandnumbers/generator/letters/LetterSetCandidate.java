package dev.lettersandnumbers.generator.letters;

import java.util.List;
import java.util.Map;

/**
 * A letter set that survived every filter in docs/02-CONTENT-GENERATION.md §2.4. {@code difficulty}
 * is filled in after the whole population is known (it needs population statistics — see {@code
 * LetterSetGenerator}), so it's the one field this record allows to default to {@code 0} ("not yet
 * scored") before that pass runs.
 */
public record LetterSetCandidate(
    String signature,
    String nineWord,
    List<String> allNineWords,
    Map<Integer, List<String>> wordsByLength,
    int wordCount,
    int vowelCount,
    int difficulty) {

  public LetterSetCandidate withDifficulty(int newDifficulty) {
    return new LetterSetCandidate(
        signature, nineWord, allNineWords, wordsByLength, wordCount, vowelCount, newDifficulty);
  }
}
