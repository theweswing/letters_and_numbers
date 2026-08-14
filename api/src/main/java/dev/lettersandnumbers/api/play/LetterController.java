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
@RequestMapping("/letters/{puzzleId}")
public class LetterController {

  private final LetterPlayService service;

  public LetterController(LetterPlayService service) {
    this.service = service;
  }

  @PostMapping("/start")
  public LetterStartResponse start(
      @AuthenticationPrincipal UUID playerId, @PathVariable long puzzleId) {
    return service.start(playerId, puzzleId);
  }

  @PostMapping("/submit")
  public LetterSubmitResponse submit(
      @AuthenticationPrincipal UUID playerId,
      @PathVariable long puzzleId,
      @Valid @RequestBody LetterSubmitRequest request) {
    return service.submit(playerId, puzzleId, request.word());
  }
}
