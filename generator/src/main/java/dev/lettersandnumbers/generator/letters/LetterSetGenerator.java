package dev.lettersandnumbers.generator.letters;

import dev.lettersandnumbers.core.letters.LetterSetScorer;
import dev.lettersandnumbers.core.letters.Signature;
import dev.lettersandnumbers.core.letters.SubMultisets;
import dev.lettersandnumbers.core.letters.WordList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Orchestrates the letter-set pipeline: enumerate 9-letter signatures, find each one's words by
 * sub-multiset lookup, then apply the four filters in order. docs/02-CONTENT-GENERATION.md
 * §2.2–2.4. The counts surviving each stage are the regression numbers in §6 — a materially
 * different count at any stage means this has a bug relative to the validated prototype.
 */
public final class LetterSetGenerator {

  private static final Set<Character> VOWELS = Set.of('a', 'e', 'i', 'o', 'u');
  private static final int MIN_VOWELS = 3;
  private static final int MAX_VOWELS = 5;
  private static final int MIN_SIX_LETTER_WORDS = 6;
  private static final int MIN_SEVEN_LETTER_WORDS = 3;
  private static final int MIN_EIGHT_LETTER_WORDS = 1;

  public record PipelineCounts(
      int allNineCharSignatures,
      int afterCoverage,
      int afterVowelBalance,
      int afterPlayability,
      int afterRecognisableNine) {}

  public record Result(PipelineCounts counts, List<LetterSetCandidate> sets) {}

  private final WordList wordList;
  private final Set<String> commonalityWords;

  public LetterSetGenerator(WordList wordList, Set<String> commonalityWords) {
    this.wordList = wordList;
    this.commonalityWords = commonalityWords;
  }

  public Result generate() {
    Set<String> nineCharSignatures = new TreeSet<>();
    for (String word : wordList.words()) {
      if (word.length() == 9) {
        nineCharSignatures.add(Signature.of(word));
      }
    }

    List<LetterSetCandidate> afterCoverage = new ArrayList<>();
    for (String signature : nineCharSignatures) {
      Map<Integer, List<String>> wordsByLength = wordsByLength(signature);
      if (hasFullCoverage(wordsByLength)) {
        afterCoverage.add(toCandidate(signature, wordsByLength));
      }
    }

    List<LetterSetCandidate> afterVowelBalance =
        afterCoverage.stream().filter(this::hasVowelBalance).toList();
    List<LetterSetCandidate> afterPlayability =
        afterVowelBalance.stream().filter(this::isPlayable).toList();
    List<LetterSetCandidate> afterRecognisableNine =
        afterPlayability.stream()
            .filter(this::hasRecognisableNine)
            .map(this::pickCanonicalNine)
            .toList();

    PipelineCounts counts =
        new PipelineCounts(
            nineCharSignatures.size(),
            afterCoverage.size(),
            afterVowelBalance.size(),
            afterPlayability.size(),
            afterRecognisableNine.size());

    List<LetterSetCandidate> scored = scoreDifficulty(afterRecognisableNine);
    return new Result(counts, scored);
  }

  private Map<Integer, List<String>> wordsByLength(String signature) {
    Map<Integer, List<String>> byLength = new HashMap<>();
    for (String subMultiset : SubMultisets.of(signature)) {
      if (subMultiset.length() < 2) {
        continue;
      }
      List<String> matches = wordList.wordsWithSignature(subMultiset);
      if (!matches.isEmpty()) {
        byLength.computeIfAbsent(subMultiset.length(), k -> new ArrayList<>()).addAll(matches);
      }
    }
    return byLength;
  }

  private static boolean hasFullCoverage(Map<Integer, List<String>> wordsByLength) {
    for (int length = 2; length <= 9; length++) {
      if (wordsByLength.getOrDefault(length, List.of()).isEmpty()) {
        return false;
      }
    }
    return true;
  }

