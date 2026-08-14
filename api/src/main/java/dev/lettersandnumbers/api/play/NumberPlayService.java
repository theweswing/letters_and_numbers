package dev.lettersandnumbers.api.play;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.player.PlayerNotFoundException;
import dev.lettersandnumbers.api.player.PlayerService;
import dev.lettersandnumbers.api.puzzle.NumberPuzzle;
import dev.lettersandnumbers.api.puzzle.NumberPuzzleRepository;
import dev.lettersandnumbers.api.puzzle.PuzzleClock;
import dev.lettersandnumbers.api.stats.PuzzleStatsWriter;
import dev.lettersandnumbers.api.web.AlreadyPlayedException;
import dev.lettersandnumbers.api.web.IllegalStepApiException;
import dev.lettersandnumbers.api.web.PuzzleNotAvailableException;
import dev.lettersandnumbers.api.web.RoundExpiredException;
import dev.lettersandnumbers.api.web.RoundNotStartedException;
import dev.lettersandnumbers.core.numbers.Canonicaliser;
import dev.lettersandnumbers.core.numbers.ExpressionTree;
import dev.lettersandnumbers.core.numbers.IllegalStepException;
import dev.lettersandnumbers.core.numbers.Op;
import dev.lettersandnumbers.core.numbers.Step;
import dev.lettersandnumbers.core.numbers.StepReplayer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Numbers round lifecycle — docs/01-ARCHITECTURE.md §4.2, §6; scoring per docs/00-OVERVIEW.md
 * §2.2. Numbers scores in the <em>opposite</em> direction from Letters — 0 is perfect, 10 is worst
 * — so "close the round harshly" means score 10 here, not 0; see the comment on {@link
 * #closeAtWorstScore}.
 */
@Service
public class NumberPlayService {

  private static final Duration ROUND_DURATION = Duration.ofSeconds(60);
  private static final Duration LATE_GRACE = Duration.ofSeconds(3);
  private static final int WORST_SCORE = 10; // docs/00-OVERVIEW.md §2.2: "Producing nothing ⇒ 10"

  private final NumberPuzzleRepository numberPuzzleRepository;
  private final NumberPlayRepository numberPlayRepository;
  private final PlayerService playerService;
  private final PuzzleClock clock;
  private final PuzzleStatsWriter statsWriter;
  private final ObjectMapper objectMapper;

  public NumberPlayService(
      NumberPuzzleRepository numberPuzzleRepository,
      NumberPlayRepository numberPlayRepository,
      PlayerService playerService,
      PuzzleClock clock,
      PuzzleStatsWriter statsWriter,
      ObjectMapper objectMapper) {
    this.numberPuzzleRepository = numberPuzzleRepository;
    this.numberPlayRepository = numberPlayRepository;
    this.playerService = playerService;
    this.clock = clock;
    this.statsWriter = statsWriter;
    this.objectMapper = objectMapper;
  }

  @Transactional
  public NumberStartResponse start(UUID playerId, long puzzleId) {
    NumberPuzzle puzzle = loadAvailablePuzzle(puzzleId);
    Player player = loadPlayer(playerId);

    NumberPlay play =
        numberPlayRepository
            .findByPlayerAndNumberPuzzle(player, puzzle)
            .map(NumberPlayService::rejectIfAlreadyPlayed)
            .orElseGet(() -> openNewRound(player, puzzle));

    return new NumberStartResponse(
        toBoxedList(puzzle.getDisplayTiles()),
        puzzle.getNumberSet().getTarget(),
        play.getStartedAt(),
        play.getDeadlineAt(),
        clock.now());
  }

  // noRollbackFor: see the identical comment on LetterPlayService.submit — RoundExpiredException
  // is thrown after the round has already been closed at the worst score, and the default
  // rollback-on-RuntimeException would otherwise silently undo that write.
  @Transactional(noRollbackFor = RoundExpiredException.class)
  public NumberSubmitResponse submit(UUID playerId, long puzzleId, List<StepRequest> stepRequests) {
    NumberPuzzle puzzle = loadAvailablePuzzle(puzzleId);
    Player player = loadPlayer(playerId);
    NumberPlay play =
        numberPlayRepository
            .findByPlayerAndNumberPuzzle(player, puzzle)
            .orElseThrow(RoundNotStartedException::new);

    if (play.isSubmitted()) {
      return toResponse(play);
    }

    Instant now = clock.now();
    int target = puzzle.getNumberSet().getTarget();

    if (now.isAfter(play.getDeadlineAt().plus(LATE_GRACE))) {
      closeAtWorstScore(play, now, target);
      throw new RoundExpiredException();
    }

    if (stepRequests == null || stepRequests.isEmpty()) {
      closeAtWorstScore(play, now, target);
      return toResponse(play);
    }

    int[] tiles = toIntArray(puzzle.getDisplayTiles());
    List<Step> steps = toCoreSteps(stepRequests);

    // An illegal step never closes the round — it's rejected so the client can correct and
    // retry before the deadline, not treated as a used attempt.
    int result = replay(tiles, steps);
    ExpressionTree tree = ExpressionTree.build(tiles, steps);
    String solutionSignature = Canonicaliser.signature(tree);

    int rawDifferential = Math.abs(result - target);
    short score = (short) Math.min(rawDifferential, WORST_SCORE);
    boolean solved = result == target;

    String stepsJson = writeJson(steps);
    play.recordSubmission(
        now, stepsJson, result, rawDifferential, score, solved, solutionSignature);
    statsWriter.recordNumberPlay(puzzle.getId(), score, solved, solutionSignature, stepsJson);

    return toResponse(play);
  }

  /**
   * The Numbers equivalent of "closes the round at score 0" for Letters: nothing usable was
   * produced in time, so the play closes at the documented worst outcome (docs/00-OVERVIEW.md §2.2
   * — "Producing nothing ⇒ 10"), not a literal 0, which would mean "perfect" here.
   */
  private void closeAtWorstScore(NumberPlay play, Instant now, int target) {
    play.recordSubmission(now, null, null, null, (short) WORST_SCORE, false, null);
    statsWriter.recordNumberPlay(play.getNumberPuzzle().getId(), WORST_SCORE, false, null, null);
  }

  private int replay(int[] tiles, List<Step> steps) {
    try {
      return StepReplayer.replay(tiles, steps);
    } catch (IllegalStepException e) {
      throw new IllegalStepApiException(e.stepIndex(), e.getMessage());
    }
  }

  private static List<Step> toCoreSteps(List<StepRequest> requests) {
    List<Step> steps = new ArrayList<>(requests.size());
    for (StepRequest request : requests) {
      steps.add(new Step(request.a(), parseOp(request.op()), request.b()));
    }
    return steps;
  }

  private static Op parseOp(String symbol) {
    return switch (symbol) {
      case "+" -> Op.ADD;
      case "-" -> Op.SUB;
      case "*" -> Op.MUL;
      case "/" -> Op.DIV;
      default -> throw new IllegalStepApiException(-1, "Unknown operator: " + symbol);
    };
  }

  private String writeJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialise steps", e);
    }
  }

  private NumberPlay openNewRound(Player player, NumberPuzzle puzzle) {
    Instant now = clock.now();
    NumberPlay play = new NumberPlay(player, puzzle, now, now.plus(ROUND_DURATION), PlayMode.DAILY);
    return numberPlayRepository.save(play);
  }

  private static NumberPlay rejectIfAlreadyPlayed(NumberPlay existing) {
    if (existing.isSubmitted()) {
      throw new AlreadyPlayedException();
    }
    return existing;
  }

  private NumberPuzzle loadAvailablePuzzle(long puzzleId) {
    NumberPuzzle puzzle =
        numberPuzzleRepository.findById(puzzleId).orElseThrow(PuzzleNotAvailableException::new);
    if (puzzle.getPuzzleDate().isAfter(clock.today())) {
      throw new PuzzleNotAvailableException();
    }
    return puzzle;
  }

  private Player loadPlayer(UUID playerId) {
    return playerService.find(playerId).orElseThrow(() -> new PlayerNotFoundException(playerId));
  }

  private static List<Integer> toBoxedList(short[] values) {
    List<Integer> boxed = new ArrayList<>(values.length);
    for (short v : values) {
      boxed.add((int) v);
    }
    return boxed;
  }

  private static int[] toIntArray(short[] values) {
    int[] ints = new int[values.length];
    for (int i = 0; i < values.length; i++) {
      ints[i] = values[i];
    }
    return ints;
  }

  private static NumberSubmitResponse toResponse(NumberPlay play) {
    return new NumberSubmitResponse(
        play.getId(),
        play.getResult(),
        play.getNumberPuzzle().getNumberSet().getTarget(),
        play.getRawDifferential(),
        play.getScore(),
        Boolean.TRUE.equals(play.getSolved()),
        play.getSolutionSignature());
  }
}
