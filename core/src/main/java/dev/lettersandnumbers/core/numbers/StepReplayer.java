package dev.lettersandnumbers.core.numbers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Replays a step list against a tile set and returns the final value — the runtime authority for
 * both the API's {@code submit} handler and the generator's self-tests
 * (docs/02-CONTENT-GENERATION.md §3.4). Never trust a client's computed result; replay it.
 *
 * <p>The pool is keyed by <em>value</em>, not tile identity: two tiles worth 4 are interchangeable,
 * and an intermediate result of 4 is equally usable. Only the count of each available value
 * matters.
 */
public final class StepReplayer {

  private StepReplayer() {}

  public static int replay(int[] tiles, List<Step> steps) {
    if (steps.isEmpty()) {
      throw new IllegalStepException(-1, "Step list must not be empty");
    }

    Map<Integer, Integer> pool = new HashMap<>();
    for (int tile : tiles) {
      pool.merge(tile, 1, Integer::sum);
    }

    int last = 0;
    for (int i = 0; i < steps.size(); i++) {
      Step step = steps.get(i);
      take(pool, step.a(), i);
      take(pool, step.b(), i);

      int result = apply(step, i);

      pool.merge(result, 1, Integer::sum);
      last = result;
    }
    return last;
  }

  /** {@code true} without throwing — used by property tests that just want a boolean. */
  public static boolean isLegal(int[] tiles, List<Step> steps) {
    try {
      replay(tiles, steps);
      return true;
    } catch (IllegalStepException e) {
      return false;
    }
  }

  private static int apply(Step step, int stepIndex) {
    int a = step.a();
    int b = step.b();
    return switch (step.op()) {
      case ADD -> a + b;
      case MUL -> a * b;
      case SUB -> {
        int result = a - b;
        if (result <= 0) {
          throw new IllegalStepException(
              stepIndex, "Subtraction must be positive: " + a + " - " + b + " = " + result);
        }
        yield result;
      }
      case DIV -> {
        if (b == 0 || b == 1 || a % b != 0) {
          throw new IllegalStepException(
              stepIndex, "Division must be exact and non-trivial: " + a + " / " + b);
        }
        yield a / b;
      }
    };
  }

  private static void take(Map<Integer, Integer> pool, int value, int stepIndex) {
    Integer count = pool.get(value);
    if (count == null || count == 0) {
      throw new IllegalStepException(stepIndex, "Tile " + value + " not available");
    }
    if (count == 1) {
      pool.remove(value);
    } else {
      pool.put(value, count - 1);
    }
  }
}
