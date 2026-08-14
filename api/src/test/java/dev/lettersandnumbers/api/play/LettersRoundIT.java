package dev.lettersandnumbers.api.play;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.api.LettersAndNumbersApplication;
import dev.lettersandnumbers.api.player.PlayerSummary;
import dev.lettersandnumbers.api.puzzle.TodayResponse;
import dev.lettersandnumbers.api.support.MutableClock;
import dev.lettersandnumbers.api.support.PuzzleFixtures;
import dev.lettersandnumbers.api.support.TestClockConfig;
import dev.lettersandnumbers.api.support.TestHttp;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The Letters game's M2 acceptance criteria (docs/03-ROADMAP.md), played end to end over real HTTP
 * against a real Postgres — no mocks. Each test method plays its own puzzle so tests never
 * interfere with each other's data. {@code letter_puzzle.puzzle_date} is unique, so only the test
 * that actually needs {@code GET /puzzles/today} to reflect its puzzle uses the real "today" — the
 * rest schedule theirs on a distinct past date, which {@code start}/{@code submit} treat exactly
 * the same as today (only a *future* date is rejected).
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestClockConfig.class)
class LettersRoundIT {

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
  @Autowired private java.time.Clock clock;

  @BeforeEach
  void resetClock() {
    // The Clock bean is a singleton shared by every test method in this class (one Spring
    // context, reused). Without resetting it, a clock-advancing test (the late-submit one)
    // would leak its advanced "now" into whichever test JUnit happens to run next — test order
    // is not something to depend on.
    ((MutableClock) clock).advanceTo(Instant.now());
  }

