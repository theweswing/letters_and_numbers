package dev.lettersandnumbers.api.stats;

/**
 * The single seam every aggregate write goes through — docs/09-SCALING.md §4.1. Not because the
 * direct upsert below needs the indirection today (it's correct at our scale), but because there is
 * exactly one stats row per puzzle per day, so every submit that day contends for the same row
 * lock. Routing every write through one interface means the fix (sharded counters, if it's ever
 * needed) is a swapped implementation, not an excavation through every call site. Do not scatter
 * aggregate updates across services.
 */
public interface PuzzleStatsWriter {

  /**
   * {@code word} is only tallied when {@code valid} is true — docs/01-ARCHITECTURE.md §3.5's word
   * tally exists to answer "what did people play," not "what did people guess wrong."
   */
  void recordLetterPlay(long letterPuzzleId, int score, boolean valid, String word);

  /**
   * {@code solutionSignature}/{@code exampleStepsJson} may be null when nothing was submitted
   * (docs/00-OVERVIEW.md §2.2: "Producing nothing ⇒ 10") — there's no shape to tally in that case.
   */
  void recordNumberPlay(
      long numberPuzzleId,
      int score,
      boolean solved,
      String solutionSignature,
      String exampleStepsJson);
}
