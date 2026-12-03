package arena.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.*;

@Entity
public class Analysis {
    enum Status { QUEUED, RUNNING, COMPLETE, FAILED }

    public record Score(int ply, Integer centipawns, Integer mate) {}
    public record View(String status, List<Score> scores, String error) {}

    @Id
    private UUID matchId;
    @Enumerated(EnumType.STRING)
    private Status status;
    @ElementCollection(fetch = FetchType.EAGER)
    @OrderColumn(name = "score_order")
    private List<Evaluation> scores = new ArrayList<>();
    private String error;

    protected Analysis() {}

    Analysis(UUID matchId) { this.matchId = matchId; }

    UUID id() { return matchId; }
    Status status() { return status; }

    void queued() { status = Status.QUEUED; error = null; }

    void running() { status = Status.RUNNING; }

    void finish(List<Score> values) {
        scores.clear();
        values.stream().map(Evaluation::new).forEach(scores::add);
        status = Status.COMPLETE;
        error = null;
    }

    void fail(String message) { status = Status.FAILED; error = message; }

    View view() { return new View(status.name(), scores.stream().map(Evaluation::view).toList(), error); }

    @Embeddable
    static class Evaluation {
        private int ply;
        private Integer centipawns;
        @Column(name = "mate_in")
        private Integer mate;

        protected Evaluation() {}

        Evaluation(Score score) {
            ply = score.ply;
            centipawns = score.centipawns;
            mate = score.mate;
        }

        Score view() { return new Score(ply, centipawns, mate); }
    }
}
