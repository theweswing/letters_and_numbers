package dev.lettersandnumbers.api.play;

import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.puzzle.LetterPuzzle;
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

/**
 * Maps {@code letter_play} — one player's round of one letter puzzle, docs/01-ARCHITECTURE.md §3.4.
 * {@code unique (player_id, letter_puzzle_id)} at the database level is what makes a duplicate
 * submit a no-op rather than a second attempt — enforced by the schema, not application code
 * (CLAUDE.md non-negotiable #5).
 */
@Entity
@Table(name = "letter_play")
public class LetterPlay {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "player_id", nullable = false)
  private Player player;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "letter_puzzle_id", nullable = false)
  private LetterPuzzle letterPuzzle;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "deadline_at", nullable = false)
  private Instant deadlineAt;

  @Column(name = "submitted_at")
  private Instant submittedAt;

  @Column private String word;

  @Column private Short score;

  @Column private Boolean valid;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PlayMode mode;

  @Column(name = "counted_for_streak", nullable = false)
  private boolean countedForStreak;

  protected LetterPlay() {}

  public LetterPlay(
      Player player,
      LetterPuzzle letterPuzzle,
      Instant startedAt,
      Instant deadlineAt,
      PlayMode mode) {
    this.player = player;
    this.letterPuzzle = letterPuzzle;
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

  public LetterPuzzle getLetterPuzzle() {
    return letterPuzzle;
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

  public String getWord() {
    return word;
  }

  public Short getScore() {
    return score;
  }

  public Boolean getValid() {
    return valid;
  }

  public PlayMode getMode() {
    return mode;
  }

  /**
   * Records the one and only submission this play will ever have — callers must check {@link
   * #isSubmitted()} first; a second call would silently corrupt a scored play.
   */
  public void recordSubmission(Instant submittedAt, String word, short score, boolean valid) {
    this.submittedAt = submittedAt;
    this.word = word;
    this.score = score;
    this.valid = valid;
  }
}
