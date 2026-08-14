package dev.lettersandnumbers.core.letters;

import java.util.List;
import java.util.Map;

/**
 * Difficulty scoring, bucketed 1 (easiest) to 5 (hardest) — docs/02-CONTENT-GENERATION.md §2.4.
 * Explicitly "a hint, not gospel" until real play data arrives, so this fits a simple
 * three-component weighted z-score model over a batch of candidate sets and buckets into population
 * quintiles, rather than chasing an exact formula.
 *
 * <p>One deliberate deviation from §2.4's formula: it calls for {@code frequencyRank(the nine)},
 * but our vendored commonality list ({@code popular.txt}) is alphabetically ordered, not
 * frequency-ranked — there is no rank to compute from it. This uses {@code commonWordFraction}
 * instead (the share of the set's words that appear in the commonality list at all), which is the
 * closest honest signal the data actually supports and points the same direction: a set built from
 * more recognisable words scores easier.
 */
public final class LetterSetScorer {

  /** Per-set inputs the three weighted components are derived from. */
  public record RawStats(
      int sevenPlusWordCount, double commonWordFraction, double rarestLetterRarity) {}

  // Commonly cited average English letter frequencies (percent). Approximate by design — see
  // the class doc: this feeds a "hint," not a mechanically load-bearing computation.
  private static final Map<Character, Double> LETTER_FREQUENCY_PERCENT =
      Map.ofEntries(
          Map.entry('e', 12.7),
          Map.entry('t', 9.1),
          Map.entry('a', 8.2),
          Map.entry('o', 7.5),
          Map.entry('i', 7.0),
          Map.entry('n', 6.7),
          Map.entry('s', 6.3),
          Map.entry('h', 6.1),
          Map.entry('r', 6.0),
          Map.entry('d', 4.3),
          Map.entry('l', 4.0),
          Map.entry('c', 2.8),
          Map.entry('u', 2.8),
          Map.entry('m', 2.4),
          Map.entry('w', 2.4),
          Map.entry('f', 2.2),
          Map.entry('g', 2.0),
          Map.entry('y', 2.0),
          Map.entry('p', 1.9),
          Map.entry('b', 1.5),
          Map.entry('v', 1.0),
          Map.entry('k', 0.8),
          Map.entry('j', 0.15),
          Map.entry('x', 0.15),
          Map.entry('q', 0.10),
          Map.entry('z', 0.07));

  private final double meanSeven;
  private final double stdSeven;
  private final double meanCommon;
  private final double stdCommon;
  private final double meanRarity;
  private final double stdRarity;
  private final double[] rawQuintileUpperBounds; // length 4: boundaries between buckets 1..5

  public LetterSetScorer(List<RawStats> population) {
    if (population.isEmpty()) {
      throw new IllegalArgumentException("Cannot fit a scorer to an empty population");
    }

    double[] sevenComponent =
        population.stream().mapToDouble(LetterSetScorer::sevenComponent).toArray();
    double[] commonComponent =
        population.stream().mapToDouble(LetterSetScorer::commonComponent).toArray();
    double[] rarityComponent =
        population.stream().mapToDouble(RawStats::rarestLetterRarity).toArray();

    this.meanSeven = mean(sevenComponent);
    this.stdSeven = stddev(sevenComponent, meanSeven);
    this.meanCommon = mean(commonComponent);
    this.stdCommon = stddev(commonComponent, meanCommon);
    this.meanRarity = mean(rarityComponent);
    this.stdRarity = stddev(rarityComponent, meanRarity);

    double[] rawScores = population.stream().mapToDouble(this::rawScore).sorted().toArray();
    this.rawQuintileUpperBounds = new double[4];
    for (int i = 0; i < 4; i++) {
      int index = (int) Math.ceil((i + 1) / 5.0 * rawScores.length) - 1;
      rawQuintileUpperBounds[i] = rawScores[Math.clamp(index, 0, rawScores.length - 1)];
    }
  }

  /** 1 (easiest) .. 5 (hardest). */
  public int score(RawStats stats) {
    double raw = rawScore(stats);
    for (int bucket = 0; bucket < rawQuintileUpperBounds.length; bucket++) {
      if (raw <= rawQuintileUpperBounds[bucket]) {
        return bucket + 1;
      }
    }
    return 5;
  }

  /** Higher = rarer. The rarest letter in {@code signature} drives the set's third component. */
  public static double rarestLetterRarity(String signature) {
    double maxRarity = 0;
    for (char c : signature.toCharArray()) {
      double frequency = LETTER_FREQUENCY_PERCENT.getOrDefault(c, 0.05);
      maxRarity = Math.max(maxRarity, 1.0 / frequency);
    }
    return maxRarity;
  }

  private double rawScore(RawStats stats) {
    return 0.5 * z(sevenComponent(stats), meanSeven, stdSeven)
        + 0.3 * z(commonComponent(stats), meanCommon, stdCommon)
        + 0.2 * z(stats.rarestLetterRarity(), meanRarity, stdRarity);
  }

  private static double sevenComponent(RawStats stats) {
    return -Math.log(stats.sevenPlusWordCount() + 1);
  }

  private static double commonComponent(RawStats stats) {
    return -stats.commonWordFraction();
  }

  private static double z(double value, double mean, double std) {
    return std == 0 ? 0 : (value - mean) / std;
  }

  private static double mean(double[] values) {
    double sum = 0;
    for (double v : values) {
      sum += v;
    }
    return sum / values.length;
  }

  private static double stddev(double[] values, double mean) {
    double sumSq = 0;
    for (double v : values) {
      sumSq += (v - mean) * (v - mean);
    }
    return Math.sqrt(sumSq / values.length);
  }
}
