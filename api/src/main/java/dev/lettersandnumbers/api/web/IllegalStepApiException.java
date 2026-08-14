package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

/**
 * Wraps {@link dev.lettersandnumbers.core.numbers.IllegalStepException} at the API boundary with
 * the {@code stepIndex} the wire contract needs (docs/01-ARCHITECTURE.md §4.3): {@code
 * {"error":"ILLEGAL_STEP","stepIndex":1,"detail":"Tile 9 already used"}}.
 */
public class IllegalStepApiException extends ApiException {

  private final int stepIndex;

  public IllegalStepApiException(int stepIndex, String detail) {
    super(HttpStatus.UNPROCESSABLE_CONTENT, "ILLEGAL_STEP", detail);
    this.stepIndex = stepIndex;
  }

  public int stepIndex() {
    return stepIndex;
  }
}
