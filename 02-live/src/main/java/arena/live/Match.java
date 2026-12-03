package arena.live;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.github.bhlangonijr.chesslib.Side;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "arena_match", indexes = {
        @Index(columnList = "mode,status,deadline"), @Index(columnList = "createdAt")
})
public class Match {
    public enum Mode { RATED, PRACTICE }
    public enum Status { ACTIVE, FINISHED }
    public enum Result {
        WHITE_WIN("1-0", 1), BLACK_WIN("0-1", 0), DRAW("1/2-1/2", .5), ABORTED("*", 0);

        public final String pgn;
        public final double whiteScore;

        Result(String pgn, double whiteScore) {
            this.pgn = pgn;
            this.whiteScore = whiteScore;
        }

        static Result win(Side winner) { return winner == Side.WHITE ? WHITE_WIN : BLACK_WIN; }
    }
    public enum Reason {
        CHECKMATE, STALEMATE, INSUFFICIENT_MATERIAL, REPETITION, MOVE_LIMIT,
        TIMEOUT, TIMEOUT_DRAW, RESIGNED, DRAW_AGREED, ADMIN_ABORTED, ENGINE_UNAVAILABLE
    }
    public static final String ENGINE = "Stockfish";

    @Id UUID id;
    @Version long version;
    @Enumerated(EnumType.STRING) Mode mode;
    @Enumerated(EnumType.STRING) Status status;
    String whiteName;
    String blackName;
    Integer whiteRating;
    Integer blackRating;
    String controlId;
    Integer engineLevel;
    @Column(length = 100) String fen;
    @Enumerated(EnumType.STRING) Side turn;
    @Embedded ClockState clock;
    Long deadline;
    long createdAt;
    Long endedAt;
    @Enumerated(EnumType.STRING) Result result;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    Reason reason;
    Integer whiteDelta;
    String drawOfferedBy;
    long revision;
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "game_id")
    @OrderColumn(name = "move_order")
    List<Move> moves = new ArrayList<>();

    protected Match() {}

    private Match(Mode mode, String white, String black, long now) {
        id = UUID.randomUUID();
        this.mode = mode;
        status = Status.ACTIVE;
        whiteName = white;
        blackName = black;
        fen = ChessRules.START_FEN;
        turn = Side.WHITE;
        createdAt = now;
    }

    static Match rated(String white, int whiteRating, String black, int blackRating, TimeControl control, long now) {
        Match match = new Match(Mode.RATED, white, black, now);
        match.whiteRating = whiteRating;
        match.blackRating = blackRating;
        match.controlId = control.id();
        match.clock = new ClockState(control, now);
        match.deadline = match.clock.deadline(Side.WHITE);
        return match;
    }

    static Match practice(String player, int level, Side human, long now) {
        Match match = new Match(Mode.PRACTICE, human == Side.WHITE ? player : ENGINE,
                human == Side.BLACK ? player : ENGINE, now);
        match.engineLevel = level;
        return match;
    }

    boolean active() { return status == Status.ACTIVE; }

    String player(Side side) { return side == Side.WHITE ? whiteName : blackName; }

    Side side(String name) {
        if (whiteName.equals(name)) return Side.WHITE;
        if (blackName.equals(name)) return Side.BLACK;
        return null;
    }

    void finish(Result outcome, Reason ending, long now) {
        if (clock != null) clock.stop(turn, now);
        status = Status.FINISHED;
        deadline = null;
        result = outcome;
        reason = ending;
        endedAt = now;
        drawOfferedBy = null;
        revision++;
    }

    GameView view(long now) {
        List<Move.View> history = new ArrayList<>();
        for (int i = 0; i < moves.size(); i++) history.add(moves.get(i).view(i + 1));
        var position = ChessRules.position(fen);
        List<String> legal = active() ? ChessRules.legalMoves(position) : List.of();
        return new GameView(id, mode, status, whiteName, blackName, whiteRating, blackRating, controlId, engineLevel,
                fen, turn, clock == null ? null : clock.view(turn, now, active()), history, legal,
                position.isKingAttacked(), revision, Instant.ofEpochMilli(createdAt),
                endedAt == null ? null : Instant.ofEpochMilli(endedAt), result, reason, whiteDelta, drawOfferedBy);
    }

    GameListing listing() {
        return new GameListing(id, mode, status, whiteName, blackName, whiteRating, blackRating,
                controlId, result, reason, Instant.ofEpochMilli(createdAt));
    }
}
