package dev.lettersandnumbers.api.play;

import dev.lettersandnumbers.api.player.Player;
import dev.lettersandnumbers.api.puzzle.NumberPuzzle;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NumberPlayRepository extends JpaRepository<NumberPlay, Long> {

  Optional<NumberPlay> findByPlayerAndNumberPuzzle(Player player, NumberPuzzle numberPuzzle);
}
