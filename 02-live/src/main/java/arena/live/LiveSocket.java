package arena.live;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
class LiveSocket implements WebSocketMessageBrokerConfigurer {
    private static final String UUID_SEGMENT = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private static final Pattern GAME_TOPIC = Pattern.compile("/topic/games/" + UUID_SEGMENT);
    private static final Pattern MOVE_DESTINATION = Pattern.compile("/app/games/" + UUID_SEGMENT + "/move");

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.setApplicationDestinationPrefixes("/app");
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                var frame = StompHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (frame == null) return message;
                String destination = frame.getDestination();

                if (frame.getCommand() == StompCommand.SUBSCRIBE && (destination == null ||
                        !(GAME_TOPIC.matcher(destination).matches() || destination.equals("/user/queue/errors")))) {
                    throw new AccessDeniedException("Subscription is unavailable.");
                }
                if (frame.getCommand() == StompCommand.SEND && (destination == null ||
                        !MOVE_DESTINATION.matcher(destination).matches() || !canPlay(frame.getUser()))) {
                    throw new AccessDeniedException("Sign in as a player to send a move.");
                }
                return message;
            }
        });
    }

    private boolean canPlay(Principal identity) {
        return identity instanceof Authentication auth && auth.getAuthorities().stream()
                .anyMatch(role -> role.getAuthority().equals("ROLE_PLAYER"));
    }
}

@Controller
class GameMessages {
    private final LiveGames games;

    GameMessages(LiveGames games) { this.games = games; }

    @MessageMapping("/games/{id}/move")
    void move(@DestinationVariable UUID id, LiveGames.MoveRequest payload, Principal identity) {
        games.move(id, identity.getName(), payload);
    }

    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    Map<String, String> moveError(Exception error) {
        String message = error instanceof ResponseStatusException status
                ? status.getReason() : "The move could not be processed.";
        return Map.of("error", message);
    }
}
