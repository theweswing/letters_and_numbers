package dev.lettersandnumbers.api.puzzle;

import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LetterSetRepository extends JpaRepository<LetterSet, Long> {

  /**
   * Every valid word for this set — the precomputed hash-lookup table (docs/05-PROTOTYPE-NOTES.md
   * §1), loaded once per submit rather than queried per word.
   */
  @Query(value = "select word from letter_set_word where letter_set_id = :id", nativeQuery = true)
  Set<String> findWordsBySetId(@Param("id") Long letterSetId);

  @Query(
      value = "select word from letter_set_word where letter_set_id = :id and length = :length",
      nativeQuery = true)
  List<String> findWordsBySetIdAndLength(
      @Param("id") Long letterSetId, @Param("length") int length);
}
