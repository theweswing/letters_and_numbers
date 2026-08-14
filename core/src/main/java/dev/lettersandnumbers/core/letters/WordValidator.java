package dev.lettersandnumbers.core.letters;

import java.util.Locale;
import java.util.Set;

/**
 * Validates a submitted word against one specific letter set's precomputed valid-word list — a hash
 * lookup, not a dictionary scan (docs/05-PROTOTYPE-NOTES.md §1). The caller (the {@code api}
 * module, from M2 onward) is responsible for loading the right set's words, typically from {@code
 * letter_set_word}; this type has no knowledge of which set it's validating for.
 */
public final class WordValidator {

  private final Set<String> validWords;

  public WordValidator(Set<String> validWordsForSet) {
    this.validWords = Set.copyOf(validWordsForSet);
  }

  public boolean isValid(String candidate) {
    return validWords.contains(candidate.toLowerCase(Locale.ROOT));
  }
}
