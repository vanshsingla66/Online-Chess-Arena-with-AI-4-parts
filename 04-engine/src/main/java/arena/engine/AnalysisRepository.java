package arena.engine;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface AnalysisRepository extends JpaRepository<Analysis, UUID> {
    List<Analysis> findByStatusIn(Collection<Analysis.Status> statuses, Limit limit);
}
