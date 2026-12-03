package arena.live;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class LiveApi {
    record QueueRequest(String timeControl) {}

    private final Matchmaking matchmaking;
    private final LiveGames games;

    LiveApi(Matchmaking matchmaking, LiveGames games) {
        this.matchmaking = matchmaking;
        this.games = games;
    }

    @GetMapping("/time-controls")
    List<TimeControl> timeControls() { return TimeControl.OPTIONS; }

    @PostMapping("/matchmaking")
    Matchmaking.State join(Principal identity, @RequestBody QueueRequest input) {
        return matchmaking.join(identity.getName(), input.timeControl());
    }

    @GetMapping("/matchmaking")
    Matchmaking.State queue(Principal identity) { return matchmaking.status(identity.getName()); }

    @DeleteMapping("/matchmaking")
    Matchmaking.State leave(Principal identity) { return matchmaking.leave(identity.getName()); }

    @GetMapping("/games")
    List<GameListing> games() { return games.listings(); }

    @GetMapping("/games/{id}")
    GameView game(@PathVariable UUID id) { return games.game(id); }

    @GetMapping("/my-games")
    List<GameListing> history(Principal identity) { return games.history(identity.getName()); }

    @PostMapping("/games/{id}/move")
    GameView move(@PathVariable UUID id, @RequestBody LiveGames.MoveRequest input, Principal identity) {
        return games.move(id, identity.getName(), input);
    }

    @PostMapping("/games/{id}/resign")
    GameView resign(@PathVariable UUID id, Principal identity) { return games.resign(id, identity.getName()); }

    @PostMapping("/games/{id}/draw")
    GameView draw(@PathVariable UUID id, @RequestBody LiveGames.DrawRequest input, Principal identity) {
        return games.draw(id, identity.getName(), input);
    }

    @GetMapping("/admin/games")
    List<GameListing> adminGames() { return games.allListings(); }

    @PostMapping("/admin/games/{id}/abort")
    GameView abort(@PathVariable UUID id) { return games.abort(id); }
}
