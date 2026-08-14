package dev.lettersandnumbers.api.player;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * Maps {@code player} — docs/01-ARCHITECTURE.md §3.3. Anonymous by default; an {@code account} may
 * be attached later (M5) without changing this row's identity.
 */
@Entity
@Table(name = "player")
public class Player {

  @Id @UuidGenerator private UUID id;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "last_seen_at", nullable = false)
  private Instant lastSeenAt;

  @Column(name = "display_name")
  private String displayName;

  @Column private String timezone;

  @Column(name = "merged_into")
  private UUID mergedInto;

  protected Player() {}

  public Player(Instant now) {
    this.createdAt = now;
    this.lastSeenAt = now;
  }

  public UUID getId() {
    return id;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getLastSeenAt() {
    return lastSeenAt;
  }

  public void touch(Instant now) {
    this.lastSeenAt = now;
  }

  public String getDisplayName() {
    return displayName;
  }

  public void setDisplayName(String displayName) {
    this.displayName = displayName;
  }

  public UUID getMergedInto() {
    return mergedInto;
  }

  public boolean isMerged() {
    return mergedInto != null;
  }
}
