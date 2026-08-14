package dev.lettersandnumbers.api.player;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * docs/01-ARCHITECTURE.md §4.2. Both endpoints return the same {@link PlayerSummary} for whichever
 * player {@link PlayerCookieAuthFilter} already resolved (or minted) before this controller runs —
 * {@code POST /session}'s "mint or refresh" behaviour is the filter's job, not this class's; the
 * handler here only ever reads back what already happened.
 */
@RestController
public class PlayerController {

  private final PlayerService playerService;

  public PlayerController(PlayerService playerService) {
    this.playerService = playerService;
  }

  @PostMapping("/session")
  public PlayerSummary session(@AuthenticationPrincipal UUID playerId) {
    return summaryOf(playerId);
  }

  @GetMapping("/me")
  public PlayerSummary me(@AuthenticationPrincipal UUID playerId) {
    return summaryOf(playerId);
  }

  private PlayerSummary summaryOf(UUID playerId) {
    // The auth filter only ever hands a controller a playerId it just confirmed exists (or
    // just minted in the same request), so this should never actually be empty in practice —
    // but "should never" is exactly when a defensive 404 beats a raw NPE further down.
    Player player =
        playerService.find(playerId).orElseThrow(() -> new PlayerNotFoundException(playerId));
    return PlayerSummary.of(player);
  }
}
