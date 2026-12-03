package arena.live;

import org.junit.jupiter.api.Test;
import com.github.bhlangonijr.chesslib.Side;

import static org.assertj.core.api.Assertions.assertThat;

class ChessRulesTest {
    @Test
    void supportsCastlingEnPassantAndAllPromotions() {
        var castle = ChessRules.position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        assertThat(ChessRules.legalMoves(castle)).contains("e1g1", "e1c1");
        assertThat(ChessRules.san(castle, ChessRules.requireMove(castle, "e1g1"))).isEqualTo("O-O");

        var enPassant = ChessRules.position("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1");
        assertThat(ChessRules.san(enPassant, ChessRules.requireMove(enPassant, "e5d6"))).isEqualTo("exd6");

        var promotion = ChessRules.position("4k3/P7/8/8/8/8/8/4K3 w - - 0 1");
        assertThat(ChessRules.legalMoves(promotion)).contains("a7a8q", "a7a8r", "a7a8b", "a7a8n");
    }

    @Test
    void distinguishesStalemateAndInsufficientCheckmateMaterial() {
        assertThat(ChessRules.position("7k/5K2/6Q1/8/8/8/8/8 b - - 0 1").isStaleMate()).isTrue();
        var position = ChessRules.position("7k/8/8/8/8/8/6NN/6K1 w - - 0 1");
        assertThat(ChessRules.matingMaterial(position, Side.BLACK)).isFalse();
        assertThat(ChessRules.matingMaterial(position, Side.WHITE)).isTrue();
    }

    @Test
    void keepsKnightVersusKnightAliveWhenMateIsLegal() {
        var board = ChessRules.position("k7/n1K5/8/3N4/8/8/8/8 w - - 0 2");
        String fen = board.getFen();
        assertThat(ChessRules.canMate(board, Side.WHITE)).isTrue();
        assertThat(board.getFen()).isEqualTo(fen);
        board.doMove(ChessRules.requireMove(board, "d5b6"));
        assertThat(board.isMated()).isTrue();
    }

    @Test
    void forcedCapturesCannotLeaveMatingMaterialForTheOtherSide() {
        var board = ChessRules.position("kr1n4/1B6/K7/8/8/8/8/8 b - - 0 1");
        assertThat(ChessRules.legalMoves(board)).containsExactlyInAnyOrder("b8b7", "d8b7");
        assertThat(ChessRules.matingMaterial(board, Side.WHITE)).isTrue();
        assertThat(ChessRules.canMate(board, Side.WHITE)).isFalse();
        assertThat(ChessRules.canMate(board, Side.BLACK)).isTrue();
    }
}
