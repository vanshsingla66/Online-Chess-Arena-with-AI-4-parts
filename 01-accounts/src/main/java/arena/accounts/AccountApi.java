package arena.accounts;

import java.security.Principal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AccountApi {
    record Registration(String username, String password, Player.Role role) {}
    record Session(Accounts.Profile player) {}
    record ProfileView(Accounts.Profile player, List<RatingHistory> ratings) {}

    private final Accounts accounts;

    AccountApi(Accounts accounts) { this.accounts = accounts; }

    @GetMapping("/csrf")
    CsrfToken csrf(CsrfToken token) { return token; }

    @GetMapping("/session")
    Session session(Principal identity) {
        return new Session(identity == null ? null : accounts.profile(identity.getName()));
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Accounts.Profile register(@RequestBody Registration request) {
        if (request.role() == Player.Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin accounts are configured on the server.");
        }
        var role = request.role() == null ? Player.Role.PLAYER : request.role();
        return accounts.register(request.username(), request.password(), role);
    }

    @GetMapping("/players")
    List<Accounts.Profile> leaderboard() { return accounts.leaderboard(); }

    @GetMapping("/players/{name}")
    ProfileView profile(@PathVariable String name) {
        return new ProfileView(accounts.profile(name), accounts.history(name));
    }
}
