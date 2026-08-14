package dev.lettersandnumbers.generator;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The real end-to-end path: generate content, load and schedule it into an actual Postgres
 * (migrated with the same {@code V1__baseline.sql} the {@code api} module ships), then verify it.
 * This is what M1's "seed loader populating letter_set, letter_set_word, number_set, and ...
 * letter_puzzle / number_puzzle" bullet means in practice.
 */
class ScheduleAndVerifyIT {

  private static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

  @BeforeAll
  static void startAndMigrate() {
    POSTGRES.start();
    System.setProperty("DB_URL", POSTGRES.getJdbcUrl());
    System.setProperty("DB_USER", POSTGRES.getUsername());
    System.setProperty("DB_PASSWORD", POSTGRES.getPassword());

    Path migrationDir =
        Path.of(
                System.getProperty("user.dir"),
                "..",
                "api",
                "src",
                "main",
                "resources",
                "db",
                "migration")
            .normalize();
    Flyway.configure()
        .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("filesystem:" + migrationDir)
        .load()
        .migrate();
  }

  @Test
  void generatesLoadsSchedulesAndVerifiesCleanly(@TempDir Path tempDir) throws Exception {
    Path letterSetsPath = tempDir.resolve("letter_sets.jsonl");
    Path numberSetsPath = tempDir.resolve("number_sets.jsonl");

    // 1. Generate content to JSONL — the file-only half of the pipeline.
    runCli("letters", "--out=" + letterSetsPath);
    runCli("numbers", "--count=30", "--seed=42", "--out=" + numberSetsPath);

    // 2. Load and schedule 10 days of both games.
    String scheduleOut =
        runCli(
            "schedule",
            "--from=2026-10-01",
            "--days=10",
            "--letters-seed=" + letterSetsPath,
            "--numbers-seed=" + numberSetsPath);
    assertThat(scheduleOut).contains("Letters: assigned 10 date(s)");
    assertThat(scheduleOut).contains("Numbers: assigned 10 date(s)");

    // Scoped to this test's own date window — a sibling test method shares the same
    // container/database and schedules its own puzzles into a different window, so a
    // whole-table count here would be order-dependent.
    assertPuzzlesInRange("letter_puzzle", "2026-10-01", "2026-10-11", 10);
    assertPuzzlesInRange("number_puzzle", "2026-10-01", "2026-10-11", 10);
    assertThat(countRows("letter_set")).isGreaterThan(1000); // the full pipeline's ~1526
    assertThat(countRows("letter_set_word")).isGreaterThan(0);
    assertThat(countRows("number_set")).isEqualTo(30);

    // 3. Rerunning schedule for the same range must be a no-op — idempotent (docs §4).
    String rescheduleOut =
        runCli(
            "schedule",
            "--from=2026-10-01",
            "--days=10",
            "--letters-seed=" + letterSetsPath,
            "--numbers-seed=" + numberSetsPath);
    assertThat(rescheduleOut).contains("Letters: assigned 0 date(s), 10 already scheduled");
    assertThat(rescheduleOut).contains("Numbers: assigned 0 date(s), 10 already scheduled");
    assertPuzzlesInRange("letter_puzzle", "2026-10-01", "2026-10-11", 10);
    assertPuzzlesInRange("number_puzzle", "2026-10-01", "2026-10-11", 10);

    // 4. verify finds nothing wrong with what was just generated and scheduled.
    ByteArrayOutputStream verifyOut = new ByteArrayOutputStream();
    int verifyExit =
        GeneratorCli.run(
            new String[] {"verify"},
            new PrintStream(verifyOut),
            new PrintStream(new ByteArrayOutputStream()));
    assertThat(verifyExit).as(verifyOut.toString(StandardCharsets.UTF_8)).isEqualTo(0);
    assertThat(verifyOut.toString(StandardCharsets.UTF_8)).contains("0 issue(s) found");
  }

  @Test
  void displayLettersIsAPermutationOfTheSetsSignature(@TempDir Path tempDir) throws Exception {
    Path letterSetsPath = tempDir.resolve("letter_sets2.jsonl");
    runCli("letters", "--out=" + letterSetsPath);
    runCli(
        "schedule",
        "--game=LETTERS",
        "--from=2027-01-01",
        "--days=3",
        "--letters-seed=" + letterSetsPath);

    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select ls.signature, lp.display_letters from letter_puzzle lp"
                    + " join letter_set ls on ls.id = lp.letter_set_id"
                    + " where lp.puzzle_date >= '2027-01-01' and lp.puzzle_date < '2027-01-04'")) {
      int rows = 0;
      while (rs.next()) {
        rows++;
        char[] signature = rs.getString(1).toCharArray();
        char[] display = rs.getString(2).toCharArray();
        java.util.Arrays.sort(signature);
        java.util.Arrays.sort(display);
        assertThat(display).isEqualTo(signature);
      }
      assertThat(rows).isEqualTo(3);
    }
  }

  private static void assertPuzzlesInRange(
      String table, String fromInclusive, String toExclusive, int expected) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select count(*) from "
                    + table
                    + " where puzzle_date >= '"
                    + fromInclusive
                    + "' and puzzle_date < '"
                    + toExclusive
                    + "'")) {
      rs.next();
      assertThat(rs.getInt(1)).isEqualTo(expected);
    }
  }

  private static int countRows(String table) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("select count(*) from " + table)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private static String runCli(String... args) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode = GeneratorCli.run(args, new PrintStream(out), new PrintStream(err));
    String output = out.toString(StandardCharsets.UTF_8);
    assertThat(exitCode)
        .as(
            "exit code for %s%nstdout: %s%nstderr: %s",
            java.util.Arrays.toString(args), output, err.toString(StandardCharsets.UTF_8))
        .isEqualTo(0);
    return output;
  }
}
