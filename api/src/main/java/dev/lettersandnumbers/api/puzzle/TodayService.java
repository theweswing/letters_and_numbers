package dev.lettersandnumbers.api.puzzle;

import dev.lettersandnumbers.api.play.LetterPlay;
import dev.lettersandnumbers.api.play.LetterPlayRepository;
import dev.lettersandnumbers.api.play.NumberPlay;
import dev.lettersandnumbers.api.play.NumberPlayRepository;
import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.player.PlayerService;
import dev.lettersandnumbers.api.web.PuzzleNotAvailableException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves {@code GET /puzzles/today} — docs/01-ARCHITECTURE.md §4.2. Metadata only; tiles arrive
 * only from {@code start}. Repository access lives here, not in {@link TodayController} — CLAUDE.md
 * "Controllers are thin: parse, delegate to a service, map to a DTO. No repository access."
 */
@Service
public class TodayService {

  private final PuzzleClock clock;
  private final LetterPuzzleRepository letterPuzzleRepository;
  private final NumberPuzzleRepository numberPuzzleRepository;
  private final LetterPlayRepository letterPlayRepository;
  private final NumberPlayRepository numberPlayRepository;
  private final PlayerService playerService;

  public TodayService(
      PuzzleClock clock,
      LetterPuzzleRepository letterPuzzleRepository,
      NumberPuzzleRepository numberPuzzleRepository,
      LetterPlayRepository letterPlayRepository,
      NumberPlayRepository numberPlayRepository,
      PlayerService playerService) {
    this.clock = clock;
    this.letterPuzzleRepository = letterPuzzleRepository;
    this.numberPuzzleRepository = numberPuzzleRepository;
    this.letterPlayRepository = letterPlayRepository;
    this.numberPlayRepository = numberPlayRepository;
    this.playerService = playerService;
  }

  @Transactional(readOnly = true)
  public TodayResponse today(UUID playerId) {
    var today = clock.today();
    LetterPuzzle letterPuzzle =
        letterPuzzleRepository
            .findByPuzzleDate(today)
            .orElseThrow(PuzzleNotAvailableException::new);
    NumberPuzzle numberPuzzle =
        numberPuzzleRepository
            .findByPuzzleDate(today)
            .orElseThrow(PuzzleNotAvailableException::new);

    Player player = playerService.find(playerId).orElseThrow();

    return new TodayResponse(
        new PuzzleStub(
            letterPuzzle.getId(),
            letterPuzzle.getPuzzleNumber(),
            today,
            letterStatus(player, letterPuzzle)),
        new PuzzleStub(
            numberPuzzle.getId(),
            numberPuzzle.getPuzzleNumber(),
            today,
            numberStatus(player, numberPuzzle)));
  }

  private PuzzleStatus letterStatus(Player player, LetterPuzzle puzzle) {
    return letterPlayRepository
        .findByPlayerAndLetterPuzzle(player, puzzle)
        .map(LetterPlay::isSubmitted)
        .map(submitted -> submitted ? PuzzleStatus.COMPLETED : PuzzleStatus.IN_PROGRESS)
        .orElse(PuzzleStatus.NOT_STARTED);
  }

  private PuzzleStatus numberStatus(Player player, NumberPuzzle puzzle) {
    return numberPlayRepository
        .findByPlayerAndNumberPuzzle(player, puzzle)
        .map(NumberPlay::isSubmitted)
        .map(submitted -> submitted ? PuzzleStatus.COMPLETED : PuzzleStatus.IN_PROGRESS)
        .orElse(PuzzleStatus.NOT_STARTED);
  }
}
