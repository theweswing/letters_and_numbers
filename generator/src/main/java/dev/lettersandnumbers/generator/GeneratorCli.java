package dev.lettersandnumbers.generator;

import dev.lettersandnumbers.core.letters.WordList;
import dev.lettersandnumbers.generator.db.Database;
import dev.lettersandnumbers.generator.db.PuzzleScheduler;
import dev.lettersandnumbers.generator.db.SeedLoader;
import dev.lettersandnumbers.generator.db.SeedReader;
import dev.lettersandnumbers.generator.db.Verifier;
import dev.lettersandnumbers.generator.letters.LetterSetGenerator;
import dev.lettersandnumbers.generator.letters.WordListLoader;
import dev.lettersandnumbers.generator.numbers.NumberSetCandidate;
import dev.lettersandnumbers.generator.numbers.NumberSetGenerator;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Entry point and subcommand dispatch for the content generator: {@code letters}, {@code numbers},
 * {@code schedule}, {@code verify} — docs/02-CONTENT-GENERATION.md §4.
 */
public final class GeneratorCli {

  private static final Set<String> KNOWN_COMMANDS =
      Set.of("letters", "numbers", "schedule", "verify");
  private static final long DEFAULT_SEED = 0L;

  private GeneratorCli() {}

  public static void main(String[] args) {
    int exitCode = run(args, System.out, System.err);
    if (exitCode != 0) {
      System.exit(exitCode);
    }
  }

  /** Testable entry point: no {@code System.exit}, output goes to the given streams. */
  static int run(String[] args, PrintStream out, PrintStream err) {
    if (args.length == 0) {
      err.println(usage());
      return 2;
    }

    String command = args[0];
    Map<String, String> options = parseOptions(args);

    if (!KNOWN_COMMANDS.contains(command)) {
      err.printf("Unknown command '%s'.%n%n%s%n", command, usage());
      return 2;
    }

    try {
      return switch (command) {
        case "letters" -> runLetters(options, out);
        case "numbers" -> runNumbers(options, out);
        case "schedule" -> runSchedule(options, out);
        case "verify" -> runVerify(options, out);
        default -> throw new AssertionError("unreachable, checked above");
      };
    } catch (RequiredOptionMissing e) {
      err.println(e.getMessage());
      return 2;
    } catch (IOException e) {
      err.println("I/O error: " + e.getMessage());
      return 1;
    } catch (SQLException e) {
      err.println("Database error: " + e.getMessage());
      return 1;
    }
  }

  private static int runLetters(Map<String, String> options, PrintStream out) throws IOException {
    String wordlist = options.getOrDefault("wordlist", "wordlists/enable1.txt");
    String commonality = options.getOrDefault("commonality", "wordlists/popular.txt");
    String outPath = require(options, "out");
    long seed = Long.parseLong(options.getOrDefault("seed", Long.toString(DEFAULT_SEED)));

    out.printf("Loading word list %s and commonality list %s...%n", wordlist, commonality);
    var enable = WordListLoader.loadWordList(wordlist);
    var commonalityWords = WordListLoader.loadCommonalitySet(commonality);
    out.printf(
        "  %d ingested words (sha256 %s), %d commonality words%n",
        enable.wordList().size(), enable.sha256(), commonalityWords.size());

    var generator = new LetterSetGenerator(enable.wordList(), commonalityWords);
    var result = generator.generate();
    var counts = result.counts();
    out.printf("  %d nine-letter signatures%n", counts.allNineCharSignatures());
    out.printf("  %d after full 2-9 coverage%n", counts.afterCoverage());
    out.printf("  %d after vowel balance (3-5)%n", counts.afterVowelBalance());
    out.printf("  %d after playability floor%n", counts.afterPlayability());
    out.printf("  %d after recognisable-nine gate%n", counts.afterRecognisableNine());

    var metadata =
        new SeedWriter.LetterSetsMetadata(
            seed, enable.sha256(), WordListLoader.sha256Of(commonality), result.sets().size());
    writeToPath(
        outPath, writer -> new SeedWriter().writeLetterSets(writer, metadata, result.sets()));
    out.printf("Wrote %d letter sets to %s%n", result.sets().size(), outPath);
    return 0;
  }

  private static int runNumbers(Map<String, String> options, PrintStream out) throws IOException {
    int count = Integer.parseInt(require(options, "count"));
    String outPath = require(options, "out");
    long seed = Long.parseLong(options.getOrDefault("seed", Long.toString(DEFAULT_SEED)));

    out.printf("Generating %d number sets (seed=%d)...%n", count, seed);
    var generator = new NumberSetGenerator(new Random(seed));
    List<NumberSetCandidate> candidates = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      candidates.add(generator.generateOne());
      if ((i + 1) % 500 == 0) {
        out.printf("  %d/%d...%n", i + 1, count);
      }
    }

