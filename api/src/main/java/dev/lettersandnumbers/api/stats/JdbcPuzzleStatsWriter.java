package dev.lettersandnumbers.api.stats;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plain SQL upserts, not JPA entities — an aggregate row is never loaded into a persistence context
 * and mutated; it's incremented in place. Histogram buckets are updated as a direct array-element
 * assignment ({@code hist[idx] = hist[idx] + 1}) rather than read-modify-write of the whole array,
 * so two concurrent submits for the same puzzle both land instead of one clobbering the other.
 */
@Component
public class JdbcPuzzleStatsWriter implements PuzzleStatsWriter {

  private final JdbcTemplate jdbc;

  public JdbcPuzzleStatsWriter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(
      propagation = Propagation.MANDATORY) // must run inside the caller's play-insert transaction
  public void recordLetterPlay(long letterPuzzleId, int score, boolean valid, String word) {
    jdbc.update(
        """
        insert into letter_puzzle_stats (letter_puzzle_id, plays, score_sum, invalid_plays)
        values (?, 1, ?, ?)
        on conflict (letter_puzzle_id) do update set
          plays = letter_puzzle_stats.plays + 1,
          score_sum = letter_puzzle_stats.score_sum + excluded.score_sum,
          invalid_plays = letter_puzzle_stats.invalid_plays + excluded.invalid_plays
        """,
        letterPuzzleId,
        score,
        valid ? 0 : 1);

    // hist index is 1-based (Postgres arrays) and score 0..9 maps directly to slots 1..10.
    jdbc.update(
        "update letter_puzzle_stats set hist[?] = hist[?] + 1 where letter_puzzle_id = ?",
        score + 1,
        score + 1,
        letterPuzzleId);

    if (valid && word != null && !word.isBlank()) {
      jdbc.update(
          """
          insert into letter_puzzle_word_tally (letter_puzzle_id, word, plays)
          values (?, ?, 1)
          on conflict (letter_puzzle_id, word) do update set
            plays = letter_puzzle_word_tally.plays + 1
          """,
          letterPuzzleId,
          word);
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordNumberPlay(
      long numberPuzzleId,
      int score,
      boolean solved,
      String solutionSignature,
      String exampleStepsJson) {
    jdbc.update(
        """
        insert into number_puzzle_stats (number_puzzle_id, plays, solved_plays, score_sum)
        values (?, 1, ?, ?)
        on conflict (number_puzzle_id) do update set
          plays = number_puzzle_stats.plays + 1,
          solved_plays = number_puzzle_stats.solved_plays + excluded.solved_plays,
          score_sum = number_puzzle_stats.score_sum + excluded.score_sum
        """,
        numberPuzzleId,
        solved ? 1 : 0,
        score);

    // hist index is 1-based and the capped score 0..10 maps directly to slots 1..11.
    jdbc.update(
        "update number_puzzle_stats set hist[?] = hist[?] + 1 where number_puzzle_id = ?",
        score + 1,
        score + 1,
        numberPuzzleId);

    if (solutionSignature != null) {
      jdbc.update(
          """
          insert into number_puzzle_solution_tally (number_puzzle_id, solution_signature, plays, example_steps)
          values (?, ?, 1, ?::jsonb)
          on conflict (number_puzzle_id, solution_signature) do update set
            plays = number_puzzle_solution_tally.plays + 1
          """,
          numberPuzzleId,
          solutionSignature,
          exampleStepsJson);
    }
  }
}
