package arena.live;

import java.util.List;
import java.util.Locale;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.MoveList;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ChessRules {
    static final String START_FEN = new Board().getFen();
    private static final long LIGHT_SQUARES = 0x55AA55AA55AA55AAL;

    static Board position(String fen) {
        Board board = new Board();
        board.loadFromFen(fen);
        return board;
    }

    static Board replay(List<Move> moves) {
        Board board = new Board();
        for (Move move : moves) {
            board.doMove(new com.github.bhlangonijr.chesslib.move.Move(move.uci(), board.getSideToMove()));
        }
        return board;
    }

    static List<String> legalMoves(Board board) {
        return board.legalMoves().stream().map(ChessRules::uci).toList();
    }

    static com.github.bhlangonijr.chesslib.move.Move requireMove(Board board, String notation) {
        return board.legalMoves().stream().filter(move -> uci(move).equals(notation)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "That move is illegal."));
    }

    static String san(Board before, com.github.bhlangonijr.chesslib.move.Move move) {
        MoveList ply = new MoveList(before.getFen());
        ply.add(move);
        return ply.toSanArray()[0];
    }

    static String uci(com.github.bhlangonijr.chesslib.move.Move move) {
        return move.toString().toLowerCase(Locale.ROOT);
    }

    static boolean claimable(Board board) {
        return board.isRepetition(3) || board.getHalfMoveCounter() >= 100;
    }

    static boolean canMate(Board board, Side winner) {
        if (!matingMaterial(board, winner)) return false;
        // A forced reply can remove the last mating material even while it is still on the board.
        for (var move : board.legalMoves()) {
            board.doMove(move);
            try {
                if (board.legalMoves().isEmpty()) {
                    if (board.isKingAttacked() && board.getSideToMove() != winner) return true;
                } else if (matingMaterial(board, winner)) {
                    return true;
                }
            } finally {
                board.undoMove();
            }
        }
        return false;
    }

    static boolean matingMaterial(Board board, Side winner) {
        long pawns = pieces(board, winner, PieceType.PAWN);
        long rooks = pieces(board, winner, PieceType.ROOK);
        long queens = pieces(board, winner, PieceType.QUEEN);
        if ((pawns | rooks | queens) != 0) return true;

        Side opponent = winner.flip();
        long knights = pieces(board, winner, PieceType.KNIGHT);
        if (knights != 0) {
            // A lone knight needs an opposing piece capable of blocking a flight square.
            long helpers = board.getBitboard(opponent)
                    & ~(pieces(board, opponent, PieceType.KING) | pieces(board, opponent, PieceType.QUEEN));
            return Long.bitCount(board.getBitboard(winner)) > 2 || helpers != 0;
        }

        long bishops = pieces(board, winner, PieceType.BISHOP);
        if (bishops == 0) return false;
        long allBishops = bishops | pieces(board, opponent, PieceType.BISHOP);
        boolean oppositeColors = (allBishops & LIGHT_SQUARES) != 0 && (allBishops & ~LIGHT_SQUARES) != 0;
        return oppositeColors || (pieces(board, opponent, PieceType.PAWN) | pieces(board, opponent, PieceType.KNIGHT)) != 0;
    }

    private static long pieces(Board board, Side side, PieceType type) {
        return board.getBitboard(Piece.make(side, type));
    }

    private ChessRules() {}
}
