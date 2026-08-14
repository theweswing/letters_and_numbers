package dev.lettersandnumbers.core.letters;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * An immutable, already-ingested word list plus its signature index (docs/02-CONTENT-GENERATION.md
 * §1.2, §2.2 step 1). Reading the source file and applying the ingest rule ({@code lowercase →
 * strip → reject if not /^[a-z]{2,9}$/ → dedupe → sort}) is I/O and happens in {@code generator};
 * this type only ever sees the result.
 */
public final class WordList {

  private static final Pattern VALID_WORD = Pattern.compile("^[a-z]{2,9}$");

  private final Set<String> words;
  private final Map<String, List<String>> bySignature;

  /**
   * {@code normalizedWords} must already satisfy {@code ^[a-z]{2,9}$} — this constructor validates
   * that defensively but does not itself lowercase, strip, or dedupe.
   */
  public WordList(Collection<String> normalizedWords) {
    Set<String> sorted = new TreeSet<>();
    for (String word : normalizedWords) {
      if (!VALID_WORD.matcher(word).matches()) {
        throw new IllegalArgumentException("Not an ingested word: '" + word + "'");
      }
      sorted.add(word);
    }
    this.words = Set.copyOf(sorted);

    Map<String, List<String>> index = new HashMap<>();
    for (String word : this.words) {
      index.computeIfAbsent(Signature.of(word), k -> new ArrayList<>()).add(word);
    }
    Map<String, List<String>> frozen = HashMap.newHashMap(index.size());
    index.forEach((signature, matches) -> frozen.put(signature, List.copyOf(matches)));
    this.bySignature = Map.copyOf(frozen);
  }

  public boolean contains(String word) {
    return words.contains(word.toLowerCase(Locale.ROOT));
  }

  /** Words whose signature is exactly {@code signature}, empty if none. */
  public List<String> wordsWithSignature(String signature) {
    return bySignature.getOrDefault(signature, List.of());
  }

  public Set<String> words() {
    return words;
  }

  public Set<String> signatures() {
    return bySignature.keySet();
  }

  public int size() {
    return words.size();
  }
}
