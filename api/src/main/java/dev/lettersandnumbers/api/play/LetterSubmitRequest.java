package dev.lettersandnumbers.api.play;

import jakarta.validation.constraints.Pattern;

/**
 * docs/06-SECURITY.md §5: {@code word} bounded to {@code ^[A-Za-z]{0,9}$} — empty is a legal "no
 * answer" submission (docs/00-OVERVIEW.md §2.1: blank ⇒ score 0), not a validation error.
 */
public record LetterSubmitRequest(@Pattern(regexp = "^[A-Za-z]{0,9}$") String word) {}
