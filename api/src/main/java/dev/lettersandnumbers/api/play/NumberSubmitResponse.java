package dev.lettersandnumbers.api.play;

public record NumberSubmitResponse(
    long playId,
    Integer result,
    int target,
    Integer rawDifferential,
    int score,
    boolean solved,
    String solutionSignature) {}
