package arena.live;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "game_move")
public class Move {
    @Id
    private UUID id;
    private String uci;
    private String san;
    @Column(length = 100)
    private String fen;
    private long playedAt;

    public record View(int ply, String uci, String san, String fen, long playedAt) {}

    protected Move() {}

    Move(String uci, String san, String fen, long playedAt) {
        id = UUID.randomUUID();
        this.uci = uci;
        this.san = san;
        this.fen = fen;
        this.playedAt = playedAt;
    }

    String uci() { return uci; }

    View view(int ply) { return new View(ply, uci, san, fen, playedAt); }
}
