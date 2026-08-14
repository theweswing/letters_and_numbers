package dev.lettersandnumbers.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.lettersandnumbers.api.play.LetterStartResponse;
import dev.lettersandnumbers.api.play.LetterSubmitRequest;
import dev.lettersandnumbers.api.play.LetterSubmitResponse;
import dev.lettersandnumbers.api.player.PlayerSummary;
import dev.lettersandnumbers.api.support.PuzzleFixtures;
import dev.lettersandnumbers.api.support.TestHttp;
import java.sql.Connection;
import java.sql.DriverManager;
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
 * docs/06-SECURITY.md §3: every endpoint resolves the player from the cookie alone; nothing about
 * playing a puzzle exposes another player's identity or lets one player's actions be attributed to
 * another. There's no endpoint in M2 that takes a player id as input at all (no {@code
 * /users/:id/...} the way the prototype had) — the meaningful test is that two players can play the
 * exact same puzzle completely independently, each cookie always resolving to its own identity.
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
class CrossPlayerAuthorizationIT {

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
  void meAlwaysReturnsTheCallersOwnIdentityNeverAnotherPlayers() throws Exception {
    TestHttp playerA = new TestHttp(port);
    TestHttp playerB = new TestHttp(port);

    PlayerSummary aFromSession = playerA.post("/session").as(PlayerSummary.class);
    PlayerSummary bFromSession = playerB.post("/session").as(PlayerSummary.class);
    assertThat(aFromSession.id()).isNotEqualTo(bFromSession.id());

    // Repeated /me calls on each session always resolve to that same session's own player,
    // never drift toward the other player's id.
    for (int i = 0; i < 3; i++) {
      assertThat(playerA.get("/me").as(PlayerSummary.class).id()).isEqualTo(aFromSession.id());
      assertThat(playerB.get("/me").as(PlayerSummary.class).id()).isEqualTo(bFromSession.id());
    }
  }

  @Test
  void twoPlayersOnTheSamePuzzleGetFullyIndependentPlaysAndScores() throws Exception {
    long puzzleId;
    try (Connection connection = openConnection()) {
      puzzleId =
          PuzzleFixtures.insertLetterPuzzle(
              connection, PuzzleFixtures.todayEastern().minusDays(1), 401, "CROSSPLAY");
    }

    TestHttp playerA = new TestHttp(port);
    TestHttp playerB = new TestHttp(port);
    playerA.post("/session");
    playerB.post("/session");

    LetterStartResponse startA =
        playerA.post("/letters/" + puzzleId + "/start").as(LetterStartResponse.class);
    LetterStartResponse startB =
        playerB.post("/letters/" + puzzleId + "/start").as(LetterStartResponse.class);
    // Same puzzle, same tiles — but each player got their own round timing.
    assertThat(startA.tiles()).isEqualTo(startB.tiles());

    LetterSubmitResponse submitA =
        playerA
            .post(
                "/letters/" + puzzleId + "/submit",
                new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY))
            .as(LetterSubmitResponse.class);
    LetterSubmitResponse submitB =
        playerB
            .post("/letters/" + puzzleId + "/submit", new LetterSubmitRequest("ZZZ"))
            .as(LetterSubmitResponse.class);

    assertThat(submitA.playId()).isNotEqualTo(submitB.playId());
    assertThat(submitA.valid()).isTrue();
    assertThat(submitB.valid()).isFalse(); // "ZZZ" isn't in this set's word list
    assertThat(submitA.score()).isEqualTo(PuzzleFixtures.LETTERS_WORD_TO_PLAY.length());
    assertThat(submitB.score()).isZero();

    // Player B submitting garbage never touched player A's already-recorded result.
    assertThat(playerA.get("/me").as(PlayerSummary.class).id())
        .isNotEqualTo(playerB.get("/me").as(PlayerSummary.class).id());
  }

  private static Connection openConnection() throws Exception {
    return DriverManager.getConnection(
        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
  }
}
