package dev.lettersandnumbers.generator.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.postgresql.util.PGobject;

/**
 * Loads generated content into {@code letter_set}/{@code letter_set_word} and {@code number_set} —
 * the "seed loader" from docs/03-ROADMAP.md's M1 bullet list. Idempotent: a set already present (by
 * signature, or by the {@code (tiles, target)} unique constraint) is left alone rather than
 * inserted again.
 */
public final class SeedLoader {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final Connection connection;

  public SeedLoader(Connection connection) {
    this.connection = connection;
  }

  /**
   * @return how many letter sets were newly inserted (already-present ones are skipped).
   */
  public int loadLetterSets(List<SeedReader.LetterSetRecord> records) throws SQLException {
    int inserted = 0;
    for (SeedReader.LetterSetRecord record : records) {
      if (letterSetExists(record.signature())) {
        continue;
      }
      long id = insertLetterSet(record);
      insertLetterSetWords(id, record.wordsByLength());
      inserted++;
    }
    return inserted;
  }

  /**
   * @return how many number sets were newly inserted.
   */
  public int loadNumberSets(List<SeedReader.NumberSetRecord> records) throws SQLException {
    int inserted = 0;
    for (SeedReader.NumberSetRecord record : records) {
      if (numberSetExists(record.tiles(), record.target())) {
        continue;
      }
      insertNumberSet(record);
      inserted++;
    }
    return inserted;
  }

  private boolean letterSetExists(String signature) throws SQLException {
    try (PreparedStatement ps =
        connection.prepareStatement("select 1 from letter_set where signature = ?")) {
      ps.setString(1, signature);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private long insertLetterSet(SeedReader.LetterSetRecord record) throws SQLException {
    String sql =
        "insert into letter_set (signature, nine_word, word_count, difficulty, vowel_count) values (?, ?, ?, ?, ?)";
    try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      ps.setString(1, record.signature());
      ps.setString(2, record.nineWord());
      ps.setInt(3, record.wordCount());
      ps.setInt(4, record.difficulty());
      ps.setInt(5, record.vowelCount());
      ps.executeUpdate();
      try (ResultSet keys = ps.getGeneratedKeys()) {
        keys.next();
        return keys.getLong(1);
      }
    }
  }

  private void insertLetterSetWords(
      long letterSetId, java.util.Map<Integer, List<String>> wordsByLength) throws SQLException {
    String sql = "insert into letter_set_word (letter_set_id, word, length) values (?, ?, ?)";
    try (PreparedStatement ps = connection.prepareStatement(sql)) {
      for (var entry : wordsByLength.entrySet()) {
        for (String word : entry.getValue()) {
          ps.setLong(1, letterSetId);
          ps.setString(2, word);
          ps.setInt(3, entry.getKey());
          ps.addBatch();
        }
      }
      ps.executeBatch();
    }
  }

  private boolean numberSetExists(int[] tiles, int target) throws SQLException {
    String sql = "select 1 from number_set where tiles = ? and target = ?";
    try (PreparedStatement ps = connection.prepareStatement(sql)) {
      ps.setArray(1, toSmallintArray(tiles));
      ps.setInt(2, target);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private void insertNumberSet(SeedReader.NumberSetRecord record) throws SQLException {
    String sql =
        "insert into number_set (tiles, target, large_count, min_steps, solution_count,"
            + " reference_solution, difficulty) values (?, ?, ?, ?, ?, ?::jsonb, ?)";
    try (PreparedStatement ps = connection.prepareStatement(sql)) {
      ps.setArray(1, toSmallintArray(record.tiles()));
      ps.setInt(2, record.target());
      ps.setInt(3, record.largeCount());
      ps.setInt(4, record.minSteps());
      ps.setInt(5, record.solutionCount());
      ps.setObject(6, jsonb(referenceSolutionJson(record.referenceSolution())));
      ps.setInt(7, record.difficulty());
      ps.executeUpdate();
    }
  }

  private Array toSmallintArray(int[] values) throws SQLException {
    Integer[] boxed = new Integer[values.length];
    for (int i = 0; i < values.length; i++) {
      boxed[i] = values[i];
    }
    return connection.createArrayOf("smallint", boxed);
  }

  private static PGobject jsonb(String json) throws SQLException {
    PGobject object = new PGobject();
    object.setType("jsonb");
    object.setValue(json);
    return object;
  }

  private static String referenceSolutionJson(List<SeedReader.StepRecord> steps) {
    try {
      List<java.util.Map<String, Object>> nodes =
          steps.stream()
              .map(s -> java.util.Map.<String, Object>of("a", s.a(), "op", s.op(), "b", s.b()))
              .toList();
      return MAPPER.writeValueAsString(nodes);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
