package dev.lettersandnumbers.api.player;

import java.util.UUID;

/**
 * docs/01-ARCHITECTURE.md §4.2: "Current player: id, displayName, hasAccount, streaks, counts."
 * Streaks and counts land with M5 (accounts/streaks/history) — {@code hasAccount} is hardcoded
 * {@code false} until M5 gives it something to check.
 */
public record PlayerSummary(UUID id, String displayName, boolean hasAccount) {

  static PlayerSummary of(Player player) {
    return new PlayerSummary(player.getId(), player.getDisplayName(), false);
  }
}
