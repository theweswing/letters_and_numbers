package dev.lettersandnumbers.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** docs/02-CONTENT-GENERATION.md §3.5's own worked example, plus the non-commutative case. */
class CanonicaliserTest {

  @Test
  void reorderedCommutativeStepsProduceTheSameSignature() {
    int[] tiles = {100, 4, 9};

    var treeA =
        ExpressionTree.build(tiles, List.of(new Step(100, Op.MUL, 4), new Step(400, Op.ADD, 9)));
    var treeB =
        ExpressionTree.build(tiles, List.of(new Step(4, Op.MUL, 100), new Step(9, Op.ADD, 400)));

    assertThat(Canonicaliser.signature(treeA)).isEqualTo("+(9,×(4,100))");
    assertThat(Canonicaliser.signature(treeA)).isEqualTo(Canonicaliser.signature(treeB));
  }

  @Test
  void subtractionAndDivisionPreserveOperandOrder() {
    int[] tiles = {10, 3};
    var tree = ExpressionTree.build(tiles, List.of(new Step(10, Op.SUB, 3)));

    assertThat(Canonicaliser.signature(tree)).isEqualTo("-(10,3)");
  }

  @Test
  void differentOperandOrderForNonCommutativeOpsIsADifferentSignature() {
    // 10-3 and 3-10 are different equations (one of them illegal, but the signature layer
    // doesn't know that — StepReplayer is what rejects 3-10). Confirm they'd diverge.
    int[] tiles = {10, 3};
    var tenMinusThree = ExpressionTree.build(tiles, List.of(new Step(10, Op.SUB, 3)));

    assertThat(Canonicaliser.signature(tenMinusThree)).isNotEqualTo("-(3,10)");
  }
}
