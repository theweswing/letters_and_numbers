package dev.lettersandnumbers.api.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Inserts puzzle content directly via JDBC, bypassing the {@code generator} module entirely — M2's
 * integration tests need one known, deterministic puzzle to play against, not a realistic seed run
 * (that's M1's job, already covered there). Plain JDBC rather than the JPA entities: this keeps the
 * fixture independent of the {@code api} module's own persistence layer, so a bug in the entities
 * can't mask a bug in the fixture.
 *
 * <p>{@code signature}/{@code display_letters} only need to be syntactically valid 9-character
 * strings here — {@link dev.lettersandnumbers.core.letters.WordValidator} checks submitted words
 * against the precomputed {@code letter_set_word} list by plain set membership, never by
 * cross-checking the signature's letters at request time (that guarantee is the generator's job, at
 * content-creation time, covered by M1's tests).
 */
public final class PuzzleFixtures {

  public static final String LETTERS_SIGNATURE = "CRANESTOP";
  public static final String LETTERS_NINE_WORD = "COPARENTS";
  public static final String LETTERS_WORD_TO_PLAY = "CRATES"; // 6 letters
  public static final String LETTERS_LONGER_WORD = "CARTONS"; // 7 letters
  public static final String LETTERS_SHORT_WORD = "TAPS"; // 4 letters

  /** One exact one-step solution: {@code 100 + 3 = 103}. */
  public static final short[] NUMBERS_TILES = {100, 3, 7, 9, 2, 5};

  public static final int NUMBERS_TARGET = 103;
  public static final String NUMBERS_REFERENCE_SOLUTION =
      "[{\"a\":100,\"op\":\"+\",\"b\":3,\"result\":103}]";

  private static final ZoneId PUZZLE_ZONE = ZoneId.of("America/New_York");

  // Every test method in a class that calls the no-signature/no-tiles overloads gets its own
  // letter_set/number_set — these back that without every call site having to invent a unique
  // value itself. Counters, not random, so a failure is reproducible.
  private static final AtomicInteger SIGNATURE_COUNTER = new AtomicInteger();
  private static final AtomicInteger TILE_COUNTER = new AtomicInteger();

  private PuzzleFixtures() {}

  /** "Today" the same way {@link dev.lettersandnumbers.api.puzzle.PuzzleClock} resolves it. */
  public static LocalDate todayEastern() {
    return LocalDate.now(PUZZLE_ZONE);
  }

  public static long insertLetterPuzzle(Connection connection, LocalDate date, int puzzleNumber)
      throws SQLException {
    // "TEST" + a zero-padded counter is always exactly 9 characters and always fresh — see
    // letter_set.signature's unique constraint.
    String signature = "TEST" + String.format("%05d", SIGNATURE_COUNTER.getAndIncrement());
    return insertLetterPuzzle(connection, date, puzzleNumber, signature);
  }

  /**
   * {@code signature} lets a single test class schedule more than one letter puzzle (e.g. "today"
   * plus a future-dated one) without colliding on {@code letter_set.signature}'s unique constraint.
   * The three known words above are always registered against whichever signature is given, so
   * {@link #LETTERS_WORD_TO_PLAY} is always submittable regardless of which puzzle a test inserted.
   */
  public static long insertLetterPuzzle(
      Connection connection, LocalDate date, int puzzleNumber, String signature)
      throws SQLException {
    long letterSetId = insertLetterSet(connection, signature);
    insertLetterSetWord(connection, letterSetId, LETTERS_WORD_TO_PLAY);
    insertLetterSetWord(connection, letterSetId, LETTERS_LONGER_WORD);
    insertLetterSetWord(connection, letterSetId, LETTERS_SHORT_WORD);

    String sql =
        """
        insert into letter_puzzle (puzzle_date, puzzle_number, letter_set_id, display_letters)
        values (?, ?, ?, ?)
        """;
    try (PreparedStatement statement =
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      statement.setObject(1, date);
      statement.setInt(2, puzzleNumber);
      statement.setLong(3, letterSetId);
      statement.setString(4, signature);
      statement.executeUpdate();
      return generatedId(statement);
    }
  }

