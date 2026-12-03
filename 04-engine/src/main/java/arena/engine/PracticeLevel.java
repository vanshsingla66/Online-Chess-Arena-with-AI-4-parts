package arena.engine;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record PracticeLevel(int level, String name, int skill, int depth, int moveMillis) {
    static final List<PracticeLevel> ALL = List.of(
            new PracticeLevel(1, "Beginner", 0, 3, 120),
            new PracticeLevel(2, "Casual", 3, 4, 180),
            new PracticeLevel(3, "Club", 7, 6, 300),
            new PracticeLevel(4, "Challenger", 11, 8, 450),
            new PracticeLevel(5, "Expert", 15, 11, 800),
            new PracticeLevel(6, "Master", 20, 15, 1500)
    );

    static PracticeLevel require(int level) {
        return ALL.stream().filter(option -> option.level == level).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a practice level from 1 to 6."));
    }
}
