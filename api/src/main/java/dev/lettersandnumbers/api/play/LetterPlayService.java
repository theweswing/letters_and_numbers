package dev.lettersandnumbers.api.play;

import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.player.PlayerNotFoundException;
import dev.lettersandnumbers.api.player.PlayerService;
import dev.lettersandnumbers.api.puzzle.LetterPuzzle;
import dev.lettersandnumbers.api.puzzle.LetterPuzzleRepository;
import dev.lettersandnumbers.api.puzzle.LetterSetRepository;
import dev.lettersandnumbers.api.puzzle.PuzzleClock;
import dev.lettersandnumbers.api.stats.PuzzleStatsWriter;
import dev.lettersandnumbers.api.web.AlreadyPlayedException;
import dev.lettersandnumbers.api.web.PuzzleNotAvailableException;
import dev.lettersandnumbers.api.web.RoundExpiredException;
import dev.lettersandnumbers.api.web.RoundNotStartedException;
import dev.lettersandnumbers.core.letters.WordValidator;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Letters round lifecycle — docs/01-ARCHITECTURE.md §4.2, §6. {@code start} is idempotent (a
 * second call returns the same open round, never resets the clock); {@code submit} is idempotent
 * once a play is closed (a second call returns the existing result rather than erroring —
 * docs/03-ROADMAP.md's M2 acceptance criteria) and rejects anything arriving after {@code
 * deadlineAt + 3s}, closing the round at score 0 either way.
 */
@Service
public class LetterPlayService {

  private static final Duration ROUND_DURATION = Duration.ofSeconds(60);
  private static final Duration LATE_GRACE = Duration.ofSeconds(3);

  private final LetterPuzzleRepository letterPuzzleRepository;
  private final LetterPlayRepository letterPlayRepository;
  private final LetterSetRepository letterSetRepository;
  private final PlayerService playerService;
  private final PuzzleClock clock;
  private final PuzzleStatsWriter statsWriter;

  public LetterPlayService(
      LetterPuzzleRepository letterPuzzleRepository,
      LetterPlayRepository letterPlayRepository,
      LetterSetRepository letterSetRepository,
      PlayerService playerService,
      PuzzleClock clock,
      PuzzleStatsWriter statsWriter) {
    this.letterPuzzleRepository = letterPuzzleRepository;
    this.letterPlayRepository = letterPlayRepository;
    this.letterSetRepository = letterSetRepository;
    this.playerService = playerService;
    this.clock = clock;
    this.statsWriter = statsWriter;
  }

  @Transactional
  public LetterStartResponse start(UUID playerId, long puzzleId) {
    LetterPuzzle puzzle = loadAvailablePuzzle(puzzleId);
    Player player = loadPlayer(playerId);

    LetterPlay play =
        letterPlayRepository
            .findByPlayerAndLetterPuzzle(player, puzzle)
            .map(LetterPlayService::rejectIfAlreadyPlayed)
            .orElseGet(() -> openNewRound(player, puzzle));

    return new LetterStartResponse(
        puzzle.getDisplayLetters(), play.getStartedAt(), play.getDeadlineAt(), clock.now());
  }

  // noRollbackFor: RoundExpiredException is thrown *after* the round has already been closed
  // at score 0 in this same method — Spring's default rollback-on-RuntimeException would
  // otherwise silently undo that write, leaving the round open contrary to docs/03-ROADMAP.md's
  // M2 acceptance criterion ("closes the round at score 0"). The exception still propagates to
  // the client as a 409; only the transaction's fate changes.
  @Transactional(noRollbackFor = RoundExpiredException.class)
  public LetterSubmitResponse submit(UUID playerId, long puzzleId, String rawWord) {
    LetterPuzzle puzzle = loadAvailablePuzzle(puzzleId);
    Player player = loadPlayer(playerId);
    LetterPlay play =
        letterPlayRepository
            .findByPlayerAndLetterPuzzle(player, puzzle)
            .orElseThrow(RoundNotStartedException::new);

    if (play.isSubmitted()) {
      return toResponse(play);
    }

    Instant now = clock.now();
    String submittedWord = normalize(rawWord);

    if (now.isAfter(play.getDeadlineAt().plus(LATE_GRACE))) {
      play.recordSubmission(now, submittedWord, (short) 0, false);
      statsWriter.recordLetterPlay(puzzle.getId(), 0, false, null);
      throw new RoundExpiredException();
    }

    // An invalid or blank word is a normal *outcome*, not a rejection — docs/00-OVERVIEW.md
    // §2.1: "Invalid or blank ⇒ score 0." This is why WORD_NOT_IN_SET, though listed among
    // docs/01-ARCHITECTURE.md §4.4's stable error codes, is never thrown here: submit always
    // returns 200 with {valid: false, score: 0} rather than an error for this case.
    Set<String> validWords = letterSetRepository.findWordsBySetId(puzzle.getLetterSet().getId());
    String lowercase = submittedWord == null ? "" : submittedWord.toLowerCase(Locale.ROOT);
    boolean valid = !lowercase.isBlank() && new WordValidator(validWords).isValid(lowercase);
    short score = (short) (valid ? lowercase.length() : 0);

    play.recordSubmission(now, submittedWord, score, valid);
    statsWriter.recordLetterPlay(puzzle.getId(), score, valid, valid ? lowercase : null);

    return toResponse(play);
  }

  private LetterPlay openNewRound(Player player, LetterPuzzle puzzle) {
    Instant now = clock.now();
    LetterPlay play = new LetterPlay(player, puzzle, now, now.plus(ROUND_DURATION), PlayMode.DAILY);
    return letterPlayRepository.save(play);
  }

  private static LetterPlay rejectIfAlreadyPlayed(LetterPlay existing) {
    if (existing.isSubmitted()) {
      throw new AlreadyPlayedException();
    }
    return existing;
  }

  private LetterPuzzle loadAvailablePuzzle(long puzzleId) {
    LetterPuzzle puzzle =
        letterPuzzleRepository.findById(puzzleId).orElseThrow(PuzzleNotAvailableException::new);
    // A future-dated puzzle must never return tiles — the off-by-one that leaks tomorrow's
    // puzzle (docs/06-SECURITY.md §4). Checked on every call, not just start.
    if (puzzle.getPuzzleDate().isAfter(clock.today())) {
      throw new PuzzleNotAvailableException();
    }
    return puzzle;
  }

  private Player loadPlayer(UUID playerId) {
    return playerService.find(playerId).orElseThrow(() -> new PlayerNotFoundException(playerId));
  }

  private static String normalize(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
  }

  private static LetterSubmitResponse toResponse(LetterPlay play) {
    return new LetterSubmitResponse(
        play.getId(),
        play.getWord(),
        Boolean.TRUE.equals(play.getValid()),
        play.getScore(),
        play.getSubmittedAt());
  }
}
