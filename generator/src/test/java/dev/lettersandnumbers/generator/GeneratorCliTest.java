package dev.lettersandnumbers.generator;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class GeneratorCliTest {

  @Test
  void noArgsPrintsUsageAndFails() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[0], new PrintStream(new ByteArrayOutputStream()), new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("Usage:");
  }

  @Test
  void unknownCommandFails() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"bogus"},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("Unknown command 'bogus'");
  }

  @Test
  void scheduleRequiresFrom() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"schedule", "--days=730"},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--from");
  }

  @Test
  void scheduleRequiresDays() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"schedule", "--from=2026-10-01"},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--days");
  }

  @Test
  void lettersRequiresOut() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"letters"},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--out");
  }

  @Test
  void numbersRequiresCount(@org.junit.jupiter.api.io.TempDir Path tempDir) {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"numbers", "--out=" + tempDir.resolve("numbers.jsonl")},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--count");
  }

  @Test
  void numbersRequiresOut() {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int exitCode =
        GeneratorCli.run(
            new String[] {"numbers", "--count=5"},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(err));

    assertThat(exitCode).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("--out");
  }

  @Test
  void lettersWritesAJsonlFileWithAMetadataLineFirst(@org.junit.jupiter.api.io.TempDir Path tempDir)
      throws Exception {
    Path out = tempDir.resolve("letter_sets.jsonl");

    int exitCode =
        GeneratorCli.run(
            new String[] {"letters", "--out=" + out},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(new ByteArrayOutputStream()));

    assertThat(exitCode).isEqualTo(0);
    var lines = Files.readAllLines(out, StandardCharsets.UTF_8);
    assertThat(lines).isNotEmpty();
    assertThat(lines.get(0)).contains("\"type\":\"metadata\"");
    assertThat(lines.get(1)).contains("\"type\":\"letterSet\"");
  }

  @Test
  void numbersWritesTheRequestedCount(@org.junit.jupiter.api.io.TempDir Path tempDir)
      throws Exception {
    Path out = tempDir.resolve("number_sets.jsonl");

    int exitCode =
        GeneratorCli.run(
            new String[] {"numbers", "--count=5", "--seed=1", "--out=" + out},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(new ByteArrayOutputStream()));

    assertThat(exitCode).isEqualTo(0);
    var lines = Files.readAllLines(out, StandardCharsets.UTF_8);
    assertThat(lines).hasSize(6); // 1 metadata + 5 number sets
    assertThat(lines.get(0)).contains("\"seed\":1");
  }

  @Test
  void sameSeedProducesByteIdenticalNumberSetsOutput(@org.junit.jupiter.api.io.TempDir Path tempDir)
      throws Exception {
    Path outA = tempDir.resolve("a.jsonl");
    Path outB = tempDir.resolve("b.jsonl");

    GeneratorCli.run(
        new String[] {"numbers", "--count=20", "--seed=99", "--out=" + outA},
        new PrintStream(new ByteArrayOutputStream()),
        new PrintStream(new ByteArrayOutputStream()));
    GeneratorCli.run(
        new String[] {"numbers", "--count=20", "--seed=99", "--out=" + outB},
        new PrintStream(new ByteArrayOutputStream()),
        new PrintStream(new ByteArrayOutputStream()));

    assertThat(Files.readString(outA)).isEqualTo(Files.readString(outB));
  }
}
