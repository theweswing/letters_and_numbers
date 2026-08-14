package dev.lettersandnumbers.api.puzzle;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Maps {@code letter_puzzle} — a {@link LetterSet} scheduled to a date, docs/01-ARCHITECTURE.md
 * §3.2. {@code displayLetters} is stored, not shuffled at request time, so every player sees an
 * identical board.
 */
@Entity
@Table(name = "letter_puzzle")
public class LetterPuzzle {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "puzzle_date", nullable = false, unique = true)
  private LocalDate puzzleDate;

  @Column(name = "puzzle_number", nullable = false, unique = true)
  private int puzzleNumber;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "letter_set_id", nullable = false)
  private LetterSet letterSet;

  // See LetterSet.signature: `char(9)` in the migration needs an explicit JdbcTypeCode, not
  // just columnDefinition, to pass Hibernate's schema validation.
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "display_letters", nullable = false, length = 9)
  private String displayLetters;

  protected LetterPuzzle() {}

  public Long getId() {
    return id;
  }

  public LocalDate getPuzzleDate() {
    return puzzleDate;
  }

  public int getPuzzleNumber() {
    return puzzleNumber;
  }

  public LetterSet getLetterSet() {
    return letterSet;
  }

  public String getDisplayLetters() {
    return displayLetters;
  }
}
