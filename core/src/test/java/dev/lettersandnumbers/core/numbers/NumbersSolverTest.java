package dev.lettersandnumbers.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.withinPercentage;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Hand-checked-puzzle and regression-count tests against the numbers recorded as "validation
 * status" in docs/02-CONTENT-GENERATION.md §6 — a materially different count at any of these means
 * the Java solver has a bug relative to the validated prototype.
 */
class NumbersSolverTest {

  @Test
  void knownSolution100x4plus9equals409() {
    // docs/01-ARCHITECTURE.md §4.3's worked example: 100 × 4 + 9 = 409 in two steps.
    int[] tiles = {100, 4, 9};
    var solver = new NumbersSolver(tiles);

    assertThat(solver.reachableValues()).contains(409);
    assertThat(solver.minSteps(409)).hasValue(2);

    var solution = solver.solve(409).orElseThrow();
    assertThat(StepReplayer.replay(tiles, solution.steps())).isEqualTo(409);
  }

  @ParameterizedTest
  @CsvSource({
    "75,25,7,2,2,1, 846, 801",
    "100,25,9,7,2,1, 897, 798",
    "75,25,10,7,5,3, 895, 797",
  })
  void regressionCountsMatchTheValidatedPrototype(
      int t1,
      int t2,
      int t3,
      int t4,
      int t5,
      int t6,
      int expectedReachable,
      int expectedNeedingThreePlus) {
    var solver = new NumbersSolver(new int[] {t1, t2, t3, t4, t5, t6});

    long reachableInRange =
        solver.reachableValues().stream().filter(v -> v >= 101 && v <= 999).count();
    long needingThreePlusSteps =
        IntStream.rangeClosed(101, 999).filter(v -> solver.minSteps(v).orElse(-1) >= 3).count();

    // ±2% per the M1 acceptance criterion pattern used for the letters pipeline; these were
    // measured once on the Python prototype and Java need not reproduce them to the tile.
    assertThat(reachableInRange).isCloseTo(expectedReachable, withinPercentage(2));
    assertThat(needingThreePlusSteps).isCloseTo(expectedNeedingThreePlus, withinPercentage(2));
  }

  @Test
  void everyReachableValueRepliesExactlyToItsOwnReferenceSolution() {
    // Excludes the six values reachable with zero steps (the tiles themselves) — those
    // aren't step lists at all, and StepReplayer correctly rejects empty ones (docs §3.4).
    int[] tiles = {100, 25, 9, 7, 2, 1};
    var solver = new NumbersSolver(tiles);

    for (int value : solver.reachableValues()) {
      if (solver.minSteps(value).orElseThrow() == 0) {
        continue;
      }
      var solution = solver.solve(value).orElseThrow();
      assertThat(StepReplayer.replay(tiles, solution.steps()))
          .as("value %d", value)
          .isEqualTo(value);
    }
  }

  @Test
  void minStepsIsExactNotAnUpperBound() {
    // A trivial pair: 5 and 3 reach 8 in exactly one step, never fewer, never more.
    var solver = new NumbersSolver(new int[] {5, 3});

    assertThat(solver.minSteps(8)).hasValue(1);
  }

  @Test
  void singleTileNeedsZeroSteps() {
    var solver = new NumbersSolver(new int[] {7, 3});

    assertThat(solver.minSteps(7)).hasValue(0);
    assertThat(solver.solve(7).orElseThrow().steps()).isEmpty();
  }

  @Test
  void unreachableValueIsAbsent() {
    var solver = new NumbersSolver(new int[] {2, 2});

    // 2+2=4, 2*2=4, 2/2=1 (divisor is 2, not 1, so the "no division by 1" rule doesn't
    // exclude it), 2-2 rejected (non-positive, not strictly greater). 1, 2, and 4 reachable.
    assertThat(solver.reachableValues()).containsExactly(1, 2, 4);
    assertThat(solver.minSteps(3)).isEmpty();
    assertThat(solver.solve(999)).isEmpty();
  }

  @Test
  void solutionCountCollapsesReorderedEquivalentSolutions() {
    // 100*4+9 and 9+4*100 are the same equation in different step order.
    var solver = new NumbersSolver(new int[] {100, 4, 9});

    assertThat(solver.solutionCount(409)).isEqualTo(1);
  }

  @Test
  void reachableValuesIncludeMultiStepCombinations() {
    var solver = new NumbersSolver(new int[] {2, 3, 4});
    // (2+3)*4 = 20 requires all three tiles.
    assertThat(solver.reachableValues()).contains(20);
    assertThat(solver.minSteps(20)).hasValue(2);
  }

  @Test
  void nearMissCountCountsReachableValuesWithinRadius() {
    var solver = new NumbersSolver(new int[] {100, 25, 9, 7, 2, 1});
    int nearMisses = solver.nearMissCount(409, 9);

    assertThat(nearMisses).isGreaterThanOrEqualTo(1); // 409 itself, at minimum
    assertThat(nearMisses)
        .isLessThanOrEqualTo(
            (int) solver.reachableValues().stream().filter(v -> Math.abs(v - 409) <= 9).count());
  }

  @Test
  void everyStepInTheShortestSolutionCanBeReplayedInOrder() {
    int[] tiles = {50, 8, 3, 2};
    var solver = new NumbersSolver(tiles);
    int target =
        solver.reachableValues().stream()
            .filter(v -> solver.minSteps(v).orElse(0) >= 2)
            .findFirst()
            .orElseThrow();
    List<Step> steps = solver.solve(target).orElseThrow().steps();

    assertThat(StepReplayer.replay(tiles, steps)).isEqualTo(target);
    assertThat(steps.size()).isEqualTo(solver.minSteps(target).orElseThrow());
  }
}
