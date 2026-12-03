package arena.accounts;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"matchId", "username"}))
public class RatingHistory {
    @Id
    private UUID id;
    private UUID matchId;
    private String username;
    private int beforeRating;
    private int afterRating;
    private Instant recordedAt;

    protected RatingHistory() {}

    RatingHistory(UUID matchId, Player player, int delta, Instant now) {
        id = UUID.randomUUID();
        this.matchId = matchId;
        username = player.getUsername();
        beforeRating = player.getRating();
        afterRating = beforeRating + delta;
        recordedAt = now;
    }

    public UUID getMatchId() { return matchId; }
    public int getBeforeRating() { return beforeRating; }
    public int getAfterRating() { return afterRating; }
    public Instant getRecordedAt() { return recordedAt; }
}
