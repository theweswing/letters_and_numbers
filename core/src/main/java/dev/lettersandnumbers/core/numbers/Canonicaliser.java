package dev.lettersandnumbers.core.numbers;

/**
 * Serialises an {@link ExpressionTree} into a canonical prefix-form signature, so two players who
 * reached the same result via a different step order collapse to one tally entry.
 * docs/02-CONTENT-GENERATION.md §3.5.
 *
 * <pre>{@code
 * (100 × 4) + 9   ->  "+(9,×(4,100))"
 * 9 + (4 × 100)   ->  "+(9,×(4,100))"     same signature
 * }</pre>
 *
 * Commutative operators ({@code +}, {@code ×}) sort their two children by <em>numeric value</em>
 * (serialised text as a tiebreak only when both children evaluate to the same value) so operand
 * order doesn't matter; {@code -} and {@code ÷} keep left/right as given, since swapping them
 * changes the result. Sorting by the serialised string directly doesn't work — {@code "100"} sorts
 * before {@code "4"} lexicographically, which would make {@code 100 × 4} and {@code 4 × 100}
 * diverge.
 */
public final class Canonicaliser {

  private Canonicaliser() {}

  public static String signature(ExpressionTree tree) {
    if (tree instanceof ExpressionTree.Leaf leaf) {
      return Integer.toString(leaf.value());
    }
    var binary = (ExpressionTree.BinaryOp) tree;
    String left = signature(binary.left());
    String right = signature(binary.right());
    if (isCommutative(binary.op())
        && shouldSwap(binary.left().value(), binary.right().value(), left, right)) {
      String swap = left;
      left = right;
      right = swap;
    }
    return symbol(binary.op()) + "(" + left + "," + right + ")";
  }

  private static boolean shouldSwap(
      int leftValue, int rightValue, String leftSignature, String rightSignature) {
    int byValue = Integer.compare(leftValue, rightValue);
    return byValue > 0 || (byValue == 0 && leftSignature.compareTo(rightSignature) > 0);
  }

  private static boolean isCommutative(Op op) {
    return op == Op.ADD || op == Op.MUL;
  }

  private static String symbol(Op op) {
    return switch (op) {
      case ADD -> "+";
      case SUB -> "-";
      case MUL -> "×";
      case DIV -> "÷";
    };
  }
}
