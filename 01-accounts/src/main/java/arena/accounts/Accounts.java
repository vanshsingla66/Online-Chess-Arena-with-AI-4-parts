package arena.accounts;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Accounts {
    private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9_]{2,19}");
    public record Profile(String username, Player.Role role, int rating, int wins, int losses, int draws) {
        static Profile from(Player player) {
            return new Profile(player.getUsername(), player.getRole(), player.getRating(),
                    player.getWins(), player.getLosses(), player.getDraws());
        }
    }

    private final PlayerRepository players;
    private final RatingRepository history;
    private final PasswordEncoder passwords;

    Accounts(PlayerRepository players, RatingRepository history, PasswordEncoder passwords) {
        this.players = players;
        this.history = history;
        this.passwords = passwords;
    }

    static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    Profile register(String name, String password, Player.Role role) {
        String username = normalize(name);
        if (!USERNAME.matcher(username).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use 3–20 letters, numbers, or underscores, starting with a letter.");
        }
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password with at least 8 characters and at most 72 UTF-8 bytes.");
        }

        if (players.existsById(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken.");
        }
        try {
            // Persist rather than merge so a concurrent duplicate cannot overwrite the first account.
            return Profile.from(players.saveAndFlush(new Player(username, passwords.encode(password), role)));
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken.");
        }
    }

    public Profile profile(String name) {
        return Profile.from(players.findById(normalize(name)).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Player not found.")));
    }

    public List<RatingHistory> history(String name) {
        return history.findTop20ByUsernameOrderByRecordedAtDesc(profile(name).username());
    }

    public List<Profile> leaderboard() {
        return players.findTop30ByRoleOrderByRatingDescUsernameAsc(Player.Role.PLAYER)
                .stream().map(Profile::from).toList();
    }

    @Transactional
    public int recordResult(UUID match, String whiteName, String blackName, double whiteScore, Instant now) {
        if (history.existsByMatchId(match)) return 0;

        Player white = players.findById(whiteName).orElseThrow();
        Player black = players.findById(blackName).orElseThrow();
        double expectation = 1 / (1 + Math.pow(10, (black.getRating() - white.getRating()) / 400.0));
        int delta = (int) Math.round(32 * (whiteScore - expectation));

        history.save(new RatingHistory(match, white, delta, now));
        history.save(new RatingHistory(match, black, -delta, now));
        white.record(delta, whiteScore);
        black.record(-delta, 1 - whiteScore);
        return delta;
    }
}
