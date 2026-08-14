package dev.lettersandnumbers.generator.numbers;

import dev.lettersandnumbers.core.numbers.Step;
import java.util.List;

/**
 * A drawn tile set with its selected target and everything computed about it —
 * docs/02-CONTENT-GENERATION.md §3.3 step 4.
 */
public record NumberSetCandidate(
    int[] tiles,
    int target,
    int largeCount,
    int minSteps,
    int solutionCount,
    List<Step> referenceSolution,
    int difficulty,
    int nearMissCount) {}
