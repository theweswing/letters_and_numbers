package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a submit arrives after {@code deadlineAt + 3s}. The caller is responsible for closing
 * the round at score 0 before throwing this — docs/01-ARCHITECTURE.md §6 rule 3.
 */
public class RoundExpiredException extends ApiException {

  public RoundExpiredException() {
    super(HttpStatus.CONFLICT, "ROUND_EXPIRED", "The round's deadline has passed");
  }
}
