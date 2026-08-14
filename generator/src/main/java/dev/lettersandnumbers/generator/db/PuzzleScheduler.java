package dev.lettersandnumbers.generator.db;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Assigns unused {@code letter_set}/{@code number_set} rows to dates —
 * docs/02-CONTENT-GENERATION.md §4: idempotent, guarded by the {@code unique} constraints on {@code
 * puzzle_date} and {@code letter_set_id}/{@code number_set_id}. A date that already has a puzzle is
 * left alone, never reassigned.
 */
public final class PuzzleScheduler {

  private static final int MIN_READABLE_WORD_LENGTH = 6;
  private static final int MAX_SHUFFLE_ATTEMPTS = 50;

  private final Connection connection;

  public PuzzleScheduler(Connection connection) {
    this.connection = connection;
  }

  public record ScheduleResult(int assigned, int alreadyScheduled, int ranOutOfSets) {}

  public ScheduleResult scheduleLetters(LocalDate from, int days) throws SQLException {
    int assigned = 0;
    int alreadyScheduled = 0;
    int nextPuzzleNumber = nextPuzzleNumber("letter_puzzle");

    for (int i = 0; i < days; i++) {
      LocalDate date = from.plusDays(i);
      if (dateScheduled("letter_puzzle", date)) {
        alreadyScheduled++;
        continue;
      }
      Long setId = nextUnusedLetterSetId();
      if (setId == null) {
        return new ScheduleResult(assigned, alreadyScheduled, days - i - alreadyScheduled);
      }
      String signature = letterSetSignature(setId);
      List<String> longWords = letterSetWordsAtLeast(setId, MIN_READABLE_WORD_LENGTH);
      String displayLetters = shuffleAvoidingReadableWords(signature, longWords, nextPuzzleNumber);
      insertLetterPuzzle(date, nextPuzzleNumber, setId, displayLetters);
      nextPuzzleNumber++;
      assigned++;
    }
    return new ScheduleResult(assigned, alreadyScheduled, 0);
  }

  public ScheduleResult scheduleNumbers(LocalDate from, int days) throws SQLException {
    int assigned = 0;
    int alreadyScheduled = 0;
    int nextPuzzleNumber = nextPuzzleNumber("number_puzzle");

    for (int i = 0; i < days; i++) {
      LocalDate date = from.plusDays(i);
      if (dateScheduled("number_puzzle", date)) {
        alreadyScheduled++;
        continue;
      }
      Long setId = nextUnusedNumberSetId();
      if (setId == null) {
        return new ScheduleResult(assigned, alreadyScheduled, days - i - alreadyScheduled);
      }
      int[] tiles = numberSetTiles(setId);
      int[] displayTiles = shuffleTiles(tiles, nextPuzzleNumber);
      insertNumberPuzzle(date, nextPuzzleNumber, setId, displayTiles);
      nextPuzzleNumber++;
      assigned++;
    }
    return new ScheduleResult(assigned, alreadyScheduled, 0);
  }

