package dev.lettersandnumbers.api.player;

import dev.lettersandnumbers.api.web.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Defensive only — {@link PlayerCookieAuthFilter} never hands a controller a playerId it hasn't
 * just confirmed exists (or just minted), so this should be unreachable in practice. Not one of the
 * documented stable error codes (docs/01-ARCHITECTURE.md §4.4); this is an invariant violation, not
 * a normal client-facing flow.
 */
public class PlayerNotFoundException extends ApiException {

  public PlayerNotFoundException(UUID playerId) {
    super(HttpStatus.NOT_FOUND, "PLAYER_NOT_FOUND", "No such player: " + playerId);
  }
}
