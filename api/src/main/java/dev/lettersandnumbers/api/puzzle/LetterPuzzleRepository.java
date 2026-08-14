package dev.lettersandnumbers.api.puzzle;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LetterPuzzleRepository extends JpaRepository<LetterPuzzle, Long> {

  Optional<LetterPuzzle> findByPuzzleDate(LocalDate puzzleDate);
}
