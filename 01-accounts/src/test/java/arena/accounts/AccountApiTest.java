package arena.accounts;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:accounts;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class AccountApiTest {
    @Autowired MockMvc http;
    @Autowired Accounts accounts;

    @Test
    void registrationLoginProfileAndLogout() throws Exception {
        register("New_Player", "PLAYER").andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("new_player"))
                .andExpect(jsonPath("$.rating").value(1200));
        register("new_player", "PLAYER").andExpect(status().isConflict());
        register("another_admin", "ADMIN").andExpect(status().isForbidden());
        register("quiet_voice", "SPECTATOR").andExpect(status().isCreated());

        var signedIn = http.perform(post("/api/login").with(csrf())
                .param("username", "New_Player").param("password", "local-testing"))
                .andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) signedIn.getRequest().getSession(false);
        http.perform(get("/api/session").session(session))
                .andExpect(jsonPath("$.player.role").value("PLAYER"));
        http.perform(get("/api/players/new_player"))
                .andExpect(jsonPath("$.player.wins").value(0));
        http.perform(get("/api/admin/games").session(session)).andExpect(status().isForbidden());
        http.perform(post("/api/logout").session(session).with(csrf())).andExpect(status().isNoContent());

        http.perform(post("/api/register").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void recordsEloAndHistoryOnlyOncePerResult() {
        accounts.register("white_rating", "local-testing", Player.Role.PLAYER);
        accounts.register("black_rating", "local-testing", Player.Role.PLAYER);
        UUID match = UUID.randomUUID();
        assertThat(accounts.recordResult(match, "white_rating", "black_rating", 1, Instant.now())).isEqualTo(16);
        assertThat(accounts.recordResult(match, "white_rating", "black_rating", 1, Instant.now())).isZero();
        assertThat(accounts.profile("white_rating").rating()).isEqualTo(1216);
        assertThat(accounts.profile("black_rating").rating()).isEqualTo(1184);
        assertThat(accounts.history("white_rating")).hasSize(1);
    }

    private org.springframework.test.web.servlet.ResultActions register(String name, String role) throws Exception {
        return http.perform(post("/api/register").with(csrf()).contentType("application/json")
                .content("""
                        {"username":"%s","password":"local-testing","role":"%s"}
                        """.formatted(name, role)));
    }
}
