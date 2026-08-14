package dev.lettersandnumbers.api.play;

import java.time.Instant;
import java.util.List;

public record NumberStartResponse(
    List<Integer> tiles, int target, Instant startedAt, Instant deadlineAt, Instant serverNow) {}
