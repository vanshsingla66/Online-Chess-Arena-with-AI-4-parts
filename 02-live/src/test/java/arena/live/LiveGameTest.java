package arena.live;

import java.lang.reflect.Type;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import arena.accounts.Accounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:live;DB_CLOSE_DELAY=-1",
        "arena.admin.username=arena_admin",
        "arena.admin.password=admin-testing"
})
class LiveGameTest {
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired ControlledClock clock;
    @Autowired Accounts accounts;

    @Test
    void twoSocketsReconnectAndAFlagSettlesEloOnlyOnce() throws Exception {
        Client a = player("first_clock");
        Client b = player("second_clock");
        Client spectator = new Client();
        spectator.create("watch_only", "SPECTATOR");
        spectator.login("watch_only", "local-testing");

        assertThat(a.post("/api/matchmaking", "{\"timeControl\":\"1+0\"}").statusCode()).isEqualTo(200);
        assertThat(b.post("/api/matchmaking", "{\"timeControl\":\"3+2\"}").body()).contains("QUEUED");
        assertThat(spectator.post("/api/matchmaking", "{\"timeControl\":\"1+0\"}").statusCode()).isEqualTo(403);
        var pairing = b.post("/api/matchmaking", "{\"timeControl\":\"1+0\"}");
        UUID id = UUID.fromString(body(pairing).get("gameId").asText());
        assertThat(body(a.get("/api/matchmaking")).get("gameId").asText()).isEqualTo(id.toString());
        String route = "/api/games/" + id;
        var initial = body(spectator.get(route));
        String whiteName = initial.get("white").asText();
        Client white = whiteName.equals("first_clock") ? a : b;
        Client black = white == a ? b : a;

        assertThat(black.post(route + "/move", move("e7e5", 0)).statusCode()).isEqualTo(409);
        assertThat(white.post(route + "/move", move("e2e5", 0)).statusCode()).isEqualTo(422);
        assertThat(spectator.post(route + "/move", move("e2e4", 0)).statusCode()).isEqualTo(403);

        var stomp = new WebSocketStompClient(new StandardWebSocketClient());
        var converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(json);
        stomp.setMessageConverter(converter);
        try {
            StompSession whiteSocket = connect(stomp, white);
            StompSession blackSocket = connect(stomp, black);
            var whiteFeed = feed(whiteSocket, id);
            var blackFeed = feed(blackSocket, id);
            clock.advance(1_250);
            whiteSocket.send("/app/games/" + id + "/move", new LiveGames.MoveRequest("e2e4", 0));
            assertThat(whiteFeed.poll(5, TimeUnit.SECONDS)).isNotNull();
            JsonNode live = blackFeed.poll(5, TimeUnit.SECONDS);
            assertThat(live).isNotNull();
            assertThat(live.at("/moves/0/san").asText()).isEqualTo("e4");
            assertThat(live.at("/clock/whiteMillis").asLong()).isEqualTo(58_750);

            blackSocket.disconnect();
            clock.advance(7_000);
            StompSession reconnected = connect(stomp, black);
            var reconnectFeed = feed(reconnected, id);
            JsonNode snapshot = body(black.get(route));
            assertThat(snapshot.get("fen")).isEqualTo(live.get("fen"));
            assertThat(snapshot.at("/clock/blackMillis").asLong()).isEqualTo(53_000);

            clock.advance(54_000);
            JsonNode finished = body(spectator.get(route));
            assertThat(finished.get("reason").asText()).isEqualTo("TIMEOUT");
            assertThat(finished.get("result").asText()).isEqualTo("WHITE_WIN");
            assertThat(finished.at("/clock/blackMillis").asLong()).isZero();
            assertThat(finished.get("whiteDelta").asInt()).isEqualTo(16);
            JsonNode signal = reconnectFeed.poll(5, TimeUnit.SECONDS);
            assertThat(signal).isNotNull();
            assertThat(signal.get("status").asText()).isEqualTo("FINISHED");
            assertThat(black.post(route + "/move", move("e7e5", 1)).statusCode()).isEqualTo(409);
            assertThat(body(white.get("/api/players/" + whiteName)).at("/player/rating").asInt()).isEqualTo(1216);
            assertThat(body(white.get("/api/players/" + whiteName)).get("ratings").size()).isEqualTo(1);
            reconnected.disconnect();
            whiteSocket.disconnect();
        } finally {
            stomp.stop();
        }
    }

