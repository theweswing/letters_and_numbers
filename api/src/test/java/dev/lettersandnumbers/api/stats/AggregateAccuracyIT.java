package dev.lettersandnumbers.api.stats;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.api.LettersAndNumbersApplication;
import dev.lettersandnumbers.api.play.LetterSubmitRequest;
import dev.lettersandnumbers.api.support.PuzzleFixtures;
import dev.lettersandnumbers.api.support.TestHttp;
import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * docs/03-ROADMAP.md M2: "Aggregates match a brute-force recount over {@code letter_play}." {@link
 * dev.lettersandnumbers.api.stats.JdbcPuzzleStatsWriter} updates {@code letter_puzzle_stats}
 * incrementally on every submit — this plays several real rounds with different outcomes (valid
 * words of different scores, an invalid word) through the real HTTP endpoints, then independently
 * recomputes the same numbers with a {@code group by}/{@code count(*)} over {@code letter_play} and
 * asserts they agree exactly. This is the test that would catch the aggregate write missing a
 * player, double-counting a retry, or drifting from the histogram it's supposed to mirror.
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
class AggregateAccuracyIT {

  private static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @AfterAll
  static void stopContainer() {
    POSTGRES.stop();
  }

  @LocalServerPort private int port;

  @Test
  void letterPuzzleStatsMatchABruteForceRecountOverLetterPlay() throws Exception {
    long puzzleId;
    try (Connection connection = openConnection()) {
      puzzleId =
          PuzzleFixtures.insertLetterPuzzle(
              connection, PuzzleFixtures.todayEastern().minusDays(1), 501, "AGGREGATE");
    }

    // Five independent players: three valid words of different lengths (scores 6, 7, 4), and
    // two invalid submissions (one blank, one garbage) — a realistic, non-uniform spread.
    String[] words = {
      PuzzleFixtures.LETTERS_WORD_TO_PLAY, // valid, 6
      PuzzleFixtures.LETTERS_LONGER_WORD, // valid, 7
      PuzzleFixtures.LETTERS_SHORT_WORD, // valid, 4
      "ZZZZ", // invalid
      "" // blank, also invalid
    };
    for (String word : words) {
      TestHttp player = new TestHttp(port);
      player.post("/session");
      player.post("/letters/" + puzzleId + "/start");
      TestHttp.ApiResponse submit =
          player.post("/letters/" + puzzleId + "/submit", new LetterSubmitRequest(word));
      assertThat(submit.status()).isEqualTo(200);
    }

    try (Connection connection = openConnection()) {
      assertAggregatesMatchBruteForce(connection, puzzleId);
    }
  }

  private void assertAggregatesMatchBruteForce(Connection connection, long puzzleId)
      throws Exception {
    Recount recount = bruteForceRecount(connection, puzzleId);

    try (Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select plays, score_sum, invalid_plays, hist from letter_puzzle_stats"
                    + " where letter_puzzle_id = "
                    + puzzleId)) {
      assertThat(rs.next()).as("letter_puzzle_stats row should exist").isTrue();
      assertThat(rs.getInt("plays")).isEqualTo(recount.plays());
      assertThat(rs.getInt("score_sum")).isEqualTo(recount.scoreSum());
      assertThat(rs.getInt("invalid_plays")).isEqualTo(recount.invalidPlays());

      Array histArray = rs.getArray("hist");
      Integer[] hist = (Integer[]) histArray.getArray();
      for (int score = 0; score < recount.hist().length; score++) {
        assertThat(hist[score])
            .as("histogram bucket for score " + score)
            .isEqualTo(recount.hist()[score]);
      }
    }
  }

  private Recount bruteForceRecount(Connection connection, long puzzleId) throws Exception {
    int plays = 0;
    int scoreSum = 0;
    int invalidPlays = 0;
    int[] hist = new int[10];

    try (Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select score, valid from letter_play where letter_puzzle_id = " + puzzleId)) {
      while (rs.next()) {
        plays++;
        int score = rs.getInt("score");
        boolean valid = rs.getBoolean("valid");
        scoreSum += score;
        if (!valid) {
          invalidPlays++;
        }
        hist[score]++;
      }
    }
    return new Recount(plays, scoreSum, invalidPlays, hist);
  }

  private record Recount(int plays, int scoreSum, int invalidPlays, int[] hist) {}

  private static Connection openConnection() throws Exception {
    return DriverManager.getConnection(
        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
  }
}
