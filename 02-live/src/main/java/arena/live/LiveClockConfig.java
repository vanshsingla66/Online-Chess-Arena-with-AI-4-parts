package arena.live;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class LiveClockConfig {
    @Bean Clock arenaClock() { return Clock.systemUTC(); }
}
