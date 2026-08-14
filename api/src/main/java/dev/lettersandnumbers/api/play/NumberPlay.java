package dev.lettersandnumbers.api.play;

import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.puzzle.NumberPuzzle;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Maps {@code number_play} — docs/01-ARCHITECTURE.md §3.4. Same one-attempt-ever guarantee as
 * {@link LetterPlay}, enforced by {@code unique (player_id, number_puzzle_id)}.
 */
@Entity
@Table(name = "number_play")
public class NumberPlay {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "player_id", nullable = false)
  private Player player;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "number_puzzle_id", nullable = false)
  private NumberPuzzle numberPuzzle;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "deadline_at", nullable = false)
  private Instant deadlineAt;

  @Column(name = "submitted_at")
  private Instant submittedAt;

  // Raw JSON text of the validated step list, as replayed — see core.numbers.Step.
  @JdbcTypeCode(SqlTypes.JSON)
  @Column
  private String steps;

  @Column private Integer result;

  @Column(name = "raw_differential")
  private Integer rawDifferential;

  @Column private Short score;

  @Column private Boolean solved;

  @Column(name = "solution_signature")
  private String solutionSignature;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PlayMode mode;

  @Column(name = "counted_for_streak", nullable = false)
  private boolean countedForStreak;

  protected NumberPlay() {}

  public NumberPlay(
      Player player,
      NumberPuzzle numberPuzzle,
      Instant startedAt,
      Instant deadlineAt,
      PlayMode mode) {
    this.player = player;
    this.numberPuzzle = numberPuzzle;
    this.startedAt = startedAt;
    this.deadlineAt = deadlineAt;
    this.mode = mode;
    this.countedForStreak = false;
  }

  public Long getId() {
    return id;
  }

  public Player getPlayer() {
    return player;
  }

  public NumberPuzzle getNumberPuzzle() {
    return numberPuzzle;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getDeadlineAt() {
    return deadlineAt;
  }

  public Instant getSubmittedAt() {
    return submittedAt;
  }

  public boolean isSubmitted() {
    return submittedAt != null;
  }

  public String getSteps() {
    return steps;
  }

  public Integer getResult() {
    return result;
  }

  public Integer getRawDifferential() {
    return rawDifferential;
  }

  public Short getScore() {
    return score;
  }

  public Boolean getSolved() {
    return solved;
  }

  public String getSolutionSignature() {
    return solutionSignature;
  }

  public PlayMode getMode() {
    return mode;
  }

  /**
   * Records the one and only submission this play will ever have — callers must check {@link
   * #isSubmitted()} first. {@code result}/{@code rawDifferential} are {@code null} exactly when
   * nothing was submitted (docs/00-OVERVIEW.md §2.2: "Producing nothing ⇒ 10") — there's no result
   * to report, only the worst-case score.
   */
  public void recordSubmission(
      Instant submittedAt,
      String stepsJson,
      Integer result,
      Integer rawDifferential,
      short score,
      boolean solved,
      String solutionSignature) {
    this.submittedAt = submittedAt;
    this.steps = stepsJson;
    this.result = result;
    this.rawDifferential = rawDifferential;
    this.score = score;
    this.solved = solved;
    this.solutionSignature = solutionSignature;
  }
}
