package dev.lettersandnumbers.generator.db;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the JSONL files {@link dev.lettersandnumbers.generator.SeedWriter} produces. Skips the
 * leading {@code "metadata"} line; everything else is one record per line.
 */
public final class SeedReader {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private SeedReader() {}

  public record LetterSetRecord(
      String signature,
      String nineWord,
      int wordCount,
      int vowelCount,
      int difficulty,
      Map<Integer, List<String>> wordsByLength) {}

  public record StepRecord(int a, String op, int b) {}

  public record NumberSetRecord(
      int[] tiles,
      int target,
      int largeCount,
      int minSteps,
      int solutionCount,
      List<StepRecord> referenceSolution,
      int difficulty,
      int nearMissCount) {}

  public static List<LetterSetRecord> readLetterSets(Path path) throws IOException {
    List<LetterSetRecord> records = new ArrayList<>();
    for (String line : Files.readAllLines(path)) {
      JsonNode node = MAPPER.readTree(line);
      if (!"letterSet".equals(node.path("type").asText())) {
        continue;
      }
      Map<Integer, List<String>> wordsByLength = new HashMap<>();
      node.path("wordsByLength")
          .properties()
          .forEach(
              e -> {
                List<String> words = new ArrayList<>();
                e.getValue().forEach(w -> words.add(w.asText()));
                wordsByLength.put(Integer.parseInt(e.getKey()), words);
              });
      records.add(
          new LetterSetRecord(
              node.path("signature").asText(),
              node.path("nineWord").asText(),
              node.path("wordCount").asInt(),
              node.path("vowelCount").asInt(),
              node.path("difficulty").asInt(),
              wordsByLength));
    }
    return records;
  }

  public static List<NumberSetRecord> readNumberSets(Path path) throws IOException {
    List<NumberSetRecord> records = new ArrayList<>();
    for (String line : Files.readAllLines(path)) {
      JsonNode node = MAPPER.readTree(line);
      if (!"numberSet".equals(node.path("type").asText())) {
        continue;
      }
      int[] tiles = new int[node.path("tiles").size()];
      for (int i = 0; i < tiles.length; i++) {
        tiles[i] = node.path("tiles").get(i).asInt();
      }
      List<StepRecord> steps = new ArrayList<>();
      node.path("referenceSolution")
          .forEach(
              s ->
                  steps.add(
                      new StepRecord(
                          s.path("a").asInt(), s.path("op").asText(), s.path("b").asInt())));
      records.add(
          new NumberSetRecord(
              tiles,
              node.path("target").asInt(),
              node.path("largeCount").asInt(),
              node.path("minSteps").asInt(),
              node.path("solutionCount").asInt(),
              steps,
              node.path("difficulty").asInt(),
              node.path("nearMissCount").asInt()));
    }
    return records;
  }
}
