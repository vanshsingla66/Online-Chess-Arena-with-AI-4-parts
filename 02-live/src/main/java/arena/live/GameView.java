package arena.live;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.github.bhlangonijr.chesslib.Side;

public record GameView(UUID id, Match.Mode mode, Match.Status status, String white, String black,
                       Integer whiteRating, Integer blackRating, String timeControl, Integer engineLevel,
                       String fen, Side turn, ClockState.View clock, List<Move.View> moves, List<String> legalMoves,
                       boolean check, long revision, Instant createdAt, Instant endedAt, Match.Result result,
                       Match.Reason reason, Integer whiteDelta, String drawOfferedBy) {}