    var metadata = new SeedWriter.NumberSetsMetadata(seed, candidates.size());
    writeToPath(outPath, writer -> new SeedWriter().writeNumberSets(writer, metadata, candidates));
    out.printf("Wrote %d number sets to %s%n", candidates.size(), outPath);
    return 0;
  }

  private static int runSchedule(Map<String, String> options, PrintStream out)
      throws IOException, SQLException {
    String game = options.getOrDefault("game", "BOTH").toUpperCase(Locale.ROOT);
    LocalDate from = LocalDate.parse(require(options, "from"));
    int days = Integer.parseInt(require(options, "days"));
    String lettersSeedPath = options.getOrDefault("letters-seed", "seed/letter_sets.jsonl");
    String numbersSeedPath = options.getOrDefault("numbers-seed", "seed/number_sets.jsonl");

    try (Connection connection = Database.connect()) {
      if (game.equals("LETTERS") || game.equals("BOTH")) {
        var records = SeedReader.readLetterSets(Path.of(lettersSeedPath));
        int inserted = new SeedLoader(connection).loadLetterSets(records);
        out.printf(
            "Letters: loaded %d new sets (%d already in the database)%n",
            inserted, records.size() - inserted);
        var result = new PuzzleScheduler(connection).scheduleLetters(from, days);
        out.printf(
            "Letters: assigned %d date(s), %d already scheduled, %d unfilled (ran out of sets)%n",
            result.assigned(), result.alreadyScheduled(), result.ranOutOfSets());
      }
      if (game.equals("NUMBERS") || game.equals("BOTH")) {
        var records = SeedReader.readNumberSets(Path.of(numbersSeedPath));
        int inserted = new SeedLoader(connection).loadNumberSets(records);
        out.printf(
            "Numbers: loaded %d new sets (%d already in the database)%n",
            inserted, records.size() - inserted);
        var result = new PuzzleScheduler(connection).scheduleNumbers(from, days);
        out.printf(
            "Numbers: assigned %d date(s), %d already scheduled, %d unfilled (ran out of sets)%n",
            result.assigned(), result.alreadyScheduled(), result.ranOutOfSets());
      }
      connection.commit();
    }
    return 0;
  }

  private static int runVerify(Map<String, String> options, PrintStream out) throws SQLException {
    String wordlist = options.getOrDefault("wordlist", "wordlists/enable1.txt");
    WordList currentWords = WordListLoader.loadWordList(wordlist).wordList();

    try (Connection connection = Database.connect()) {
      var verifier = new Verifier();
      var numberIssues = verifier.verifyScheduledNumberSets(connection);
      var letterIssues = verifier.verifyLetterSets(connection, currentWords);
      connection.commit(); // read-only, but close the transaction cleanly either way

      for (var issue : numberIssues) {
        out.printf("FAIL number_set id=%d: %s%n", issue.id(), issue.detail());
      }
      for (var issue : letterIssues) {
        out.printf("FAIL letter_set id=%d: %s%n", issue.id(), issue.detail());
      }
      int total = numberIssues.size() + letterIssues.size();
      out.printf(
          "verify: checked scheduled number sets and all letter sets, %d issue(s) found%n", total);
      return total == 0 ? 0 : 1;
    }
  }

  private interface WriterAction {
    void write(java.io.Writer writer) throws IOException;
  }

  private static void writeToPath(String path, WriterAction action) throws IOException {
    Path out = Path.of(path);
    if (out.getParent() != null) {
      Files.createDirectories(out.getParent());
    }
    try (var writer = new BufferedWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
      action.write(writer);
    }
  }

  private static String require(Map<String, String> options, String key) {
    String value = options.get(key);
    if (value == null) {
      throw new RequiredOptionMissing("Missing required option --" + key);
    }
    return value;
  }

  private static final class RequiredOptionMissing extends RuntimeException {
    RequiredOptionMissing(String message) {
      super(message);
    }
  }

  private static Map<String, String> parseOptions(String[] args) {
    Map<String, String> options = new HashMap<>();
    for (int i = 1; i < args.length; i++) {
      String arg = args[i];
      if (!arg.startsWith("--")) {
        continue;
      }
      int eq = arg.indexOf('=');
      if (eq < 0) {
        options.put(arg.substring(2), "true");
      } else {
        options.put(arg.substring(2, eq), arg.substring(eq + 1));
      }
    }
    return options;
  }

  private static String usage() {
    return "Usage: generator <letters|numbers|schedule|verify> [--options]";
  }
}
