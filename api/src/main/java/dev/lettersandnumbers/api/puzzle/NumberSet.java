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
 * Maps {@code number_set} — docs/01-ARCHITECTURE.md §3.1. Write-once content generated offline
 * (M1); the api module only ever reads it.
 */
@Entity
@Table(name = "number_set")
public class NumberSet {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(nullable = false)
  private short[] tiles;

  @Column(nullable = false)
  private short target;

  @Column(name = "large_count", nullable = false)
  private short largeCount;

  @Column(name = "min_steps", nullable = false)
  private short minSteps;

  @Column(name = "solution_count", nullable = false)
  private int solutionCount;

  // Raw JSON text — the api module only ever needs to hand this straight to a client or
  // parse it with core's own Step model; no need for Hibernate to model its shape.
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "reference_solution", nullable = false)
  private String referenceSolution;

  @Column(nullable = false)
  private short difficulty;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected NumberSet() {}

  public Long getId() {
    return id;
  }

  public short[] getTiles() {
    return tiles;
  }

  public short getTarget() {
    return target;
  }

  public short getLargeCount() {
    return largeCount;
  }

  public short getMinSteps() {
    return minSteps;
  }

  public int getSolutionCount() {
    return solutionCount;
  }

  public String getReferenceSolution() {
    return referenceSolution;
  }

  public short getDifficulty() {
    return difficulty;
  }
}
