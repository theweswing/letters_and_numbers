package dev.lettersandnumbers.core.letters;

import java.util.ArrayList;
import java.util.List;

/**
 * Enumerates every sub-multiset of a sorted signature, including the empty string and the signature
 * itself. See docs/02-CONTENT-GENERATION.md §2.2 — this is what turns "does this 9-letter set
 * contain a word of every length" into ≤512 hash lookups instead of a full scan of the dictionary.
 *
 * <p>Grouping the signature into {@code (char, count)} runs and taking the cartesian product of
 * {@code 0..count} for each run is bijective — every combination of per-character counts produces
 * exactly one distinct sub-multiset string, so the result never contains duplicates.
 */
public final class SubMultisets {

  private SubMultisets() {}

  public static List<String> of(String sortedSignature) {
    List<Character> chars = new ArrayList<>();
    List<Integer> counts = new ArrayList<>();
    int i = 0;
    while (i < sortedSignature.length()) {
      char c = sortedSignature.charAt(i);
      int j = i;
      while (j < sortedSignature.length() && sortedSignature.charAt(j) == c) {
        j++;
      }
      chars.add(c);
      counts.add(j - i);
      i = j;
    }

    List<String> out = new ArrayList<>();
    generate(chars, counts, 0, new StringBuilder(), out);
    return out;
  }

  private static void generate(
      List<Character> chars,
      List<Integer> counts,
      int index,
      StringBuilder current,
      List<String> out) {
    if (index == chars.size()) {
      out.add(current.toString());
      return;
    }
    char c = chars.get(index);
    int max = counts.get(index);
    int startLength = current.length();
    for (int k = 0; k <= max; k++) {
      if (k > 0) {
        current.append(c);
      }
      generate(chars, counts, index + 1, current, out);
    }
    current.setLength(startLength);
  }
}
