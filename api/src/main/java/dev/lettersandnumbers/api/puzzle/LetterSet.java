package dev.lettersandnumbers.api.puzzle;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Maps {@code letter_set} — docs/01-ARCHITECTURE.md §3.1. Write-once content generated offline
 * (M1); the api module only ever reads it.
 */
@Entity
@Table(name = "letter_set")
public class LetterSet {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // The migration declares this `char(9)`, not `varchar` — a plain @Column maps a String to
  // VARCHAR by default and fails Hibernate's schema *validation* (columnDefinition alone only
  // affects DDL generation, which we never use since ddl-auto is `validate`). JdbcTypeCode
  // pins the JDBC type Hibernate expects to match.
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(nullable = false, unique = true, length = 9)
  private String signature;

  @Column(name = "nine_word", nullable = false)
  private String nineWord;

  @Column(name = "word_count", nullable = false)
  private int wordCount;

  @Column(nullable = false)
  private short difficulty;

  @Column(name = "vowel_count", nullable = false)
  private short vowelCount;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected LetterSet() {}

  public Long getId() {
    return id;
  }

  public String getSignature() {
    return signature;
  }

  public String getNineWord() {
    return nineWord;
  }

  public int getWordCount() {
    return wordCount;
  }

  public short getDifficulty() {
    return difficulty;
  }

  public short getVowelCount() {
    return vowelCount;
  }
}
