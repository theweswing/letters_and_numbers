package dev.lettersandnumbers.api.play;

import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.puzzle.LetterPuzzle;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LetterPlayRepository extends JpaRepository<LetterPlay, Long> {

  Optional<LetterPlay> findByPlayerAndLetterPuzzle(Player player, LetterPuzzle letterPuzzle);
}
