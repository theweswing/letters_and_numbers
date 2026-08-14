package dev.lettersandnumbers.api.play;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Wire shape per docs/01-ARCHITECTURE.md §4.3: {@code {"a":100,"op":"*","b":4,"result":400}}.
 * {@code result} is accepted for wire compatibility with that exact example and never trusted —
 * {@link dev.lettersandnumbers.core.numbers.StepReplayer} recomputes every result from {@code
 * a}/{@code op}/{@code b} independently; a client's claimed value is never used for anything,
 * including as a shortcut.
 */
public record StepRequest(
    @Min(1) @Max(1_000_000) int a,
    @NotBlank @Pattern(regexp = "^[+\\-*/]$") String op,
    @Min(1) @Max(1_000_000) int b,
    Integer result) {}
