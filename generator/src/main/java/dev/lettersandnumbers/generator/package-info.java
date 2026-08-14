/**
 * Offline CLI that produces seed puzzle content: {@code letters}, {@code numbers}, {@code
 * schedule}, {@code verify} subcommands, deterministic given {@code --seed}. See {@code
 * docs/02-CONTENT-GENERATION.md} §4.
 *
 * <p>As of M0 this module only wires the command dispatch — {@code LetterSetGenerator}, {@code
 * NumberSetGenerator}, and {@code SeedWriter} are built in M1 against the algorithms in {@code
 * core}.
 */
package dev.lettersandnumbers.generator;
