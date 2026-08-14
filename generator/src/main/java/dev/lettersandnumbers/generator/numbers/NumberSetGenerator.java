package dev.lettersandnumbers.generator.numbers;

import dev.lettersandnumbers.core.numbers.NumbersSolver;
import dev.lettersandnumbers.core.numbers.Op;
import dev.lettersandnumbers.core.numbers.Step;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Draws tile sets and picks a target for each, per docs/02-CONTENT-GENERATION.md §3.1 and §3.3.
 * Deterministic given the seed the {@link Random} was constructed with.
 */
public final class NumberSetGenerator {

  private static final List<Integer> LARGE_TILES = List.of(25, 50, 75, 100);
  private static final int MIN_TARGET = 101;
  private static final int MAX_TARGET = 999;
  private static final int MIN_STEPS_FLOOR = 3;
  private static final int NEAR_MISS_RADIUS = 9;
  private static final int MAX_DRAW_ATTEMPTS = 200;

  private final Random random;

  public NumberSetGenerator(Random random) {
    this.random = random;
  }

  /**
   * Draws tile sets until one has a usable target, and returns it. Real tile sets are rich enough
   * (docs §6: typically ~850-900 of 899 possible values reachable) that this should essentially
   * never need more than one attempt; the retry loop exists for the degenerate tail, not as the
   * normal path.
   */
  public NumberSetCandidate generateOne() {
    for (int attempt = 0; attempt < MAX_DRAW_ATTEMPTS; attempt++) {
      int[] tiles = drawTiles();
      var solver = new NumbersSolver(tiles);
      List<Integer> candidates = eligibleTargets(solver);
      if (candidates.isEmpty()) {
        continue;
      }
      int target = selectTarget(solver, candidates);
      var solution = solver.solve(target).orElseThrow();
      int minSteps = solver.minSteps(target).orElseThrow();
      int solutionCount = solver.solutionCount(target);
      int nearMissCount = solver.nearMissCount(target, NEAR_MISS_RADIUS);
      int largeCount = (int) java.util.Arrays.stream(tiles).filter(LARGE_TILES::contains).count();

      return new NumberSetCandidate(
          tiles,
          target,
          largeCount,
          minSteps,
          solutionCount,
          solution.steps(),
          difficultyBucket(minSteps, solutionCount),
          nearMissCount);
    }
    throw new IllegalStateException(
        "No usable target found in "
            + MAX_DRAW_ATTEMPTS
            + " draws — tile pool may be misconfigured");
  }

  private int[] drawTiles() {
    int largeCount = drawLargeCount();

    List<Integer> largePool = new ArrayList<>(LARGE_TILES);
    Collections.shuffle(largePool, random);
    List<Integer> larges = largePool.subList(0, largeCount);

    List<Integer> smallPool = new ArrayList<>();
    for (int value = 1; value <= 10; value++) {
      smallPool.add(value);
      smallPool.add(value); // each small value available at most twice
    }
    Collections.shuffle(smallPool, random);
    List<Integer> smalls = smallPool.subList(0, 6 - largeCount);

    int[] tiles = new int[6];
    int i = 0;
    for (int large : larges) {
      tiles[i++] = large;
    }
    for (int small : smalls) {
      tiles[i++] = small;
    }
    return tiles;
  }

  /** {@code largeCount ~ weighted{0:2%, 1:18%, 2:60%, 3:15%, 4:5%}} — docs §3.1. */
  private int drawLargeCount() {
    double r = random.nextDouble();
    if (r < 0.02) {
      return 0;
    } else if (r < 0.20) {
      return 1;
    } else if (r < 0.80) {
      return 2;
    } else if (r < 0.95) {
      return 3;
    } else {
      return 4;
    }
  }

  private List<Integer> eligibleTargets(NumbersSolver solver) {
    List<Integer> eligible = new ArrayList<>();
    for (int value : solver.reachableValues()) {
      if (value < MIN_TARGET || value > MAX_TARGET) {
        continue;
      }
      if (solver.minSteps(value).orElseThrow() < MIN_STEPS_FLOOR) {
        continue;
      }
      eligible.add(value);
    }
    return eligible;
  }

  /**
   * Weighted-random pick among the eligible targets — docs §3.3 step 3. All three preferences are
   * qualitative ("prefer," "mild preference against") in the source document; the exact weights
   * below are this generator's reasonable interpretation of them, tunable the same way
   * LetterSetScorer's difficulty formula is.
   */
  private int selectTarget(NumbersSolver solver, List<Integer> candidates) {
    List<Integer> solutionCounts = candidates.stream().map(solver::solutionCount).sorted().toList();

    double[] weights = new double[candidates.size()];
    double totalWeight = 0;
    for (int i = 0; i < candidates.size(); i++) {
      int target = candidates.get(i);
      double weight = 1.0;

      var solution = solver.solve(target).orElseThrow();
      boolean usesMulOrDiv =
          solution.steps().stream().map(Step::op).anyMatch(op -> op == Op.MUL || op == Op.DIV);
      if (usesMulOrDiv) {
        weight *= 3.0;
      }

      int solutionCount = solver.solutionCount(target);
      int percentile = percentileRank(solutionCounts, solutionCount);
      if (percentile >= 20 && percentile <= 80) {
        weight *= 2.0;
      }

      if (target % 10 == 0 || target % 25 == 0) {
        weight *= 0.5;
      }

      weights[i] = weight;
      totalWeight += weight;
    }

    double pick = random.nextDouble() * totalWeight;
    double cumulative = 0;
    for (int i = 0; i < candidates.size(); i++) {
      cumulative += weights[i];
      if (pick <= cumulative) {
        return candidates.get(i);
      }
    }
    return candidates.get(candidates.size() - 1); // floating-point fallback
  }

  private static int percentileRank(List<Integer> sortedValues, int value) {
    int countBelowOrEqual = 0;
    for (int v : sortedValues) {
      if (v <= value) {
        countBelowOrEqual++;
      }
    }
    return (int) Math.round(100.0 * countBelowOrEqual / sortedValues.size());
  }

  private static int difficultyBucket(int minSteps, int solutionCount) {
    double raw = minSteps - 0.5 * Math.log10(solutionCount + 1);
    return (int) Math.clamp(Math.round(raw), 1, 5);
  }
}
