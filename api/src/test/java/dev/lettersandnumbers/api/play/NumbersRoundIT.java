package dev.lettersandnumbers.api.play;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.api.LettersAndNumbersApplication;
import dev.lettersandnumbers.api.player.PlayerSummary;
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
import java.time.LocalDate;
import java.util.List;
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
 * The Numbers game's M2 acceptance criteria — the same shape as {@link LettersRoundIT}, but Numbers
 * scores in the opposite direction (0 is perfect, 10 is worst) so "closes the round harshly" means
 * the round closes at score 10 here, not 0.
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestClockConfig.class)
class NumbersRoundIT {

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
    ((MutableClock) clock).advanceTo(Instant.now());
  }

  @Test
  void fullRoundPlayableEndToEndAndNoResponseBeforeSubmitLeaksTheReferenceSolution()
      throws Exception {
    long puzzleId = insertPuzzle(PuzzleFixtures.todayEastern(), 301);
    // GET /puzzles/today requires both games to have a puzzle scheduled today.
    try (Connection connection = openConnection()) {
      PuzzleFixtures.insertLetterPuzzle(
          connection, PuzzleFixtures.todayEastern(), 302, "NUMROUND1");
    }
    TestHttp http = new TestHttp(port);

    http.post("/session").as(PlayerSummary.class);
    TestHttp.ApiResponse today = http.get("/puzzles/today");
    assertThat(today.status()).isEqualTo(200);

    TestHttp.ApiResponse start = http.post("/numbers/" + puzzleId + "/start");
    assertThat(start.status()).isEqualTo(200);
    NumberStartResponse startBody = start.as(NumberStartResponse.class);
    assertThat(startBody.target()).isEqualTo(PuzzleFixtures.NUMBERS_TARGET);

    // docs/06-SECURITY.md §4: no pre-submit response may contain the reference solution.
    for (String body : new String[] {today.body(), start.body()}) {
      assertThat(body).doesNotContain(PuzzleFixtures.NUMBERS_REFERENCE_SOLUTION);
    }

    TestHttp.ApiResponse submit =
        http.post("/numbers/" + puzzleId + "/submit", winningSubmitRequest());
    assertThat(submit.status()).isEqualTo(200);
    NumberSubmitResponse submitBody = submit.as(NumberSubmitResponse.class);
    assertThat(submitBody.result()).isEqualTo(PuzzleFixtures.NUMBERS_TARGET);
    assertThat(submitBody.solved()).isTrue();
    assertThat(submitBody.rawDifferential()).isZero();
    assertThat(submitBody.score()).isZero(); // 0 is the *perfect* Numbers score
  }

  @Test
  void secondStartReturnsTheOriginalStartedAt() throws Exception {
    long puzzleId = insertPuzzle(PuzzleFixtures.todayEastern().minusDays(1), 303);
    TestHttp http = new TestHttp(port);
    http.post("/session");

    NumberStartResponse first =
        http.post("/numbers/" + puzzleId + "/start").as(NumberStartResponse.class);
    NumberStartResponse second =
        http.post("/numbers/" + puzzleId + "/start").as(NumberStartResponse.class);

    assertThat(second.startedAt()).isEqualTo(first.startedAt());
    assertThat(second.deadlineAt()).isEqualTo(first.deadlineAt());
  }

  @Test
  void secondSubmitReturnsTheExistingPlayWithNoDuplicateRow() throws Exception {
    long puzzleId = insertPuzzle(PuzzleFixtures.todayEastern().minusDays(2), 304);
    TestHttp http = new TestHttp(port);
    http.post("/session");
    http.post("/numbers/" + puzzleId + "/start");

    var request = winningSubmitRequest();
    NumberSubmitResponse first =
        http.post("/numbers/" + puzzleId + "/submit", request).as(NumberSubmitResponse.class);
    NumberSubmitResponse second =
        http.post("/numbers/" + puzzleId + "/submit", request).as(NumberSubmitResponse.class);

    assertThat(second.playId()).isEqualTo(first.playId());
    assertThat(countNumberPlaysFor(puzzleId)).isEqualTo(1);
  }

  @Test
  void submitAfterDeadlinePlusGraceIsRejectedAndClosesTheRoundAtTheWorstScore() throws Exception {
    long puzzleId = insertPuzzle(PuzzleFixtures.todayEastern().minusDays(3), 305);
    TestHttp http = new TestHttp(port);
    http.post("/session");
    NumberStartResponse start =
        http.post("/numbers/" + puzzleId + "/start").as(NumberStartResponse.class);

    ((MutableClock) clock).advanceTo(start.deadlineAt().plus(Duration.ofSeconds(4)));

    TestHttp.ApiResponse lateSubmit =
        http.post("/numbers/" + puzzleId + "/submit", winningSubmitRequest());
    assertThat(lateSubmit.status()).isEqualTo(409);
    assertThat(lateSubmit.body()).contains("ROUND_EXPIRED");

    // docs/00-OVERVIEW.md §2.2: "Producing nothing ⇒ 10" — the worst Numbers score, not 0
    // (which would mean "perfect" here). Proven via the idempotent second-submit path, itself
    // an M2 acceptance criterion.
    NumberSubmitResponse afterClose =
        http.post("/numbers/" + puzzleId + "/submit", winningSubmitRequest())
            .as(NumberSubmitResponse.class);
    assertThat(afterClose.score()).isEqualTo(10);
    assertThat(afterClose.solved()).isFalse();
    assertThat(afterClose.result()).isNull();
    assertThat(afterClose.rawDifferential()).isNull();
  }

  @Test
  void scoreIsMinRawDifferentialAndTenAndBothValuesArePersisted() throws Exception {
    // A puzzle whose target (123) the known winning step (100 + 3 = 103) *doesn't* hit exactly
    // — 20 away, comfortably over the 10 cap, so the response's score and rawDifferential must
    // genuinely differ from each other to prove min() is actually being applied.
    long puzzleId;
    try (Connection connection = openConnection()) {
      puzzleId =
          PuzzleFixtures.insertNumberPuzzle(
              connection,
              PuzzleFixtures.todayEastern().minusDays(4),
              306,
              PuzzleFixtures.NUMBERS_TILES,
              123,
              PuzzleFixtures.NUMBERS_REFERENCE_SOLUTION);
    }
    TestHttp http = new TestHttp(port);
    http.post("/session");
    http.post("/numbers/" + puzzleId + "/start");

    var request = new NumberSubmitRequest(List.of(new StepRequest(100, "+", 3, null)));
    NumberSubmitResponse response =
        http.post("/numbers/" + puzzleId + "/submit", request).as(NumberSubmitResponse.class);

    assertThat(response.result()).isEqualTo(103);
    assertThat(response.target()).isEqualTo(123);
    assertThat(response.rawDifferential()).isEqualTo(20);
    assertThat(response.score()).isEqualTo(10); // min(20, 10)
  }

  @Test
  void illegalStepIsRejectedWithoutClosingTheRound() throws Exception {
    long puzzleId = insertPuzzle(PuzzleFixtures.todayEastern().minusDays(5), 307);
    TestHttp http = new TestHttp(port);
    http.post("/session");
    http.post("/numbers/" + puzzleId + "/start");

    // Tile 100 appears once on the board — using it as both operands of one step reuses it.
    var illegalRequest = new NumberSubmitRequest(List.of(new StepRequest(100, "+", 100, null)));
    TestHttp.ApiResponse illegal = http.post("/numbers/" + puzzleId + "/submit", illegalRequest);
    assertThat(illegal.status()).isEqualTo(422);
    assertThat(illegal.body()).contains("ILLEGAL_STEP");

    // The round is still open — a legal solve afterward still succeeds.
    NumberSubmitResponse legal =
        http.post("/numbers/" + puzzleId + "/submit", winningSubmitRequest())
            .as(NumberSubmitResponse.class);
    assertThat(legal.solved()).isTrue();
  }

  private static NumberSubmitRequest winningSubmitRequest() {
    return new NumberSubmitRequest(List.of(new StepRequest(100, "+", 3, null)));
  }

  private long insertPuzzle(LocalDate date, int puzzleNumber) throws Exception {
    try (Connection connection = openConnection()) {
      return PuzzleFixtures.insertNumberPuzzle(connection, date, puzzleNumber);
    }
  }

  private int countNumberPlaysFor(long puzzleId) throws Exception {
    try (Connection connection = openConnection();
        Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "select count(*) from number_play where number_puzzle_id = " + puzzleId)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private static Connection openConnection() throws Exception {
    return DriverManager.getConnection(
        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
  }
}
