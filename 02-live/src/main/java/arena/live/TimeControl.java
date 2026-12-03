package arena.live;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record TimeControl(String id, String label, int seconds, int incrementSeconds) {
    public static final List<TimeControl> OPTIONS = List.of(
            new TimeControl("1+0", "Bullet", 60, 0),
            new TimeControl("3+2", "Blitz", 180, 2),
            new TimeControl("5+0", "Blitz", 300, 0),
            new TimeControl("10+5", "Rapid", 600, 5)
    );

    static TimeControl require(String id) {
        return OPTIONS.stream().filter(control -> control.id.equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an available time control."));
    }
}
