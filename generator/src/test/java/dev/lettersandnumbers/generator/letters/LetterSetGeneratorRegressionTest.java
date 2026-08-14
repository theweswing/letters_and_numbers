package dev.lettersandnumbers.generator.letters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.withinPercentage;

import org.junit.jupiter.api.Test;

/**
 * The M1 acceptance criterion from docs/03-ROADMAP.md: "Letter pipeline reproduces the §6 counts
 * within ±2%: 23,396 candidates → 16,240 → 14,695 → 12,688 → ~1,526." Runs the real pipeline over
 * the real vendored word lists — this is the one test in the suite that's actually exercising
 * production data, not a fixture.
 */
class LetterSetGeneratorRegressionTest {

  @Test
  void reproducesTheValidatedPipelineCounts() {
    var enable = WordListLoader.loadWordList("wordlists/enable1.txt");
    var commonality = WordListLoader.loadCommonalitySet("wordlists/popular.txt");

    assertThat(enable.wordList().size()).isEqualTo(105_241); // docs §1.2, exact

    var generator = new LetterSetGenerator(enable.wordList(), commonality);
    var result = generator.generate();
    var counts = result.counts();

    assertThat(counts.allNineCharSignatures()).isCloseTo(23_396, withinPercentage(2));
    assertThat(counts.afterCoverage()).isCloseTo(16_240, withinPercentage(2));
    assertThat(counts.afterVowelBalance()).isCloseTo(14_695, withinPercentage(2));
    assertThat(counts.afterPlayability()).isCloseTo(12_688, withinPercentage(2));
    assertThat(counts.afterRecognisableNine()).isCloseTo(1_526, withinPercentage(2));

    assertThat(result.sets()).hasSize(counts.afterRecognisableNine());
  }

  @Test
  void everySurvivingSetHasAWordAtEveryLengthTwoToNine() {
    var enable = WordListLoader.loadWordList("wordlists/enable1.txt");
    var commonality = WordListLoader.loadCommonalitySet("wordlists/popular.txt");
    var result = new LetterSetGenerator(enable.wordList(), commonality).generate();

    for (LetterSetCandidate candidate : result.sets()) {
      for (int length = 2; length <= 9; length++) {
        assertThat(candidate.wordsByLength().getOrDefault(length, java.util.List.of()))
            .as("signature %s length %d", candidate.signature(), length)
            .isNotEmpty();
      }
    }
  }

  @Test
  void sampleNinesMatchTheDocumentedExamples() {
    // docs §6: "aabdilmno -> abdominal", "abeiiilst -> abilities", "abinoorst -> abortions",
    // "abbenorst -> absorbent", "aaccdeims -> academics"
    var enable = WordListLoader.loadWordList("wordlists/enable1.txt");
    var commonality = WordListLoader.loadCommonalitySet("wordlists/popular.txt");
    var result = new LetterSetGenerator(enable.wordList(), commonality).generate();

    var bySignature =
        result.sets().stream()
            .collect(java.util.stream.Collectors.toMap(LetterSetCandidate::signature, c -> c));

    assertThat(bySignature).containsKey("aabdilmno");
    assertThat(bySignature.get("aabdilmno").allNineWords()).contains("abdominal");
    assertThat(bySignature).containsKey("aaccdeims");
    assertThat(bySignature.get("aaccdeims").allNineWords()).contains("academics");
  }
}
