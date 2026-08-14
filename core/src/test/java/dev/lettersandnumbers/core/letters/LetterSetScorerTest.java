package dev.lettersandnumbers.core.letters;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.core.letters.LetterSetScorer.RawStats;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LetterSetScorerTest {

  @Test
  void scoresLandInOneToFive() {
    List<RawStats> population = new ArrayList<>();
    for (int i = 1; i <= 50; i++) {
      population.add(new RawStats(i, i / 50.0, 1.0 / (i + 1)));
    }
    var scorer = new LetterSetScorer(population);

    for (RawStats stats : population) {
      assertThat(scorer.score(stats)).isBetween(1, 5);
    }
  }

  @Test
  void aSetWithFewLongWordsAndARareLetterScoresHarderThanAnEasySet() {
    List<RawStats> population =
        List.of(
            new RawStats(20, 0.9, 0.05), // many 7+ words, common words, common letter -> easy
            new RawStats(1, 0.1, 5.0)); // one 7+ word, rare words, rare letter -> hard
    var scorer = new LetterSetScorer(population);

    int easyScore = scorer.score(population.get(0));
    int hardScore = scorer.score(population.get(1));

    assertThat(hardScore).isGreaterThan(easyScore);
  }

  @Test
  void rarestLetterRarityPicksTheLeastCommonLetterInTheSignature() {
    double rarityWithZ = LetterSetScorer.rarestLetterRarity("abcz");
    double rarityWithoutZ = LetterSetScorer.rarestLetterRarity("abcd");

    assertThat(rarityWithZ).isGreaterThan(rarityWithoutZ);
  }
}
