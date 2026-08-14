package dev.lettersandnumbers.api.play;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * docs/06-SECURITY.md §5: {@code steps} max 5 elements — six tiles can never need more than five
 * combining operations. An empty list is a legal "produced nothing" submission (docs/00-OVERVIEW.md
 * §2.2: scores 10), not a validation error.
 */
public record NumberSubmitRequest(@Valid @Size(max = 5) List<StepRequest> steps) {}
