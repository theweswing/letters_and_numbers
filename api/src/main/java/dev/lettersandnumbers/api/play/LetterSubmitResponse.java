package dev.lettersandnumbers.api.play;

import java.time.Instant;

public record LetterSubmitResponse(
    long playId, String word, boolean valid, int score, Instant submittedAt) {}
