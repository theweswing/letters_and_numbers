package dev.lettersandnumbers.core.letters;

import java.util.Arrays;
import java.util.Locale;

/**
 * A word's signature is its letters sorted alphabetically — the natural key for "which letter set
 * is this a member of." See docs/02-CONTENT-GENERATION.md §2.2.
 *
 * <pre>{@code
 * Signature.of("darkens")   -> "adeknrs"
 * Signature.of("abasement") -> "aabeemnst"
 * }</pre>
 */
public final class Signature {

  private Signature() {}

  public static String of(String word) {
    char[] chars = word.toLowerCase(Locale.ROOT).toCharArray();
    Arrays.sort(chars);
    return new String(chars);
  }
}
