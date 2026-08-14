package dev.lettersandnumbers.api.play;

import java.time.Instant;

public record LetterStartResponse(
    String tiles, Instant startedAt, Instant deadlineAt, Instant serverNow) {}
