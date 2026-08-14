package dev.lettersandnumbers.generator.letters;

import dev.lettersandnumbers.core.letters.WordList;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads a vendored word list resource, applies the ingest rule (docs/02-CONTENT-GENERATION.md §1.2:
 * {@code lowercase → strip → reject if not /^[a-z]{2,9}$/ → dedupe → sort}), and computes its
 * SHA-256 so drift from the recorded checksum in {@code wordlists/CHECKSUMS.sha256} is detectable.
 * This is the one place in the codebase that reads these files — {@code core.letters.WordList} only
 * ever sees the already-ingested result.
 */
public final class WordListLoader {

  private static final Pattern INGESTED_WORD = Pattern.compile("^[a-z]{2,9}$");

  private WordListLoader() {}

  public record Loaded(WordList wordList, String sha256, int rawLineCount) {}

  /** {@code resourcePath} is a classpath resource, e.g. {@code "wordlists/enable1.txt"}. */
  public static Loaded loadWordList(String resourcePath) {
    RawFile raw = readRaw(resourcePath);
    Set<String> ingested = new HashSet<>();
    for (String line : raw.lines()) {
      String candidate = line.strip().toLowerCase(Locale.ROOT);
      if (INGESTED_WORD.matcher(candidate).matches()) {
        ingested.add(candidate);
      }
    }
    return new Loaded(new WordList(ingested), raw.sha256(), raw.lines().size());
  }

  /** The commonality list is a plain membership set — no signature index needed. */
  public static Set<String> loadCommonalitySet(String resourcePath) {
    RawFile raw = readRaw(resourcePath);
    Set<String> ingested = new HashSet<>();
    for (String line : raw.lines()) {
      String candidate = line.strip().toLowerCase(Locale.ROOT);
      if (INGESTED_WORD.matcher(candidate).matches()) {
        ingested.add(candidate);
      }
    }
    return Set.copyOf(ingested);
  }

  /** Just the checksum, for callers that don't need the ingested content itself. */
  public static String sha256Of(String resourcePath) {
    return readRaw(resourcePath).sha256();
  }

  private record RawFile(java.util.List<String> lines, String sha256) {}

  private static RawFile readRaw(String resourcePath) {
    byte[] bytes;
    try (InputStream in = WordListLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
      if (in == null) {
        throw new IllegalArgumentException("Word list resource not found: " + resourcePath);
      }
      bytes = in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException("Failed to read word list: " + resourcePath, e);
    }

    String sha256 = sha256Hex(bytes);
    java.util.List<String> lines = new String(bytes, StandardCharsets.UTF_8).lines().toList();
    return new RawFile(lines, sha256);
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(bytes);
      StringBuilder sb = new StringBuilder(hash.length * 2);
      for (byte b : hash) {
        sb.append(String.format("%02x", b));
      }
      return sb.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 not available", e);
    }
  }
}
