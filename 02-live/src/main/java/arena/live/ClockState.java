package arena.live;

import com.github.bhlangonijr.chesslib.Side;
import jakarta.persistence.Embeddable;

@Embeddable
public class ClockState {
    private long whiteMillis;
    private long blackMillis;
    private long turnStartedAt;

    public record View(long whiteMillis, long blackMillis, long serverTime) {}

    protected ClockState() {}

    ClockState(TimeControl control, long now) {
        whiteMillis = blackMillis = control.seconds() * 1000L;
        turnStartedAt = now;
    }

    View view(Side turn, long now, boolean running) {
        long elapsed = running ? Math.max(0, now - turnStartedAt) : 0;
        long white = turn == Side.WHITE ? Math.max(0, whiteMillis - elapsed) : whiteMillis;
        long black = turn == Side.BLACK ? Math.max(0, blackMillis - elapsed) : blackMillis;
        return new View(white, black, now);
    }

    void stop(Side turn, long now) {
        View current = view(turn, now, true);
        whiteMillis = current.whiteMillis;
        blackMillis = current.blackMillis;
        turnStartedAt = now;
    }

    void switchTurn(Side previous, long now, long increment) {
        stop(previous, now);
        if (previous == Side.WHITE) whiteMillis += increment;
        else blackMillis += increment;
    }

    long deadline(Side turn) {
        return turnStartedAt + (turn == Side.WHITE ? whiteMillis : blackMillis);
    }
}
