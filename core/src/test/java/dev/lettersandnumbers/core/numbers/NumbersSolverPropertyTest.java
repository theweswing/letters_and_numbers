package dev.lettersandnumbers.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.api.RepeatedTest;

/**
 * Property-style tests over many random tile draws — plain JUnit 5 with a seeded {@link Random}
 * rather than a property-testing library (see {@link StepReplayerTest} for why not jqwik). Each
 * repetition is deterministic given its index, so a failure is reproducible.
 */
class NumbersSolverPropertyTest {

  private static final int[] TILE_POOL = {
    1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 25, 50, 75, 100
  };

  @RepeatedTest(200)
  void everyNonTrivialSolveResultReplaysToExactlyThatValue(
      org.junit.jupiter.api.RepetitionInfo info) {
    int[] tiles = drawSixTiles(new Random(info.getCurrentRepetition()));
    var solver = new NumbersSolver(tiles);

    for (int value : solver.reachableValues()) {
      if (solver.minSteps(value).orElseThrow() == 0) {
        continue; // a bare tile, not a step list — see NumbersSolverTest
      }
      var solution = solver.solve(value).orElseThrow();
      assertThat(StepReplayer.replay(tiles, solution.steps()))
          .as("tiles=%s value=%d", java.util.Arrays.toString(tiles), value)
          .isEqualTo(value);
      assertThat(solution.steps()).hasSize(solver.minSteps(value).orElseThrow());
    }
  }

  @RepeatedTest(200)
  void solutionCountIsAtLeastOneForEveryReachableValue(org.junit.jupiter.api.RepetitionInfo info) {
    int[] tiles = drawSixTiles(new Random(info.getCurrentRepetition() + 10_000));
    var solver = new NumbersSolver(tiles);

    for (int value : solver.reachableValues()) {
      assertThat(solver.solutionCount(value)).as("value %d", value).isGreaterThanOrEqualTo(1);
    }
  }

  @RepeatedTest(100)
  void minStepsNeverExceedsFiveForSixTiles(org.junit.jupiter.api.RepetitionInfo info) {
    // At most 6 tiles => at most 5 operations to combine all of them.
    int[] tiles = drawSixTiles(new Random(info.getCurrentRepetition() + 20_000));
    var solver = new NumbersSolver(tiles);

    for (int value : solver.reachableValues()) {
      assertThat(solver.minSteps(value).orElseThrow()).isLessThanOrEqualTo(5);
    }
  }

  @RepeatedTest(100)
  void reachableValuesAreNeverNegativeOrZero(org.junit.jupiter.api.RepetitionInfo info) {
    int[] tiles = drawSixTiles(new Random(info.getCurrentRepetition() + 30_000));
    var solver = new NumbersSolver(tiles);

    assertThat(solver.reachableValues()).allMatch(v -> v > 0);
  }

  private static int[] drawSixTiles(Random random) {
    int[] tiles = new int[6];
    for (int i = 0; i < 6; i++) {
      tiles[i] = TILE_POOL[random.nextInt(TILE_POOL.length)];
    }
    return tiles;
  }
}