  private int nextPuzzleNumber(String table) throws SQLException {
    try (var ps =
            connection.prepareStatement(
                "select coalesce(max(puzzle_number), 0) + 1 from " + table);
        ResultSet rs = ps.executeQuery()) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private boolean dateScheduled(String table, LocalDate date) throws SQLException {
    try (var ps =
        connection.prepareStatement("select 1 from " + table + " where puzzle_date = ?")) {
      ps.setObject(1, date, Types.DATE);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private Long nextUnusedLetterSetId() throws SQLException {
    String sql =
        "select id from letter_set where id not in (select letter_set_id from letter_puzzle)"
            + " order by id limit 1";
    try (var ps = connection.prepareStatement(sql);
        ResultSet rs = ps.executeQuery()) {
      return rs.next() ? rs.getLong(1) : null;
    }
  }

  private Long nextUnusedNumberSetId() throws SQLException {
    String sql =
        "select id from number_set where id not in (select number_set_id from number_puzzle)"
            + " order by id limit 1";
    try (var ps = connection.prepareStatement(sql);
        ResultSet rs = ps.executeQuery()) {
      return rs.next() ? rs.getLong(1) : null;
    }
  }

  private String letterSetSignature(long id) throws SQLException {
    try (var ps = connection.prepareStatement("select signature from letter_set where id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getString(1);
      }
    }
  }

  private List<String> letterSetWordsAtLeast(long id, int minLength) throws SQLException {
    List<String> words = new ArrayList<>();
    try (var ps =
        connection.prepareStatement(
            "select word from letter_set_word where letter_set_id = ? and length >= ?")) {
      ps.setLong(1, id);
      ps.setInt(2, minLength);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          words.add(rs.getString(1));
        }
      }
    }
    return words;
  }

  private int[] numberSetTiles(long id) throws SQLException {
    try (var ps = connection.prepareStatement("select tiles from number_set where id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        Object[] boxed = (Object[]) rs.getArray(1).getArray();
        int[] tiles = new int[boxed.length];
        for (int i = 0; i < tiles.length; i++) {
          tiles[i] = ((Number) boxed[i]).intValue();
        }
        return tiles;
      }
    }
  }

  private void insertLetterPuzzle(
      LocalDate date, int puzzleNumber, long letterSetId, String displayLetters)
      throws SQLException {
    String sql =
        "insert into letter_puzzle (puzzle_date, puzzle_number, letter_set_id, display_letters)"
            + " values (?, ?, ?, ?)";
    try (var ps = connection.prepareStatement(sql)) {
      ps.setObject(1, date, Types.DATE);
      ps.setInt(2, puzzleNumber);
      ps.setLong(3, letterSetId);
      ps.setString(4, displayLetters);
      ps.executeUpdate();
    }
  }

  private void insertNumberPuzzle(
      LocalDate date, int puzzleNumber, long numberSetId, int[] displayTiles) throws SQLException {
    String sql =
        "insert into number_puzzle (puzzle_date, puzzle_number, number_set_id, display_tiles)"
            + " values (?, ?, ?, ?)";
    try (var ps = connection.prepareStatement(sql)) {
      ps.setObject(1, date, Types.DATE);
      ps.setInt(2, puzzleNumber);
      ps.setLong(3, numberSetId);
      Integer[] boxed = new Integer[displayTiles.length];
      for (int i = 0; i < boxed.length; i++) {
        boxed[i] = displayTiles[i];
      }
      ps.setArray(4, connection.createArrayOf("smallint", boxed));
      ps.executeUpdate();
    }
  }

  /**
   * Seeded by puzzle number, so the shuffle is reproducible — docs §2.3. Rejects any shuffle that
   * leaves one of the set's own 6+ letter words sitting readable in sequence.
   */
  static String shuffleAvoidingReadableWords(String signature, List<String> longWords, long seed) {
    Random random = new Random(seed);
    char[] chars = signature.toCharArray();
    for (int attempt = 0; attempt < MAX_SHUFFLE_ATTEMPTS; attempt++) {
      fisherYatesShuffle(chars, random);
      String candidate = new String(chars);
      if (longWords.stream().noneMatch(candidate::contains)) {
        return candidate;
      }
    }
    return new String(chars); // exhausted attempts; extremely unlikely for a real 9-letter set
  }

  private static int[] shuffleTiles(int[] tiles, long seed) {
    Random random = new Random(seed);
    Integer[] boxed = new Integer[tiles.length];
    for (int i = 0; i < tiles.length; i++) {
      boxed[i] = tiles[i];
    }
    java.util.Collections.shuffle(java.util.Arrays.asList(boxed), random);
    int[] shuffled = new int[tiles.length];
    for (int i = 0; i < tiles.length; i++) {
      shuffled[i] = boxed[i];
    }
    return shuffled;
  }

  private static void fisherYatesShuffle(char[] chars, Random random) {
    for (int i = chars.length - 1; i > 0; i--) {
      int j = random.nextInt(i + 1);
      char tmp = chars[i];
      chars[i] = chars[j];
      chars[j] = tmp;
    }
  }
}
