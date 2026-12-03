package arena.accounts;

import java.io.IOException;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class AccountSecurity {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(PlayerRepository players) {
        return username -> players.findById(Accounts.normalize(username))
                .map(player -> User.withUsername(player.getUsername()).password(player.passwordHash())
                        .roles(player.getRole().name()).build())
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper json, ApplicationEventPublisher events) throws Exception {
        return http
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers("/", "/index.html", "/assets/**", "/error", "/ws").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/session", "/api/csrf", "/api/players/**",
                                "/api/games", "/api/games/*", "/api/games/*/pgn",
                                "/api/games/*/analysis", "/api/time-controls", "/api/practice/levels").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/register", "/api/login").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/matchmaking", "/api/games/*/move", "/api/games/*/resign",
                                "/api/games/*/draw", "/api/practice").hasRole("PLAYER")
                        .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/")
                        .loginProcessingUrl("/api/login")
                        .successHandler((request, response, account) -> response.setStatus(204))
                        .failureHandler((request, response, error) -> reply(json, response, 401, "Invalid username or password.")))
                .logout(logout -> logout.logoutUrl("/api/logout").deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, account) -> {
                            if (account != null) events.publishEvent(new PlayerSignedOut(account.getName()));
                            response.setStatus(204);
                        }))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> reply(json, response, 401, "Sign in to continue."))
                        .accessDeniedHandler((request, response, error) -> reply(json, response, 403, "This action is unavailable for your session.")))
                .build();
    }

    private void reply(ObjectMapper json, HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(code);
        response.setContentType("application/json");
        json.writeValue(response.getOutputStream(), Map.of("error", message));
    }

    @Bean
    ApplicationRunner createAdmin(Accounts accounts, PlayerRepository players,
            @Value("${arena.admin.username}") String name, @Value("${arena.admin.password}") String password) {
        return args -> {
            if (name.isBlank() && password.isBlank()) return;
            Player existing = players.findById(Accounts.normalize(name)).orElse(null);
            if (existing == null) accounts.register(name, password, Player.Role.ADMIN);
            else if (existing.getRole() != Player.Role.ADMIN) {
                throw new IllegalStateException("The configured admin name belongs to a regular account.");
            }
        };
    }
}
