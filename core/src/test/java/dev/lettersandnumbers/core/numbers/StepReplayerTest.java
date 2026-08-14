package dev.lettersandnumbers.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Every illegal-step case listed as an M1 acceptance criterion in docs/03-ROADMAP.md, against the
 * exact rules in docs/02-CONTENT-GENERATION.md §3.4.
 */
class StepReplayerTest {

  @Test
  void rejectsAnEmptyStepList() {
    assertThatThrownBy(() -> StepReplayer.replay(new int[] {5, 3}, List.of()))
        .isInstanceOf(IllegalStepException.class)
        .hasMessageContaining("empty");
  }

  @Test
  void rejectsReusingATile() {
    // Tiles: [5, 3]. Using 5 twice.
    var steps = List.of(new Step(5, Op.ADD, 3), new Step(5, Op.ADD, 1));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {5, 3}, steps))
        .isInstanceOf(IllegalStepException.class)
        .hasMessageContaining("not available");
  }

  @Test
  void rejectsNonExactDivision() {
    var steps = List.of(new Step(7, Op.DIV, 2));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {7, 2}, steps))
        .isInstanceOf(IllegalStepException.class)
        .hasMessageContaining("exact");
  }

  @Test
  void rejectsDivisionByOneAsTrivial() {
    var steps = List.of(new Step(7, Op.DIV, 1));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {7, 1}, steps))
        .isInstanceOf(IllegalStepException.class);
  }

  @Test
  void rejectsNonPositiveSubtraction() {
    var steps = List.of(new Step(3, Op.SUB, 5));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {3, 5}, steps))
        .isInstanceOf(IllegalStepException.class)
        .hasMessageContaining("positive");
  }

  @Test
  void rejectsSubtractionThatResultsInExactlyZero() {
    var steps = List.of(new Step(5, Op.SUB, 5));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {5, 5}, steps))
        .isInstanceOf(IllegalStepException.class);
  }

  @Test
  void rejectsReferencingAnIntermediateThatDoesNotExistYet() {
    // Step 0 would produce 8 (5+3), but step 1 tries to use 8 before it exists — written the
    // wrong way around, referencing a later step's output.
    var steps = List.of(new Step(8, Op.ADD, 1), new Step(5, Op.ADD, 3));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {5, 3, 1}, steps))
        .isInstanceOf(IllegalStepException.class)
        .hasMessageContaining("not available");
  }

  @Test
  void acceptsAValidMultiStepSolution() {
    int[] tiles = {100, 4, 9};
    var steps = List.of(new Step(100, Op.MUL, 4), new Step(400, Op.ADD, 9));

    assertThat(StepReplayer.replay(tiles, steps)).isEqualTo(409);
  }

  @Test
  void reusingAnIntermediateResultTwiceIsCorrectlyRejected() {
    // 5+3=8 produces one 8. Using it twice should fail on the second reference.
    var steps = List.of(new Step(5, Op.ADD, 3), new Step(8, Op.ADD, 8));

    assertThatThrownBy(() -> StepReplayer.replay(new int[] {5, 3}, steps))
        .isInstanceOf(IllegalStepException.class);
  }

  @Test
  void aDuplicateTileValueMayBeUsedOnceEach() {
    // Two tiles worth 2: both are legitimately available.
    var steps = List.of(new Step(2, Op.ADD, 2));

    assertThat(StepReplayer.replay(new int[] {2, 2, 5}, steps)).isEqualTo(4);
  }

  @Test
  void isLegalReturnsFalseInsteadOfThrowing() {
    assertThat(StepReplayer.isLegal(new int[] {5, 3}, List.of())).isFalse();
    assertThat(
            StepReplayer.isLegal(
                new int[] {100, 4, 9}, List.of(new Step(100, Op.MUL, 4), new Step(400, Op.ADD, 9))))
        .isTrue();
  }
}
