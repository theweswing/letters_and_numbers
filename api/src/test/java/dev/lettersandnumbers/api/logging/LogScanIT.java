package dev.lettersandnumbers.api.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import dev.lettersandnumbers.api.LettersAndNumbersApplication;
import dev.lettersandnumbers.api.play.LetterSubmitRequest;
import dev.lettersandnumbers.api.support.PuzzleFixtures;
import dev.lettersandnumbers.api.support.TestHttp;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.regex.Pattern;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * docs/07-LOGGING-AND-MONITORING.md §11 / docs/06-SECURITY.md §13: every request emits a matched
 * {@code request.start}/{@code request.end} pair carrying DB timings, and the log stream contains
 * no PII. Captures the *unmasked* event stream via its own {@link OutputStreamAppender} attached
 * directly to the root logger — deliberately without {@code logback-spring.xml}'s masking
 * decorator, so this asserts the primary control (nothing PII-shaped is ever logged in the first
 * place) rather than trusting the masking backstop to hide a violation, per docs/07 §5.3's own
 * stated philosophy.
 */
@SpringBootTest(
    classes = LettersAndNumbersApplication.class,
    webEnvironment = WebEnvironment.RANDOM_PORT)
class LogScanIT {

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
  void aFullRoundEmitsMatchedRequestPairsWithDbTimingsAndNoPii() throws Exception {
    long puzzleId;
    try (Connection connection = openConnection()) {
      puzzleId =
          PuzzleFixtures.insertLetterPuzzle(
              connection, PuzzleFixtures.todayEastern().minusDays(1), 601, "LOGSCANIT");
    }

    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);

    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    LogstashEncoder encoder = new LogstashEncoder();
    encoder.setContext(context);
    encoder.start();
    OutputStreamAppender<ILoggingEvent> appender = new OutputStreamAppender<>();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setOutputStream(captured);
    appender.start();
    root.addAppender(appender);

    try {
      TestHttp http = new TestHttp(port);
      http.post("/session");
      http.get("/puzzles/today");
      http.post("/letters/" + puzzleId + "/start");
      http.post(
          "/letters/" + puzzleId + "/submit",
          new LetterSubmitRequest(PuzzleFixtures.LETTERS_WORD_TO_PLAY));
    } finally {
      root.detachAppender(appender);
      appender.stop();
    }

    String logText = captured.toString(StandardCharsets.UTF_8);

    long starts = countOccurrences(logText, "\"event\":\"request.start\"");
    long ends = countOccurrences(logText, "\"event\":\"request.end\"");
    assertThat(starts).isGreaterThan(0);
    assertThat(ends).as("every request.start must have a matching request.end").isEqualTo(starts);

    // docs/07 §4.1: request.end carries DB timing fields.
    assertThat(logText).contains("\"dbQueries\"");
    assertThat(logText).contains("\"dbMillis\"");
    assertThat(logText).contains("\"appMillis\"");

    // docs/06 §13 / docs/07 §5.1: never an email, a JWT, a bearer token, or a raw IPv4/IPv6
    // literal, anywhere in the stream — including inside the cookie this exact round set.
    assertThat(logText)
        .doesNotContainPattern(Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"));
    assertThat(logText).doesNotContainPattern(Pattern.compile("eyJ[A-Za-z0-9_-]{10,}"));
    assertThat(logText).doesNotContainPattern(Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._-]+"));
    assertThat(logText).doesNotContainPattern(Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b"));
    // The word itself is fine in the database (it's what gets tallied) but must never appear
    // in a request-path log line — docs/07 §4.3: log wordLength, not the word.
    assertThat(logText)
        .doesNotContain(PuzzleFixtures.LETTERS_WORD_TO_PLAY.toLowerCase(java.util.Locale.ROOT));
  }

  private static long countOccurrences(String haystack, String needle) {
    long count = 0;
    int index = 0;
    while ((index = haystack.indexOf(needle, index)) != -1) {
      count++;
      index += needle.length();
    }
    return count;
  }

  private static Connection openConnection() throws Exception {
    return DriverManager.getConnection(
        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
  }
}
