package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

public class RoundNotStartedException extends ApiException {

  public RoundNotStartedException() {
    super(HttpStatus.CONFLICT, "ROUND_NOT_STARTED", "Call start before submit for this puzzle");
  }
}
