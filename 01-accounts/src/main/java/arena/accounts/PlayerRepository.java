package arena.accounts;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PlayerRepository extends JpaRepository<Player, String> {
    List<Player> findTop30ByRoleOrderByRatingDescUsernameAsc(Player.Role role);
}
