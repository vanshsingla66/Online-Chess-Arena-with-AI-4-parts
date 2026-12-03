package arena.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import arena.live.GameView;
import arena.live.LiveGames;
import arena.live.Match;
import com.github.bhlangonijr.chesslib.Board;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class EngineJobs {
    private static final Logger LOG = LoggerFactory.getLogger(EngineJobs.class);
    private static final List<Analysis.Status> PENDING = List.of(Analysis.Status.QUEUED, Analysis.Status.RUNNING);

    private final Stockfish stockfish;
    private final LiveGames games;
    private final AnalysisRepository analyses;
    private final Set<UUID> engineJobs = ConcurrentHashMap.newKeySet();
    private final Set<UUID> reviewJobs = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<LiveGames.EngineTurn, Long> retryAt = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor practice = pool("practice-", 2, 16);
    private final ThreadPoolExecutor review = pool("review-", 1, 4);

    EngineJobs(Stockfish stockfish, LiveGames games, AnalysisRepository analyses) {
        this.stockfish = stockfish;
        this.games = games;
        this.analyses = analyses;
    }

    private static ThreadPoolExecutor pool(String name, int threads, int pending) {
        return new ThreadPoolExecutor(threads, threads, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(pending),
                Thread.ofVirtual().name(name, 0).factory());
    }

    @Scheduled(fixedDelay = 350)
    void practiceTurns() {
        long now = System.currentTimeMillis();
        var turns = games.engineTurns();
        retryAt.keySet().retainAll(Set.copyOf(turns));
        for (LiveGames.EngineTurn turn : turns) {
            if (retryAt.getOrDefault(turn, 0L) <= now) dispatch(practice, engineJobs, turn.id(), () -> play(turn));
        }
    }

    private void play(LiveGames.EngineTurn turn) {
        var strength = PracticeLevel.require(turn.level());
        try (var worker = stockfish.open(strength.skill())) {
            var answer = worker.search(turn.fen(), strength.depth(), strength.moveMillis());
            games.engineMove(turn.id(), answer.uci(), turn.ply());
            retryAt.remove(turn);
        } catch (ResponseStatusException finishedOrStale) {
            if (finishedOrStale.getStatusCode().value() == 422) failedPractice(turn, finishedOrStale);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            failedPractice(turn, failure);
        }
    }

    private void failedPractice(LiveGames.EngineTurn turn, Exception failure) {
        stockfish.recheckAvailability();
        LOG.warn("Stockfish could not play game {}: {}", turn.id(), failure.getMessage());
        if (retryAt.putIfAbsent(turn, System.currentTimeMillis() + 1000) != null) {
            games.engineUnavailable(turn);
            retryAt.remove(turn);
        }
    }

    Analysis.View status(UUID id) {
        GameView game = requireFinished(id);
        return analyses.findById(id).map(analysis -> view(analysis, game))
                .orElse(new Analysis.View("NOT_REQUESTED", List.of(), null));
    }

    synchronized Analysis.View queue(UUID id) {
        GameView game = requireFinished(id);
        Analysis result = analyses.findById(id).orElse(new Analysis(id));
        if (result.status() == null || result.status() == Analysis.Status.FAILED) {
            requireEngine();
            result.queued();
            result = analyses.save(result);
        }
        return view(result, game);
    }

    @Scheduled(fixedDelay = 900)
    void reviewQueue() {
        for (Analysis analysis : analyses.findByStatusIn(PENDING, Limit.of(6))) {
            UUID id = analysis.id();
            dispatch(review, reviewJobs, id, () -> evaluate(id));
        }
    }

    private void evaluate(UUID id) {
        var analysis = analyses.findById(id).orElseThrow();
        analysis.running();
        analyses.save(analysis);

        try (var worker = stockfish.open(20)) {
            GameView game = games.game(id);
            var scores = new ArrayList<Analysis.Score>();
            scores.add(score(worker, 0, new Board().getFen()));
            for (var move : game.moves()) {
                boolean checkmate = game.reason() == Match.Reason.CHECKMATE && move.ply() == game.moves().size();
                scores.add(checkmate ? new Analysis.Score(move.ply(), null, 0) : score(worker, move.ply(), move.fen()));
            }
            analysis.finish(scores);
            analyses.save(analysis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            // RUNNING rows are picked up on startup.
        } catch (Exception failure) {
            stockfish.recheckAvailability();
            LOG.warn("Analysis failed for {}: {}", id, failure.getMessage());
            analysis.fail("Stockfish could not finish this analysis. Try again.");
            analyses.save(analysis);
        }
    }

    private Analysis.Score score(Stockfish.Worker worker, int ply, String fen) throws Exception {
        var search = worker.search(fen, 9, 160);
        Integer centipawns = search.centipawns();
        if (centipawns == null && search.mate() == null) centipawns = 0;
        return new Analysis.Score(ply, centipawns, search.mate());
    }

    private Analysis.View view(Analysis analysis, GameView game) {
        Analysis.View result = analysis.view();
        if (analysis.status() != Analysis.Status.COMPLETE || game.reason() != Match.Reason.CHECKMATE
                || result.scores().isEmpty()) return result;

        // Normalize cached reviews produced before checkmated positions had a zero mate score.
        var scores = new ArrayList<>(result.scores());
        var last = scores.getLast();
        scores.set(scores.size() - 1, new Analysis.Score(last.ply(), null, 0));
        return new Analysis.View(result.status(), scores, result.error());
    }

    private void dispatch(ThreadPoolExecutor pool, Set<UUID> pending, UUID id, Runnable job) {
        if (!pending.add(id)) return;
        try {
            pool.execute(() -> {
                try {
                    job.run();
                } finally {
                    pending.remove(id);
                }
            });
        } catch (RejectedExecutionException busy) {
            pending.remove(id);
        }
    }

    void requireEngine() {
        if (!stockfish.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Stockfish is unavailable on the server.");
        }
    }

    private GameView requireFinished(UUID id) {
        GameView game = games.game(id);
        if (game.status() != Match.Status.FINISHED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Analysis is available after the game ends.");
        }
        return game;
    }

    @PreDestroy
    void stop() {
        practice.shutdownNow();
        review.shutdownNow();
    }
}