  public static long insertNumberPuzzle(Connection connection, LocalDate date, int puzzleNumber)
      throws SQLException {
    // Vary only the last tile so `100 + 3 = 103` (NUMBERS_TARGET, using the first two tiles)
    // keeps working as the known winning step in every test that doesn't care about the exact
    // tile set, while still giving each call a fresh (tiles, target) pair — see number_set's
    // unique constraint.
    short[] tiles = NUMBERS_TILES.clone();
    tiles[tiles.length - 1] = (short) (500 + TILE_COUNTER.getAndIncrement());
    return insertNumberPuzzle(
        connection, date, puzzleNumber, tiles, NUMBERS_TARGET, NUMBERS_REFERENCE_SOLUTION);
  }

  /**
   * {@code tiles}/{@code target} let a single test class schedule more than one number puzzle
   * without colliding on {@code number_set}'s {@code unique (tiles, target)} constraint.
   */
  public static long insertNumberPuzzle(
      Connection connection,
      LocalDate date,
      int puzzleNumber,
      short[] tiles,
      int target,
      String referenceSolution)
      throws SQLException {
    long numberSetId = insertNumberSet(connection, tiles, target, referenceSolution);

    String sql =
        """
        insert into number_puzzle (puzzle_date, puzzle_number, number_set_id, display_tiles)
        values (?, ?, ?, ?)
        """;
    try (PreparedStatement statement =
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      statement.setObject(1, date);
      statement.setInt(2, puzzleNumber);
      statement.setLong(3, numberSetId);
      statement.setArray(4, connection.createArrayOf("smallint", box(tiles)));
      statement.executeUpdate();
      return generatedId(statement);
    }
  }

  private static long insertLetterSet(Connection connection, String signature) throws SQLException {
    String sql =
        """
        insert into letter_set (signature, nine_word, word_count, difficulty, vowel_count)
        values (?, ?, ?, ?, ?)
        """;
    try (PreparedStatement statement =
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      statement.setString(1, signature);
      statement.setString(2, LETTERS_NINE_WORD);
      statement.setInt(3, 3);
      statement.setShort(4, (short) 3);
      statement.setShort(5, (short) 3);
      statement.executeUpdate();
      return generatedId(statement);
    }
  }

  private static void insertLetterSetWord(Connection connection, long letterSetId, String word)
      throws SQLException {
    String sql = "insert into letter_set_word (letter_set_id, word, length) values (?, ?, ?)";
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, letterSetId);
      statement.setString(2, word.toLowerCase(Locale.ROOT));
      statement.setShort(3, (short) word.length());
      statement.executeUpdate();
    }
  }

  private static long insertNumberSet(
      Connection connection, short[] tiles, int target, String referenceSolution)
      throws SQLException {
    String sql =
        """
        insert into number_set
          (tiles, target, large_count, min_steps, solution_count, reference_solution, difficulty)
        values (?, ?, ?, ?, ?, ?::jsonb, ?)
        """;
    int largeCount = 0;
    for (short tile : tiles) {
      if (tile >= 10) {
        largeCount++;
      }
    }
    try (PreparedStatement statement =
        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      statement.setArray(1, connection.createArrayOf("smallint", box(tiles)));
      statement.setShort(2, (short) target);
      statement.setShort(3, (short) largeCount);
      statement.setShort(4, (short) 1);
      statement.setInt(5, 1);
      statement.setString(6, referenceSolution);
      statement.setShort(7, (short) 1);
      statement.executeUpdate();
      return generatedId(statement);
    }
  }

  private static Short[] box(short[] values) {
    Short[] boxed = new Short[values.length];
    for (int i = 0; i < values.length; i++) {
      boxed[i] = values[i];
    }
    return boxed;
  }

  private static long generatedId(Statement statement) throws SQLException {
    try (ResultSet keys = statement.getGeneratedKeys()) {
      keys.next();
      return keys.getLong(1);
    }
  }
}
