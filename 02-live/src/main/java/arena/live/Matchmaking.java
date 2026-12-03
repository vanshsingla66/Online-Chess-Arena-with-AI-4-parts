package arena.live;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import arena.accounts.Accounts;
import arena.accounts.PlayerSignedOut;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
class Matchmaking {
    record State(String status, UUID gameId, String timeControl) {}
    private record Ticket(Accounts.Profile player, TimeControl control, long queuedAt, long lastSeen) {
        int range(long now) { return (int) Math.min(800, 100 + 50 * ((now - queuedAt) / 10_000)); }
        Ticket seen(long now) { return new Ticket(player, control, queuedAt, now); }
    }

    private final Map<String, Ticket> queue = new LinkedHashMap<>();
    private final Accounts accounts;
    private final LiveGames games;
    private final Clock clock;

    Matchmaking(Accounts accounts, LiveGames games, Clock clock) {
        this.accounts = accounts;
        this.games = games;
        this.clock = clock;
    }

    synchronized State join(String name, String controlId) {
        TimeControl control = TimeControl.require(controlId);
        UUID active = games.activeRated(name);
        if (active != null) return new State("MATCHED", active, null);
        long now = clock.millis();
        prune(now);
        Ticket ticket = queue.get(name);
        if (ticket == null || !ticket.control.equals(control)) {
            ticket = new Ticket(accounts.profile(name), control, now, now);
        }
        return tryPair(name, ticket.seen(now), now);
    }

    synchronized State status(String name) {
        UUID active = games.activeRated(name);
        if (active != null) return new State("MATCHED", active, null);
        long now = clock.millis();
        prune(now);
        Ticket ticket = queue.get(name);
        return ticket == null ? new State("IDLE", null, null) : tryPair(name, ticket.seen(now), now);
    }

    synchronized State leave(String name) {
        queue.remove(name);
        UUID active = games.activeRated(name);
        return active == null ? new State("IDLE", null, null) : new State("MATCHED", active, null);
    }

    @EventListener
    synchronized void signedOut(PlayerSignedOut event) {
        queue.remove(event.username());
    }

    private State tryPair(String name, Ticket ticket, long now) {
        Iterator<Map.Entry<String, Ticket>> waiting = queue.entrySet().iterator();
        while (waiting.hasNext()) {
            var entry = waiting.next();
            Ticket opponent = entry.getValue();
            if (entry.getKey().equals(name) || !opponent.control.equals(ticket.control)) continue;
            int gap = Math.abs(ticket.player.rating() - opponent.player.rating());
            if (gap > Math.min(opponent.range(now), ticket.range(now))) continue;

            boolean opponentIsWhite = java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
            var white = opponentIsWhite ? opponent.player : ticket.player;
            var black = opponentIsWhite ? ticket.player : opponent.player;
            GameView game = games.startRated(white, black, ticket.control);
            waiting.remove();
            queue.remove(name);
            return new State("MATCHED", game.id(), ticket.control.id());
        }
        queue.put(name, ticket);
        return new State("QUEUED", null, ticket.control.id());
    }

    private void prune(long now) {
        queue.values().removeIf(ticket -> now - ticket.lastSeen > 45_000);
    }
}