    @Test
    void handlesIncrementCheckmateAndAdminAbort() throws Exception {
        Client a = player("first_mate");
        Client b = player("second_mate");
        var pair = pair(a, b, "first_mate", "3+2");
        clock.advance(3_000);
        JsonNode initial = body(pair.white.post(pair.route + "/move", move("f2f3", 0)));
        assertThat(initial.at("/clock/whiteMillis").asLong()).isEqualTo(179_000);
        assertThat(pair.black.post(pair.route + "/move", move("e7e5", 1)).statusCode()).isEqualTo(200);
        assertThat(pair.white.post(pair.route + "/move", move("g2g4", 2)).statusCode()).isEqualTo(200);
        JsonNode mate = body(pair.black.post(pair.route + "/move", move("d8h4", 3)));
        assertThat(mate.get("reason").asText()).isEqualTo("CHECKMATE");
        assertThat(mate.at("/moves/3/san").asText()).isEqualTo("Qh4#");
        assertThat(mate.get("whiteDelta").asInt()).isEqualTo(-16);
        assertThat(a.post(pair.route + "/analysis", "{}").statusCode()).isEqualTo(202);
        await().atMost(Duration.ofSeconds(12)).untilAsserted(() -> {
            JsonNode analysis = body(a.get(pair.route + "/analysis"));
            assertThat(analysis.get("status").asText()).isEqualTo("COMPLETE");
            assertThat(analysis.at("/scores/4/mate").intValue()).isZero();
            assertThat(analysis.at("/scores/4/mate").isIntegralNumber()).isTrue();
        });

        var rematch = pair(a, b, "first_mate", "3+2");
        Client admin = new Client();
        admin.login("arena_admin", "admin-testing");
        assertThat(admin.get("/api/admin/games").statusCode()).isEqualTo(200);
        assertThat(a.post(rematch.route.replace("/api/", "/api/admin/") + "/abort", "{}").statusCode()).isEqualTo(403);
        JsonNode aborted = body(admin.post(rematch.route.replace("/api/", "/api/admin/") + "/abort", "{}"));
        assertThat(aborted.get("result").asText()).isEqualTo("ABORTED");
        assertThat(body(a.get("/api/players/first_mate")).get("ratings").size()).isEqualTo(1);
    }

    @Test
    void claimsThreefoldUsingPersistedHistory() throws Exception {
        var pair = pair(player("first_draw"), player("second_draw"), "first_draw", "5+0");
        String[] cycle = {"g1f3", "g8f6", "f3g1", "f6g8"};
        for (int i = 0; i < 8; i++) {
            Client current = i % 2 == 0 ? pair.white : pair.black;
            assertThat(current.post(pair.route + "/move", move(cycle[i % 4], i)).statusCode()).isEqualTo(200);
        }
        JsonNode draw = body(pair.white.post(pair.route + "/draw", "{\"action\":\"claim\"}"));
        assertThat(draw.get("result").asText()).isEqualTo("DRAW");
        assertThat(draw.get("reason").asText()).isEqualTo("REPETITION");
    }

    @Test
    void expandsRatingRangeAndSupportsAnAgreedDraw() throws Exception {
        Client a = player("beginner_queue");
        Client b = player("advanced_queue");
        player("training_partner");
        for (int i = 0; i < 12; i++) {
            accounts.recordResult(UUID.randomUUID(), "advanced_queue", "training_partner", 1, clock.instant());
        }
        assertThat(accounts.profile("advanced_queue").rating() - accounts.profile("beginner_queue").rating())
                .isBetween(101, 199);

        String control = "{\"timeControl\":\"10+5\"}";
        assertThat(body(a.post("/api/matchmaking", control)).get("status").asText()).isEqualTo("QUEUED");
        assertThat(body(b.post("/api/matchmaking", control)).get("status").asText()).isEqualTo("QUEUED");
        clock.advance(20_000);
        var admitted = body(b.get("/api/matchmaking"));
        assertThat(admitted.get("status").asText()).isEqualTo("MATCHED");
        String path = "/api/games/" + admitted.get("gameId").asText();
        a.post(path + "/draw", "{\"action\":\"offer\"}");
        JsonNode drawn = body(b.post(path + "/draw", "{\"action\":\"accept\"}"));
        assertThat(drawn.get("reason").asText()).isEqualTo("DRAW_AGREED");
    }

