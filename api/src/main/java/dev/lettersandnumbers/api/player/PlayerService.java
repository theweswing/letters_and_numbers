package dev.lettersandnumbers.api.player;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlayerService {

  private final PlayerRepository repository;
  private final Clock clock;

  public PlayerService(PlayerRepository repository, Clock clock) {
    this.repository = repository;
    this.clock = clock;
  }

  @Transactional
  public Player mint() {
    return repository.save(new Player(clock.instant()));
  }

  public boolean exists(UUID playerId) {
    return repository.existsById(playerId);
  }

  @Transactional(readOnly = true)
  public Optional<Player> find(UUID playerId) {
    return repository.findById(playerId);
  }

  @Transactional
  public void touch(UUID playerId) {
    repository.findById(playerId).ifPresent(player -> player.touch(clock.instant()));
  }
}
