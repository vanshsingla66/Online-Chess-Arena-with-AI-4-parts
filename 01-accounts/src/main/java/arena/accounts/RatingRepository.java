package arena.accounts;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RatingRepository extends JpaRepository<RatingHistory, UUID> {
    List<RatingHistory> findTop20ByUsernameOrderByRecordedAtDesc(String username);
    boolean existsByMatchId(UUID matchId);
}
