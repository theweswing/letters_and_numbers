package dev.lettersandnumbers.api.puzzle;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /puzzles/today} — docs/01-ARCHITECTURE.md §4.2. Metadata only; tiles arrive only from
 * {@code start}. Thin by design: parse, delegate to {@link TodayService}, return — no repository
 * access here (CLAUDE.md conventions).
 */
@RestController
public class TodayController {

  private final TodayService todayService;

  public TodayController(TodayService todayService) {
    this.todayService = todayService;
  }

  @GetMapping("/puzzles/today")
  public TodayResponse today(@AuthenticationPrincipal UUID playerId) {
    return todayService.today(playerId);
  }
}