  @Test
  void fullRoundPlayableEndToEndAndNoResponseBeforeSubmitLeaksAnswers() throws Exception {
    String signature = "FULLROUND";
    long puzzleId = insertPuzzle(101, PuzzleFixtures.todayEastern(), signature);
    // GET /puzzles/today requires both games to have a puzzle scheduled today, even though
    // this test only plays Letters.
    try (Connection connection = openConnection()) {
      PuzzleFixtures.insertNumberPuzzle(connection, PuzzleFixtures.todayEastern(), 201);
    }
    TestHttp http = new TestHttp(port);

    TestHttp.ApiResponse session = http.post("/session");
    assertThat(session.status()).isEqualTo(200);
    assertThat(session.as(PlayerSummary.class).id()).isNotNull();

    TestHttp.ApiResponse today = http.get("/puzzles/today");
    assertThat(today.status()).isEqualTo(200);
    TodayResponse todayBody = today.as(TodayResponse.class);
    assertThat(todayBody.letters().puzzleId()).isEqualTo(puzzleId);
    assertThat(todayBody.letters().status().toString()).isEqualTo("NOT_STARTED");

    TestHttp.ApiResponse start = http.post("/letters/" + puzzleId + "/start");
    assertThat(start.status()).isEqualTo(200);
    LetterStartResponse startBody = start.as(LetterStartResponse.class);
    assertThat(startBody.tiles()).isEqualTo(signature);

    // docs/06-SECURITY.md §4: no response before submission may contain the word list or the
    // nine — checked against every pre-submit response gathered above.
    for (String body : new String[] {today.body(), start.body()}) {
      assertThat(body).doesNotContainIgnoringCase(PuzzleFixtures.LETTERS_NINE_WORD);
      assertThat(body).doesNotContainIgnoringCase(PuzzleFixtures.LETTERS_WORD_TO_PLAY);
      assertThat(body).doesNotContainIgnoringCase(PuzzleFixtures.LETTERS_LONGER_WORD);
    }

    TestHttp.ApiResponse submit =
        http.post(
            "/letters/" + puzzleId + "/submit",
            new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY));
    assertThat(submit.status()).isEqualTo(200);
    LetterSubmitResponse submitBody = submit.as(LetterSubmitResponse.class);
    assertThat(submitBody.valid()).isTrue();
    assertThat(submitBody.score()).isEqualTo(PuzzleFixtures.LETTERS_WORD_TO_PLAY.length());
    assertThat(submitBody.word()).isEqualTo(PuzzleFixtures.LETTERS_WORD_TO_PLAY);
  }

  @Test
  void secondStartReturnsTheOriginalStartedAt() throws Exception {
    long puzzleId = insertPuzzle(102, PuzzleFixtures.todayEastern().minusDays(1), "SECONDSTA");
    TestHttp http = new TestHttp(port);
    http.post("/session");

    LetterStartResponse first =
        http.post("/letters/" + puzzleId + "/start").as(LetterStartResponse.class);
    LetterStartResponse second =
        http.post("/letters/" + puzzleId + "/start").as(LetterStartResponse.class);

    assertThat(second.startedAt()).isEqualTo(first.startedAt());
    assertThat(second.deadlineAt()).isEqualTo(first.deadlineAt());
  }

  @Test
  void secondSubmitReturnsTheExistingPlayWithNoDuplicateRow() throws Exception {
    long puzzleId = insertPuzzle(103, PuzzleFixtures.todayEastern().minusDays(2), "SECONDSUB");
    TestHttp http = new TestHttp(port);
    http.post("/session");
    http.post("/letters/" + puzzleId + "/start");

    var request = new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY);
    LetterSubmitResponse first =
        http.post("/letters/" + puzzleId + "/submit", request).as(LetterSubmitResponse.class);
    LetterSubmitResponse second =
        http.post("/letters/" + puzzleId + "/submit", request).as(LetterSubmitResponse.class);

    assertThat(second.playId()).isEqualTo(first.playId());
    assertThat(second.submittedAt()).isEqualTo(first.submittedAt());
    assertThat(countLetterPlaysFor(puzzleId)).isEqualTo(1);
  }

  @Test
  void submitAfterDeadlinePlusGraceIsRejectedAndClosesTheRoundAtScoreZero() throws Exception {
    long puzzleId = insertPuzzle(104, PuzzleFixtures.todayEastern().minusDays(3), "LATESUBMI");
    TestHttp http = new TestHttp(port);
    http.post("/session");
    LetterStartResponse start =
        http.post("/letters/" + puzzleId + "/start").as(LetterStartResponse.class);

    MutableClock mutableClock = (MutableClock) clock;
    mutableClock.advanceTo(start.deadlineAt().plus(Duration.ofSeconds(4)));

    TestHttp.ApiResponse lateSubmit =
        http.post(
            "/letters/" + puzzleId + "/submit",
            new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY));
    assertThat(lateSubmit.status()).isEqualTo(409);
    assertThat(lateSubmit.body()).contains("ROUND_EXPIRED");

    // The round closed at score 0 despite being rejected — the idempotent second-submit path
    // (itself an M2 acceptance criterion) is what proves it without touching the DB directly.
    LetterSubmitResponse afterClose =
        http.post(
                "/letters/" + puzzleId + "/submit",
                new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY))
            .as(LetterSubmitResponse.class);
    assertThat(afterClose.score()).isZero();
    assertThat(afterClose.valid()).isFalse();
  }

  @Test
  void futureDatedPuzzleReturnsPuzzleNotAvailableNeverTiles() throws Exception {
    long futurePuzzleId = insertPuzzle(999, PuzzleFixtures.todayEastern().plusDays(1), "FUTUREDAY");
    TestHttp http = new TestHttp(port);
    http.post("/session");

    TestHttp.ApiResponse start = http.post("/letters/" + futurePuzzleId + "/start");

    assertThat(start.status()).isEqualTo(404);
    assertThat(start.body()).contains("PUZZLE_NOT_AVAILABLE");
    assertThat(start.body()).doesNotContain("FUTUREDAY");
  }

  private long insertPuzzle(int puzzleNumber, java.time.LocalDate date, String signature)
      throws Exception {
    try (Connection connection = openConnection()) {
      return PuzzleFixtures.insertLetterPuzzle(connection, date, puzzleNumber, signature);
    }
  }

  private int countLetterPlaysFor(long puzzleId) throws Exception {
    try (Connection connection = openConnection();
        Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select count(*) from letter_play where letter_puzzle_id = " + puzzleId)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private static Connection openConnection() throws Exception {
    return DriverManager.getConnection(
        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
  }
}
