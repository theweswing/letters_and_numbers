package dev.lettersandnumbers.generator;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lettersandnumbers.core.numbers.Step;
import dev.lettersandnumbers.generator.letters.LetterSetCandidate;
import dev.lettersandnumbers.generator.numbers.NumberSetCandidate;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes generated content as JSONL — one JSON object per line, diffable and streamable
 * (docs/02-CONTENT-GENERATION.md §4). The first line of every file is a {@code "metadata"} record
 * carrying the seed and source checksums; everything after it is one candidate per line. No
 * wall-clock timestamps anywhere in the output — the seed determinism requirement ("rerunning with
 * the same seed must byte-for-byte reproduce the output") doesn't allow one.
 *
 * <p>Collections are sorted before serialisation even where the upstream type doesn't guarantee an
 * iteration order (a plain {@code HashMap}, for instance) — reproducibility has to survive a
 * HashMap implementation detail changing under us, not just happen to hold today.
 */
public final class SeedWriter {

  private final ObjectMapper mapper = new ObjectMapper();

  public record LetterSetsMetadata(
      long seed, String wordlistSha256, String commonalitySha256, int count) {}

  public record NumberSetsMetadata(long seed, int count) {}

  public void writeLetterSets(
      Writer out, LetterSetsMetadata metadata, List<LetterSetCandidate> candidates)
      throws IOException {
    writeLine(
        out,
        Map.of(
            "type",
            "metadata",
            "seed",
            metadata.seed(),
            "wordlistSha256",
            metadata.wordlistSha256(),
            "commonalitySha256",
            metadata.commonalitySha256(),
            "count",
            metadata.count()));

    for (LetterSetCandidate c :
        candidates.stream()
            .sorted(java.util.Comparator.comparing(LetterSetCandidate::signature))
            .toList()) {
      Map<String, Object> line = new java.util.LinkedHashMap<>();
      line.put("type", "letterSet");
      line.put("signature", c.signature());
      line.put("nineWord", c.nineWord());
      line.put("allNineWords", sorted(c.allNineWords()));
      line.put("wordCount", c.wordCount());
      line.put("vowelCount", c.vowelCount());
      line.put("difficulty", c.difficulty());
      line.put("wordsByLength", sortedWordsByLength(c.wordsByLength()));
      writeLine(out, line);
    }
  }

  public void writeNumberSets(
      Writer out, NumberSetsMetadata metadata, List<NumberSetCandidate> candidates)
      throws IOException {
    writeLine(out, Map.of("type", "metadata", "seed", metadata.seed(), "count", metadata.count()));

    for (NumberSetCandidate c : candidates) {
      Map<String, Object> line = new java.util.LinkedHashMap<>();
      line.put("type", "numberSet");
      line.put("tiles", toBoxedList(c.tiles()));
      line.put("target", c.target());
      line.put("largeCount", c.largeCount());
      line.put("minSteps", c.minSteps());
      line.put("solutionCount", c.solutionCount());
      line.put("referenceSolution", toStepDtos(c.referenceSolution()));
      line.put("difficulty", c.difficulty());
      line.put("nearMissCount", c.nearMissCount());
      writeLine(out, line);
    }
  }

  private void writeLine(Writer out, Object value) throws IOException {
    out.write(mapper.writeValueAsString(value));
    out.write('\n');
  }

  private static List<String> sorted(List<String> words) {
    return words.stream().sorted().toList();
  }

  private static Map<Integer, List<String>> sortedWordsByLength(
      Map<Integer, List<String>> byLength) {
    Map<Integer, List<String>> sorted = new TreeMap<>();
    byLength.forEach((length, words) -> sorted.put(length, sorted(words)));
    return sorted;
  }

  private static List<Integer> toBoxedList(int[] values) {
    List<Integer> boxed = new ArrayList<>(values.length);
    for (int v : values) {
      boxed.add(v);
    }
    return boxed;
  }

  private static List<Map<String, Object>> toStepDtos(List<Step> steps) {
    // Recovers each step's result so the seed file records exactly what the API response
    // shape (docs/01-ARCHITECTURE.md §4.3) will show — {a, op, b, result}. `tiles` isn't
    // needed for this — every step already carries its own operands — but StepReplayer
    // validity (no reused tiles, exact division, positive subtraction) is asserted
    // elsewhere (docs §3.4's own tests); this method only computes, it doesn't validate.
    List<Map<String, Object>> dtos = new ArrayList<>(steps.size());
    for (Step step : steps) {
      int result =
          switch (step.op()) {
            case ADD -> step.a() + step.b();
            case SUB -> step.a() - step.b();
            case MUL -> step.a() * step.b();
            case DIV -> step.a() / step.b();
          };
      Map<String, Object> dto = new java.util.LinkedHashMap<>();
      dto.put("a", step.a());
      dto.put("op", step.op().name());
      dto.put("b", step.b());
      dto.put("result", result);
      dtos.add(dto);
    }
    return dtos;
  }
}
