package arena.engine;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import arena.live.GameView;
import arena.live.LiveGames;
import com.github.bhlangonijr.chesslib.Side;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class EngineApi {
    record Level(int number, String name) {}
    record Levels(boolean available, List<Level> levels) {}
    record PracticeRequest(int level, Side color) {}

    private final LiveGames games;
    private final Stockfish stockfish;
    private final EngineJobs jobs;

    EngineApi(LiveGames games, Stockfish stockfish, EngineJobs jobs) {
        this.games = games;
        this.stockfish = stockfish;
        this.jobs = jobs;
    }

    @GetMapping("/practice/levels")
    Levels levels() {
        return new Levels(stockfish.available(), PracticeLevel.ALL.stream()
                .map(option -> new Level(option.level(), option.name())).toList());
    }

    @PostMapping("/practice")
    GameView practice(@RequestBody PracticeRequest request, Principal player) {
        jobs.requireEngine();
        PracticeLevel level = PracticeLevel.require(request.level);
        return games.startPractice(player.getName(), level.level(), request.color == null ? Side.WHITE : request.color);
    }

    @GetMapping("/games/{id}/pgn")
    ResponseEntity<String> pgn(@PathVariable UUID id) {
        var game = games.game(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + ".pgn\"")
                .contentType(MediaType.parseMediaType("application/x-chess-pgn"))
                .body(Pgn.render(game));
    }

    @GetMapping("/games/{id}/analysis")
    Analysis.View analysis(@PathVariable UUID id) { return jobs.status(id); }

    @PostMapping("/games/{id}/analysis")
    ResponseEntity<Analysis.View> analyze(@PathVariable UUID id) { return ResponseEntity.accepted().body(jobs.queue(id)); }
}
