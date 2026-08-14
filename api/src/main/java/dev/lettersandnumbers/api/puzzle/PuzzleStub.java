package dev.lettersandnumbers.api.puzzle;

import java.time.LocalDate;

/**
 * docs/01-ARCHITECTURE.md §4.2: {@code GET /puzzles/today} — metadata only. No tiles, ever, before
 * the player has called {@code start} (docs §4.1, the whole point of this endpoint existing
 * separately from {@code start}).
 */
public record PuzzleStub(long puzzleId, int puzzleNumber, LocalDate date, PuzzleStatus status) {}
