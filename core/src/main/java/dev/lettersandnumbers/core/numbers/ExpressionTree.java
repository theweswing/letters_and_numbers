package dev.lettersandnumbers.core.numbers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A solution represented as a tree rather than a flat step list — what {@link Canonicaliser}
 * serialises. docs/02-CONTENT-GENERATION.md §3.5.
 */
public sealed interface ExpressionTree {

  int value();

  record Leaf(int value) implements ExpressionTree {}

  record BinaryOp(Op op, int value, ExpressionTree left, ExpressionTree right)
      implements ExpressionTree {}

  /**
   * Builds the tree for a step list's final result, validating it the same way {@link StepReplayer}
   * does (a malformed list throws {@link IllegalStepException} here too, before any tree is built).
   */
  static ExpressionTree build(int[] tiles, List<Step> steps) {
    if (steps.isEmpty()) {
      throw new IllegalStepException(-1, "Step list must not be empty");
    }

    Map<Integer, Deque<ExpressionTree>> pool = new HashMap<>();
    for (int tile : tiles) {
      pool.computeIfAbsent(tile, k -> new ArrayDeque<>()).push(new Leaf(tile));
    }

    ExpressionTree last = null;
    for (int i = 0; i < steps.size(); i++) {
      Step step = steps.get(i);
      ExpressionTree left = take(pool, step.a(), i);
      ExpressionTree right = take(pool, step.b(), i);

      int result = applyChecked(step, i);

      ExpressionTree node = new BinaryOp(step.op(), result, left, right);
      pool.computeIfAbsent(result, k -> new ArrayDeque<>()).push(node);
      last = node;
    }
    return last;
  }

  private static int applyChecked(Step step, int stepIndex) {
    int a = step.a();
    int b = step.b();
    return switch (step.op()) {
      case ADD -> a + b;
      case MUL -> a * b;
      case SUB -> {
        int result = a - b;
        if (result <= 0) {
          throw new IllegalStepException(
              stepIndex, "Subtraction must be positive: " + a + " - " + b);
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

  private static ExpressionTree take(
      Map<Integer, Deque<ExpressionTree>> pool, int value, int stepIndex) {
    Deque<ExpressionTree> available = pool.get(value);
    if (available == null || available.isEmpty()) {
      throw new IllegalStepException(stepIndex, "Tile " + value + " not available");
    }
    return available.pop();
  }

  /** Flattens the tree back into a step list, in dependency order. */
  static List<Step> toSteps(ExpressionTree tree) {
    List<Step> steps = new ArrayList<>();
    collect(tree, steps);
    return steps;
  }

  private static void collect(ExpressionTree tree, List<Step> out) {
    if (tree instanceof BinaryOp binaryOp) {
      collect(binaryOp.left(), out);
      collect(binaryOp.right(), out);
      out.add(new Step(binaryOp.left().value(), binaryOp.op(), binaryOp.right().value()));
    }
  }
}
