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
 * Maps {@code number_puzzle} — a {@link NumberSet} scheduled to a date, docs/01-ARCHITECTURE.md
 * §3.2.
 */
@Entity
@Table(name = "number_puzzle")
public class NumberPuzzle {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "puzzle_date", nullable = false, unique = true)
  private LocalDate puzzleDate;

  @Column(name = "puzzle_number", nullable = false, unique = true)
  private int puzzleNumber;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "number_set_id", nullable = false)
  private NumberSet numberSet;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "display_tiles", nullable = false)
  private short[] displayTiles;

  protected NumberPuzzle() {}

  public Long getId() {
    return id;
  }

  public LocalDate getPuzzleDate() {
    return puzzleDate;
  }

  public int getPuzzleNumber() {
    return puzzleNumber;
  }

  public NumberSet getNumberSet() {
    return numberSet;
  }

  public short[] getDisplayTiles() {
    return displayTiles;
  }
}
