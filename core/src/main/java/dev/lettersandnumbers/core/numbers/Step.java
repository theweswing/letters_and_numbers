package dev.lettersandnumbers.core.numbers;

/** One operation in a Numbers solution: {@code a op b}. docs/02-CONTENT-GENERATION.md §3.4. */
public record Step(int a, Op op, int b) {}
