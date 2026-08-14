package dev.lettersandnumbers.generator.numbers;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.core.numbers.StepReplayer;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The M1 acceptance criterion from docs/03-ROADMAP.md: "Property test: every generated number set
 * is solvable, minSteps ≥ 3, and the stored referenceSolution replays to exactly the target."
 */
class NumberSetGeneratorTest {

  @Test
  void everyGeneratedSetIsSolvableWithAtLeastThreeStepsAndReplaysExactly() {
    var random = new Random(42);
    var generator = new NumberSetGenerator(random);

    for (int i = 0; i < 500; i++) {
      NumberSetCandidate candidate = generator.generateOne();

      assertThat(candidate.tiles()).hasSize(6);
      assertThat(candidate.target()).isBetween(101, 999);
      assertThat(candidate.minSteps()).isGreaterThanOrEqualTo(3);
      assertThat(candidate.referenceSolution()).isNotEmpty();
      assertThat(candidate.referenceSolution()).hasSize(candidate.minSteps());
      assertThat(StepReplayer.replay(candidate.tiles(), candidate.referenceSolution()))
          .as("candidate %d", i)
          .isEqualTo(candidate.target());
      assertThat(candidate.solutionCount()).isGreaterThanOrEqualTo(1);
      assertThat(candidate.difficulty()).isBetween(1, 5);
      assertThat(candidate.largeCount()).isBetween(0, 4);
    }
  }

  @Test
  void neverDrawsMoreThanTwoOfTheSameSmallValue() {
    var random = new Random(7);
    var generator = new NumberSetGenerator(random);

    for (int i = 0; i < 200; i++) {
      int[] tiles = generator.generateOne().tiles();
      java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
      for (int tile : tiles) {
        if (tile <= 10) {
          counts.merge(tile, 1, Integer::sum);
        }
      }
      assertThat(counts.values()).allMatch(count -> count <= 2);
    }
  }

  @Test
  void neverDrawsALargeTileTwice() {
    var random = new Random(99);
    var generator = new NumberSetGenerator(random);

    for (int i = 0; i < 200; i++) {
      int[] tiles = generator.generateOne().tiles();
      java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
      for (int tile : tiles) {
        if (tile >= 25) {
          counts.merge(tile, 1, Integer::sum);
        }
      }
      assertThat(counts.values()).allMatch(count -> count <= 1);
    }
  }

  @Test
  void sameSeedProducesByteIdenticalOutput() {
    var candidateA = new NumberSetGenerator(new Random(2024)).generateOne();
    var candidateB = new NumberSetGenerator(new Random(2024)).generateOne();

    assertThat(candidateA.tiles()).isEqualTo(candidateB.tiles());
    assertThat(candidateA.target()).isEqualTo(candidateB.target());
    assertThat(candidateA.referenceSolution()).isEqualTo(candidateB.referenceSolution());
  }
}
