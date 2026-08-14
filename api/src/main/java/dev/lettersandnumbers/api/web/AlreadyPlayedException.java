package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

/**
 * Thrown by {@code start} when the player already submitted this puzzle — a completed round isn't
 * resumable; the client should show results instead (M6 makes this explicit for archive puzzles,
 * but the rule holds from M2: nothing about "second start" means "reopen a finished round"). {@code
 * submit} never throws this — a second submit is idempotent and returns the existing play, per
 * docs/03-ROADMAP.md's M2 acceptance criteria.
 */
public class AlreadyPlayedException extends ApiException {

  public AlreadyPlayedException() {
    super(HttpStatus.CONFLICT, "ALREADY_PLAYED", "This puzzle has already been played");
  }
}
