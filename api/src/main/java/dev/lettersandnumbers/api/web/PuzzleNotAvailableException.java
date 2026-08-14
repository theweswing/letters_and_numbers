package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

/**
 * A future-dated or non-existent puzzle. Never let this branch return tiles — that's the classic
 * off-by-one that leaks tomorrow's puzzle (docs/06-SECURITY.md §4).
 */
public class PuzzleNotAvailableException extends ApiException {

  public PuzzleNotAvailableException() {
    super(HttpStatus.NOT_FOUND, "PUZZLE_NOT_AVAILABLE", "That puzzle is not available");
  }
}
