package dev.lettersandnumbers.generator.db;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lettersandnumbers.core.letters.SubMultisets;
import dev.lettersandnumbers.core.letters.WordList;
import dev.lettersandnumbers.core.numbers.IllegalStepException;
import dev.lettersandnumbers.core.numbers.NumbersSolver;
import dev.lettersandnumbers.core.numbers.Op;
import dev.lettersandnumbers.core.numbers.Step;
import dev.lettersandnumbers.core.numbers.StepReplayer;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The {@code verify} subcommand — docs/02-CONTENT-GENERATION.md §4: "re-solves every scheduled
 * number set and re-validates every letter set against the current word list." Cheap, and it
 * catches exactly the failure mode that would be most embarrassing in production: an unsolvable
 * puzzle of the day.
 */
public final class Verifier {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  public record Issue(String kind, long id, String detail) {}

  public List<Issue> verifyScheduledNumberSets(Connection connection) throws SQLException {
    List<Issue> issues = new ArrayList<>();
    String sql =
        "select distinct ns.id, ns.tiles, ns.target, ns.min_steps, ns.reference_solution "
            + "from number_set ns join number_puzzle np on np.number_set_id = ns.id "
            + "order by ns.id";
    try (PreparedStatement ps = connection.prepareStatement(sql);
        ResultSet rs = ps.executeQuery()) {
      while (rs.next()) {
        verifyOneNumberSet(rs, issues);
      }
    }
    return issues;
  }

  private void verifyOneNumberSet(ResultSet rs, List<Issue> issues) throws SQLException {
    long id = rs.getLong("id");
    int[] tiles = toIntArray(rs.getArray("tiles"));
    int target = rs.getInt("target");
    int storedMinSteps = rs.getInt("min_steps");
    List<Step> storedSolution = parseSteps(rs.getString("reference_solution"));

    var solver = new NumbersSolver(tiles);
    OptionalInt minSteps = solver.minSteps(target);
    if (minSteps.isEmpty()) {
      issues.add(
          new Issue(
              "number_set",
              id,
              "target "
                  + target
                  + " is no longer reachable from "
                  + java.util.Arrays.toString(tiles)));
      return;
    }
    if (minSteps.getAsInt() != storedMinSteps) {
      issues.add(
          new Issue(
              "number_set",
              id,
              "stored minSteps="
                  + storedMinSteps
                  + " but the solver now says "
                  + minSteps.getAsInt()));
    }
    try {
      int replayed = StepReplayer.replay(tiles, storedSolution);
      if (replayed != target) {
        issues.add(
            new Issue(
                "number_set", id, "referenceSolution replays to " + replayed + ", not " + target));
      }
    } catch (IllegalStepException e) {
      issues.add(
          new Issue(
              "number_set",
              id,
              "referenceSolution is no longer a legal step list: " + e.getMessage()));
    }
  }

  public List<Issue> verifyLetterSets(Connection connection, WordList currentWordList)
      throws SQLException {
    List<Issue> issues = new ArrayList<>();
    try (PreparedStatement sets =
            connection.prepareStatement("select id, signature from letter_set order by id");
        ResultSet setRows = sets.executeQuery()) {
      while (setRows.next()) {
        long id = setRows.getLong("id");
        String signature = setRows.getString("signature");
        verifyOneLetterSet(connection, id, signature, currentWordList, issues);
      }
    }
    return issues;
  }

  private void verifyOneLetterSet(
      Connection connection,
      long id,
      String signature,
      WordList currentWordList,
      List<Issue> issues)
      throws SQLException {
    List<String> storedWords = new ArrayList<>();
    try (PreparedStatement words =
        connection.prepareStatement("select word from letter_set_word where letter_set_id = ?")) {
      words.setLong(1, id);
      try (ResultSet wordRows = words.executeQuery()) {
        while (wordRows.next()) {
          storedWords.add(wordRows.getString(1));
        }
      }
    }

    for (String word : storedWords) {
      if (!currentWordList.contains(word)) {
        issues.add(
            new Issue(
                "letter_set", id, "stored word '" + word + "' is no longer in the word list"));
      }
    }

    Map<Integer, List<String>> currentByLength = new HashMap<>();
    for (String subMultiset : SubMultisets.of(signature)) {
      if (subMultiset.length() < 2) {
        continue;
      }
      List<String> matches = currentWordList.wordsWithSignature(subMultiset);
      if (!matches.isEmpty()) {
        currentByLength
            .computeIfAbsent(subMultiset.length(), k -> new ArrayList<>())
            .addAll(matches);
      }
    }
    for (int length = 2; length <= 9; length++) {
      if (currentByLength.getOrDefault(length, List.of()).isEmpty()) {
        issues.add(
            new Issue(
                "letter_set",
                id,
                "no longer has any word of length " + length + " in the current word list"));
      }
    }
  }

  private static int[] toIntArray(Array array) throws SQLException {
    Object[] boxed = (Object[]) array.getArray();
    int[] values = new int[boxed.length];
    for (int i = 0; i < values.length; i++) {
      values[i] = ((Number) boxed[i]).intValue();
    }
    return values;
  }

  private static List<Step> parseSteps(String referenceSolutionJson) {
    try {
      List<Step> steps = new ArrayList<>();
      JsonNode array = MAPPER.readTree(referenceSolutionJson);
      for (JsonNode node : array) {
        steps.add(
            new Step(
                node.path("a").asInt(),
                Op.valueOf(node.path("op").asText()),
                node.path("b").asInt()));
      }
      return steps;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(
          "Malformed reference_solution JSON: " + referenceSolutionJson, e);
    }
  }
}
