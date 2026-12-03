package arena.engine;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import arena.live.GameView;
import arena.live.Match;

final class Pgn {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC);

    static String render(GameView game) {
        String result = game.result() == null ? "*" : game.result().pgn;
        var text = new StringBuilder();
        tag(text, "Event", game.mode() == Match.Mode.RATED ? "Chess Arena rated game" : "Chess Arena practice");
        tag(text, "Site", "Chess Arena");
        tag(text, "Date", DATE.format(game.createdAt()));
        tag(text, "Round", "-");
        tag(text, "White", game.white());
        tag(text, "Black", game.black());
        tag(text, "Result", result);
        if (game.whiteRating() != null) tag(text, "WhiteElo", game.whiteRating().toString());
        if (game.blackRating() != null) tag(text, "BlackElo", game.blackRating().toString());
        if (game.timeControl() != null) {
            String[] clock = game.timeControl().split("\\+");
            tag(text, "TimeControl", (Integer.parseInt(clock[0]) * 60) + "+" + clock[1]);
        }
        text.append('\n');

        StringBuilder line = new StringBuilder();
        for (var move : game.moves()) {
            if (move.ply() % 2 == 1) append(text, line, ((move.ply() + 1) / 2) + ".");
            append(text, line, move.san());
        }
        append(text, line, result);
        return text.append(line).append('\n').toString();
    }

    private static void tag(StringBuilder pgn, String name, String value) {
        pgn.append('[').append(name).append(" \"")
                .append(value.replace("\\", "\\\\").replace("\"", "\\\""))
                .append("\"]\n");
    }

    private static void append(StringBuilder pgn, StringBuilder line, String token) {
        if (line.length() + token.length() + 1 > 78) {
            pgn.append(line).append('\n');
            line.setLength(0);
        }
        if (!line.isEmpty()) line.append(' ');
        line.append(token);
    }

    private Pgn() {}
}