    @Test
    void signingOutRemovesThePlayerFromMatchmaking() throws Exception {
        Client departing = player("leaving_queue");
        Client waiting = player("next_queue");
        String control = "{\"timeControl\":\"1+0\"}";
        assertThat(body(departing.post("/api/matchmaking", control)).get("status").asText()).isEqualTo("QUEUED");
        assertThat(departing.post("/api/logout", "{}").statusCode()).isEqualTo(204);
        assertThat(body(departing.get("/api/session")).get("player").isNull()).isTrue();

        JsonNode response = body(waiting.post("/api/matchmaking", control));
        assertThat(response.get("status").asText()).isEqualTo("QUEUED");
        assertThat(response.get("gameId").isNull()).isTrue();
        departing.login("leaving_queue", "local-testing");
        assertThat(body(departing.get("/api/matchmaking")).get("status").asText()).isEqualTo("IDLE");
        assertThat(waiting.post("/api/logout", "{}").statusCode()).isEqualTo(204);
    }

    private Pair pair(Client a, Client b, String first, String control) throws Exception {
        var queue = "{\"timeControl\":\"" + control + "\"}";
        assertThat(a.post("/api/matchmaking", queue).statusCode()).isEqualTo(200);
        String route = "/api/games/" + body(b.post("/api/matchmaking", queue)).get("gameId").asText();
        boolean aWhite = body(a.get(route)).get("white").asText().equals(first);
        return new Pair(route, aWhite ? a : b, aWhite ? b : a);
    }

    private record Pair(String route, Client white, Client black) {}

    private static String move(String uci, int ply) {
        return "{\"uci\":\"" + uci + "\",\"expectedPly\":" + ply + "}";
    }

    private JsonNode body(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return json.readTree(response.body());
    }

    private Client player(String username) throws Exception {
        Client client = new Client();
        client.create(username, "PLAYER");
        client.login(username, "local-testing");
        return client;
    }

    private StompSession connect(WebSocketStompClient client, Client account) throws Exception {
        var headers = new WebSocketHttpHeaders();
        headers.setOrigin("http://127.0.0.1:" + port);
        headers.set("Cookie", String.join("; ", account.cookies.getCookieStore().getCookies().stream()
                .map(cookie -> cookie.getName() + "=" + cookie.getValue()).toList()));
        return client.connectAsync(URI.create("ws://127.0.0.1:" + port + "/ws"), headers, new StompHeaders(),
                new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
    }

    private LinkedBlockingQueue<JsonNode> feed(StompSession session, UUID id) throws Exception {
        var snapshots = new LinkedBlockingQueue<JsonNode>();
        session.subscribe("/topic/games/" + id, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return JsonNode.class; }
            @Override public void handleFrame(StompHeaders headers, Object payload) { snapshots.add((JsonNode) payload); }
        });
        // The in-memory broker does not send STOMP receipts for subscriptions.
        Thread.sleep(200);
        return snapshots;
    }

    private class Client {
        final CookieManager cookies = new CookieManager();
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();

        HttpResponse<String> get(String path) throws Exception {
            return http.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        void create(String name, String role) throws Exception {
            assertThat(post("/api/register", """
                    {"username":"%s","password":"local-testing","role":"%s"}
                    """.formatted(name, role)).statusCode()).isEqualTo(201);
        }

        void login(String name, String password) throws Exception {
            HttpResponse<String> result = post("/api/login",
                    "username=" + URLEncoder.encode(name, StandardCharsets.UTF_8)
                            + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8),
                    "application/x-www-form-urlencoded");
            assertThat(result.statusCode()).as(result.body()).isEqualTo(204);
        }

        HttpResponse<String> post(String path, String payload) throws Exception {
            return post(path, payload, "application/json");
        }

        HttpResponse<String> post(String path, String payload, String contentType) throws Exception {
            var csrf = body(get("/api/csrf"));
            return http.send(request(path).header("Content-Type", contentType)
                    .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(5));
        }
    }

    @TestConfiguration
    static class TestClock {
        @Bean @Primary ControlledClock controlledClock() { return new ControlledClock(); }
    }

    static class ControlledClock extends Clock {
        private final AtomicLong epoch = new AtomicLong(Instant.parse("2026-01-01T12:00:00Z").toEpochMilli());
        void advance(long millis) { epoch.addAndGet(millis); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
        @Override public Instant instant() { return Instant.ofEpochMilli(epoch.get()); }
    }
}
