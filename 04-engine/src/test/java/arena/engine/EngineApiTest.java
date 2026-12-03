package arena.engine;

import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import arena.live.LiveGames;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:engine;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class EngineApiTest {
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired LiveGames games;

    @Test
    void eachOfSixLevelsPlaysALegalMoveAsWhite() throws Exception {
        http.perform(get("/api/practice/levels")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.levels.length()").value(6));

        for (int level = 1; level <= 6; level++) {
            JsonNode created = practice(level, "BLACK", "six_levels");
            UUID id = UUID.fromString(created.get("id").asText());
            assertThat(created.get("engineLevel").asInt()).isEqualTo(level);
            await().atMost(Duration.ofSeconds(12)).untilAsserted(() -> {
                var game = games.game(id);
                assertThat(game.moves()).hasSize(1);
                assertThat(game.moves().getFirst().uci()).isIn(json.convertValue(created.get("legalMoves"), String[].class));
            });
            http.perform(post("/api/games/" + id + "/resign").with(user("six_levels").roles("PLAYER")).with(csrf()))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void changingLevelOrSideStartsACorrespondingPracticeGame() throws Exception {
        JsonNode original = practice(1, "WHITE", "practice_settings");
        JsonNode changed = practice(6, "BLACK", "practice_settings");
        assertThat(changed.get("id")).isNotEqualTo(original.get("id"));
        assertThat(changed.get("black").asText()).isEqualTo("practice_settings");
        assertThat(changed.get("engineLevel").asInt()).isEqualTo(6);
        assertThat(practice(1, "WHITE", "practice_settings").get("id")).isEqualTo(original.get("id"));
        assertThat(practice(6, "BLACK", "practice_settings").get("id")).isEqualTo(changed.get("id"));
    }

    @Test
    void anExecutableFileMustRespondToUciToBeAvailable(@TempDir Path folder) throws Exception {
        Path script = folder.resolve("stockfish.js");
        Stockfish engine = new Stockfish("", script.toString());
        assertThat(engine.available()).isFalse();
        Files.writeString(script, "process.exit(1);");
        assertThat(engine.available()).isFalse();
    }

    @Test
    void exportsPgnAndPersistsAnEvaluationForEveryPosition() throws Exception {
        JsonNode created = practice(2, "WHITE", "pgn_review");
        UUID id = UUID.fromString(created.get("id").asText());
        String path = "/api/games/" + id;

        http.perform(post(path + "/analysis").with(user("pgn_review").roles("PLAYER")).with(csrf()))
                .andExpect(status().isConflict());
        http.perform(post(path + "/move").with(user("pgn_review").roles("PLAYER")).with(csrf())
                .contentType("application/json").content("{\"uci\":\"e2e4\",\"expectedPly\":0}"))
                .andExpect(status().isOk());
        await().atMost(Duration.ofSeconds(12)).untilAsserted(() -> assertThat(games.game(id).moves()).hasSize(2));
        http.perform(post(path + "/resign").with(user("pgn_review").roles("PLAYER")).with(csrf())).andExpect(status().isOk());

        var export = http.perform(get(path + "/pgn")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"" + id + ".pgn\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(export).contains("[White \"pgn_review\"]", "[Black \"Stockfish\"]", "[Result \"0-1\"]", "1. e4 ");

        http.perform(post(path + "/analysis").with(user("pgn_review").roles("PLAYER")).with(csrf()))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("QUEUED"));
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                http.perform(get(path + "/analysis")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("COMPLETE"))
                        .andExpect(jsonPath("$.scores.length()").value(3))
                        .andExpect(jsonPath("$.scores[2].ply").value(2)));
        http.perform(post(path + "/analysis").with(user("pgn_review").roles("PLAYER")).with(csrf()))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("COMPLETE"));
    }

    private JsonNode practice(int level, String color, String name) throws Exception {
        var response = http.perform(post("/api/practice").with(user(name).roles("PLAYER")).with(csrf())
                .contentType("application/json").content("""
                        {"level":%s,"color":"%s"}
                        """.formatted(level, color))).andExpect(status().isOk()).andReturn();
        return json.readTree(response.getResponse().getContentAsString());
    }
}
