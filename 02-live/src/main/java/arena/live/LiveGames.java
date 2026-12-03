package arena.live;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import arena.accounts.Accounts;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Side;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LiveGames {
    public record MoveRequest(String uci, Integer expectedPly) {}
    public record DrawRequest(String action, String uci) {}
    public record EngineTurn(UUID id, int level, String fen, int ply) {}
    private record Update(GameView game, boolean changed, boolean expired) {}

    private final MatchRepository matches;
    private final Accounts accounts;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final SimpMessagingTemplate events;

    LiveGames(MatchRepository matches, Accounts accounts, Clock clock, TransactionTemplate transactions,
            SimpMessagingTemplate events) {
        this.matches = matches;
        this.accounts = accounts;
        this.clock = clock;
        this.transactions = transactions;
        this.events = events;
    }

    synchronized GameView startRated(Accounts.Profile white, Accounts.Profile black, TimeControl control) {
        return transactions.execute(tx -> {
            long now = clock.millis();
            return matches.save(Match.rated(white.username(), white.rating(), black.username(), black.rating(), control, now)).view(now);
        });
    }

    public synchronized GameView startPractice(String player, int level, Side human) {
        return transactions.execute(tx -> {
            long now = clock.millis();
            return matches.forPlayer(Match.Mode.PRACTICE, Match.Status.ACTIVE, player, Limit.unlimited()).stream()
                    .filter(match -> match.engineLevel == level && match.side(player) == human)
                    .findFirst().orElseGet(() -> matches.save(Match.practice(player, level, human, now))).view(now);
        });
    }

    synchronized UUID activeRated(String name) {
        return transactions.execute(tx -> matches.forPlayer(Match.Mode.RATED, Match.Status.ACTIVE, name, Limit.of(1))
                .stream().map(match -> match.id).findFirst().orElse(null));
    }

    public synchronized GameView game(UUID id) {
        Update update = transactions.execute(tx -> {
            var match = require(id);
            long now = clock.millis();
            boolean expired = expire(match, now);
            return new Update(match.view(now), expired, expired);
        });
        return publish(update);
    }

    public synchronized GameView move(UUID id, String name, MoveRequest input) {
        return play(id, name, input, false);
    }

    public synchronized GameView engineMove(UUID id, String uci, int expectedPly) {
        return play(id, Match.ENGINE, new MoveRequest(uci, expectedPly), true);
    }

    public synchronized void engineUnavailable(EngineTurn turn) {
        Update update = transactions.execute(tx -> {
            Match match = require(turn.id());
            if (!match.active() || match.mode != Match.Mode.PRACTICE || match.moves.size() != turn.ply()
                    || !Match.ENGINE.equals(match.player(match.turn))) return null;
            long now = clock.millis();
            finish(match, Match.Result.ABORTED, Match.Reason.ENGINE_UNAVAILABLE, now);
            return new Update(match.view(now), true, false);
        });
        if (update != null) publish(update);
    }

    private GameView play(UUID id, String name, MoveRequest input, boolean engine) {
        Update update = transactions.execute(tx -> {
            Match match = require(id);
            long now = clock.millis();
            Side side = participant(match, name);
            if (engine && match.mode != Match.Mode.PRACTICE) throw forbidden();
            if (expire(match, now)) return new Update(match.view(now), true, true);
            ensureActive(match);

            if (match.turn != side) throw conflict("It is the other side’s turn.");
            if (input.expectedPly == null || input.expectedPly != match.moves.size()) {
                throw conflict("The position has changed. Refresh before moving.");
            }

            Board board = ChessRules.replay(match.moves);
            var legal = ChessRules.requireMove(board, input.uci);
            String san = ChessRules.san(board, legal);
            board.doMove(legal);
            match.fen = board.getFen();
            match.turn = board.getSideToMove();
            if (match.clock != null) {
                int increment = TimeControl.require(match.controlId).incrementSeconds();
                match.clock.switchTurn(side, now, increment * 1000L);
                match.deadline = match.clock.deadline(match.turn);
            }
            if (match.drawOfferedBy != null && !match.drawOfferedBy.equals(name)) match.drawOfferedBy = null;

            match.moves.add(new Move(ChessRules.uci(legal), san, match.fen, now));
            match.revision++;
            settleBoard(match, board, now);
            return new Update(match.view(now), true, false);
        });
        return confirm(update);
    }

    synchronized GameView resign(UUID id, String name) {
        return change(id, name, (match, side, now) -> finish(match, Match.Result.win(side.flip()), Match.Reason.RESIGNED, now));
    }

    synchronized GameView draw(UUID id, String name, DrawRequest request) {
        return change(id, name, (match, side, now) -> {
            if (match.mode != Match.Mode.RATED) throw conflict("Draw requests are available in rated games.");
            if (request.action == null) throw invalidDraw();
            switch (request.action) {
                case "offer" -> {
                    if (match.drawOfferedBy != null) throw conflict("A draw offer is already pending.");
                    match.drawOfferedBy = name;
                }
                case "accept" -> {
                    requireOpponentOffer(match, name);
                    finish(match, Match.Result.DRAW, Match.Reason.DRAW_AGREED, now);
                }
                case "decline" -> {
                    requireOpponentOffer(match, name);
                    match.drawOfferedBy = null;
                }
                case "claim" -> {
                    if (match.turn != side) throw conflict("Draw claims must be made on your turn.");
                    Board board = ChessRules.replay(match.moves);
                    if (request.uci != null) board.doMove(ChessRules.requireMove(board, request.uci));
                    if (!ChessRules.claimable(board)) throw conflict("This position does not qualify for a draw claim.");
                    Match.Reason reason = board.isRepetition(3) ? Match.Reason.REPETITION : Match.Reason.MOVE_LIMIT;
                    finish(match, Match.Result.DRAW, reason, now);
                }
                default -> throw invalidDraw();
            }
            match.revision++;
        });
    }

    synchronized GameView abort(UUID id) {
        Update update = transactions.execute(tx -> {
            Match match = require(id);
            long now = clock.millis();
            if (expire(match, now)) return new Update(match.view(now), true, false);
            ensureActive(match);
            finish(match, Match.Result.ABORTED, Match.Reason.ADMIN_ABORTED, now);
            return new Update(match.view(now), true, false);
        });
        return publish(update);
    }

    private GameView change(UUID id, String name, ParticipantAction action) {
        Update update = transactions.execute(tx -> {
            Match match = require(id);
            long now = clock.millis();
            Side side = participant(match, name);
            if (expire(match, now)) return new Update(match.view(now), true, true);
            ensureActive(match);
            action.apply(match, side, now);
            return new Update(match.view(now), true, false);
        });
        return confirm(update);
    }

    @FunctionalInterface
    private interface ParticipantAction {
        void apply(Match match, Side side, long now);
    }

    @Scheduled(fixedDelay = 300)
    synchronized void tick() {
        List<UUID> expired = matches.findByModeAndStatusAndDeadlineLessThanEqual(
                Match.Mode.RATED, Match.Status.ACTIVE, clock.millis()).stream().map(match -> match.id).toList();
        for (UUID id : expired) game(id);
    }

    public synchronized List<EngineTurn> engineTurns() {
        return transactions.execute(tx -> matches.findByModeAndStatus(Match.Mode.PRACTICE, Match.Status.ACTIVE)
                .stream().filter(match -> Match.ENGINE.equals(match.player(match.turn)))
                .map(match -> new EngineTurn(match.id, match.engineLevel, match.fen, match.moves.size())).toList());
    }

    synchronized List<GameListing> listings() {
        return matches.findByModeOrderByCreatedAtDesc(Match.Mode.RATED, Limit.of(32)).stream().map(Match::listing).toList();
    }

    synchronized List<GameListing> allListings() {
        return matches.findByOrderByCreatedAtDesc(Limit.of(100)).stream().map(Match::listing).toList();
    }

    synchronized List<GameListing> history(String username) {
        return matches.history(username, Limit.of(50)).stream().map(Match::listing).toList();
    }

    private void settleBoard(Match match, Board board, long now) {
        if (board.isMated()) finish(match, Match.Result.win(match.turn.flip()), Match.Reason.CHECKMATE, now);
        else if (board.isStaleMate()) finish(match, Match.Result.DRAW, Match.Reason.STALEMATE, now);
        else if (!ChessRules.canMate(board, Side.WHITE) && !ChessRules.canMate(board, Side.BLACK))
            finish(match, Match.Result.DRAW, Match.Reason.INSUFFICIENT_MATERIAL, now);
        else if (board.isRepetition(5)) finish(match, Match.Result.DRAW, Match.Reason.REPETITION, now);
        else if (board.getHalfMoveCounter() >= 150) finish(match, Match.Result.DRAW, Match.Reason.MOVE_LIMIT, now);
    }

    private boolean expire(Match match, long now) {
        if (!match.active() || match.deadline == null || now < match.deadline) return false;
        Board board = ChessRules.position(match.fen);
        Side winner = match.turn.flip();
        if (ChessRules.canMate(board, winner)) {
            finish(match, Match.Result.win(winner), Match.Reason.TIMEOUT, match.deadline);
        } else {
            finish(match, Match.Result.DRAW, Match.Reason.TIMEOUT_DRAW, match.deadline);
        }
        return true;
    }

    private void finish(Match match, Match.Result result, Match.Reason reason, long now) {
        match.finish(result, reason, now);
        if (match.mode == Match.Mode.RATED && result != Match.Result.ABORTED) {
            match.whiteDelta = accounts.recordResult(match.id, match.whiteName, match.blackName, result.whiteScore, Instant.ofEpochMilli(now));
        }
    }

    private GameView publish(Update update) {
        if (update.changed) events.convertAndSend("/topic/games/" + update.game.id(), update.game);
        return update.game;
    }

    private GameView confirm(Update update) {
        GameView view = publish(update);
        if (update.expired) throw conflict("The clock expired before this action reached the server.");
        return view;
    }

    private Match require(UUID id) {
        return matches.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Game not found."));
    }

    private static Side participant(Match match, String name) {
        Side side = match.side(name);
        if (side == null) throw forbidden();
        return side;
    }

    private static void ensureActive(Match match) {
        if (!match.active()) throw conflict("This game has already finished.");
    }

    private static void requireOpponentOffer(Match match, String name) {
        if (match.drawOfferedBy == null || match.drawOfferedBy.equals(name)) throw conflict("There is no opponent draw offer.");
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the players in this game can do that.");
    }

    private static ResponseStatusException invalidDraw() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose offer, accept, decline, or claim.");
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