  private boolean hasVowelBalance(LetterSetCandidate candidate) {
    return candidate.vowelCount() >= MIN_VOWELS && candidate.vowelCount() <= MAX_VOWELS;
  }

  private boolean isPlayable(LetterSetCandidate candidate) {
    Map<Integer, List<String>> byLength = candidate.wordsByLength();
    return byLength.getOrDefault(6, List.of()).size() >= MIN_SIX_LETTER_WORDS
        && byLength.getOrDefault(7, List.of()).size() >= MIN_SEVEN_LETTER_WORDS
        && byLength.getOrDefault(8, List.of()).size() >= MIN_EIGHT_LETTER_WORDS;
  }

  private boolean hasRecognisableNine(LetterSetCandidate candidate) {
    return candidate.allNineWords().stream().anyMatch(commonalityWords::contains);
  }

  /**
   * Reveal conservatively: prefer a nine the commonality list recognises, alphabetically first
   * among ties, for determinism given the same inputs.
   */
  private LetterSetCandidate pickCanonicalNine(LetterSetCandidate candidate) {
    String canonicalNine =
        candidate.allNineWords().stream()
            .filter(commonalityWords::contains)
            .sorted()
            .findFirst()
            .orElseThrow(); // hasRecognisableNine already guaranteed one exists
    return new LetterSetCandidate(
        candidate.signature(),
        canonicalNine,
        candidate.allNineWords(),
        candidate.wordsByLength(),
        candidate.wordCount(),
        candidate.vowelCount(),
        candidate.difficulty());
  }

  private LetterSetCandidate toCandidate(
      String signature, Map<Integer, List<String>> wordsByLength) {
    List<String> nineWords = List.copyOf(wordsByLength.getOrDefault(9, List.of()));
    int wordCount = wordsByLength.values().stream().mapToInt(List::size).sum();
    int vowelCount = (int) signature.chars().filter(c -> VOWELS.contains((char) c)).count();
    Map<Integer, List<String>> immutableByLength = new HashMap<>();
    wordsByLength.forEach((length, words) -> immutableByLength.put(length, List.copyOf(words)));
    // nineWord is filled in by pickCanonicalNine once filter 4 confirms one is recognisable;
    // any earlier-stage candidate that never reaches that filter never has it read.
    return new LetterSetCandidate(
        signature,
        nineWords.isEmpty() ? "" : nineWords.get(0),
        nineWords,
        Map.copyOf(immutableByLength),
        wordCount,
        vowelCount,
        0);
  }

  private List<LetterSetCandidate> scoreDifficulty(List<LetterSetCandidate> candidates) {
    if (candidates.isEmpty()) {
      return List.of();
    }
    List<LetterSetScorer.RawStats> population = candidates.stream().map(this::rawStatsOf).toList();
    var scorer = new LetterSetScorer(population);

    List<LetterSetCandidate> scored = new ArrayList<>(candidates.size());
    for (LetterSetCandidate candidate : candidates) {
      int difficulty = scorer.score(rawStatsOf(candidate));
      scored.add(candidate.withDifficulty(difficulty));
    }
    return Collections.unmodifiableList(scored);
  }

  private LetterSetScorer.RawStats rawStatsOf(LetterSetCandidate candidate) {
    int sevenPlusCount =
        candidate.wordsByLength().entrySet().stream()
            .filter(e -> e.getKey() >= 7)
            .mapToInt(e -> e.getValue().size())
            .sum();
    long commonWords =
        candidate.wordsByLength().values().stream()
            .flatMap(List::stream)
            .filter(commonalityWords::contains)
            .count();
    double commonFraction =
        candidate.wordCount() == 0 ? 0 : (double) commonWords / candidate.wordCount();
    double rarity = LetterSetScorer.rarestLetterRarity(candidate.signature());
    return new LetterSetScorer.RawStats(sevenPlusCount, commonFraction, rarity);
  }
}
