package dev.lettersandnumbers.api.puzzle;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NumberPuzzleRepository extends JpaRepository<NumberPuzzle, Long> {

  Optional<NumberPuzzle> findByPuzzleDate(LocalDate puzzleDate);
}
