package arena.live;

import java.time.Instant;
import java.util.UUID;

public record GameListing(UUID id, Match.Mode mode, Match.Status status, String white, String black,
                          Integer whiteRating, Integer blackRating, String timeControl,
                          Match.Result result, Match.Reason reason, Instant createdAt) {}
