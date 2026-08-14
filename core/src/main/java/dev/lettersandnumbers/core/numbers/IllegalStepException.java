package dev.lettersandnumbers.core.numbers;

/**
 * Thrown by {@link StepReplayer} for a step list that isn't legal — reusing a tile, non-exact
 * division, non-positive subtraction, an intermediate that doesn't exist yet, or an empty list. The
 * {@code api} module maps this to the {@code ILLEGAL_STEP} problem-detail response
 * (docs/01-ARCHITECTURE.md §4.3); {@code core} only needs to say what went wrong.
 */
public final class IllegalStepException extends RuntimeException {

  private final int stepIndex;

  public IllegalStepException(int stepIndex, String message) {
    super(message);
    this.stepIndex = stepIndex;
  }

  /** -1 if the problem is with the step list as a whole (e.g. it's empty), not one step. */
  public int stepIndex() {
    return stepIndex;
  }
}
