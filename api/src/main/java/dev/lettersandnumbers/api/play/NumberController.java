package dev.lettersandnumbers.api.play;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/01-ARCHITECTURE.md §4.2. */
@RestController
@RequestMapping("/numbers/{puzzleId}")
public class NumberController {

  private final NumberPlayService service;

  public NumberController(NumberPlayService service) {
    this.service = service;
  }

  @PostMapping("/start")
  public NumberStartResponse start(
      @AuthenticationPrincipal UUID playerId, @PathVariable long puzzleId) {
    return service.start(playerId, puzzleId);
  }

  @PostMapping("/submit")
  public NumberSubmitResponse submit(
      @AuthenticationPrincipal UUID playerId,
      @PathVariable long puzzleId,
      @Valid @RequestBody NumberSubmitRequest request) {
    return service.submit(playerId, puzzleId, request.steps());
  }
}
