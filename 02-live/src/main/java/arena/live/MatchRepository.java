package arena.live;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface MatchRepository extends JpaRepository<Match, UUID> {
    List<Match> findByModeAndStatusAndDeadlineLessThanEqual(Match.Mode mode, Match.Status status, long now);
    List<Match> findByModeAndStatus(Match.Mode mode, Match.Status status);
    List<Match> findByModeOrderByCreatedAtDesc(Match.Mode mode, Limit limit);
    List<Match> findByOrderByCreatedAtDesc(Limit limit);

    @Query("""
            select m from Match m where m.mode = :mode and m.status = :status
                and (m.whiteName = :username or m.blackName = :username) order by m.createdAt desc
            """)
    List<Match> forPlayer(Match.Mode mode, Match.Status status, String username, Limit limit);

    @Query("""
            select m from Match m where m.whiteName = :username or m.blackName = :username order by m.createdAt desc
            """)
    List<Match> history(String username, Limit limit);
}
