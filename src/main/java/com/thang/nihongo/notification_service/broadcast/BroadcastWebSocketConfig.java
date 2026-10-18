package com.thang.nihongo.notification_service.broadcast;

import com.nihongo.security.SocketSessionRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

@Configuration
@EnableWebSocketMessageBroker
public class BroadcastWebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final BroadcastSocketAuthorization authorization;
    private final SocketSessionRegistry sessions;
    private final String[] origins;

    public BroadcastWebSocketConfig(BroadcastSocketAuthorization authorization, SocketSessionRegistry sessions,
            @Value("${notification.websocket.allowed-origins:http://localhost:5173}") String[] origins) {
        this.authorization = authorization;
        this.sessions = sessions;
        this.origins = origins;
    }

    @Bean
    public ThreadPoolTaskScheduler broadcastSocketScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("broadcast-socket-");
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/api/notification/ws").setAllowedOrigins(origins);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic").setTaskScheduler(broadcastSocketScheduler())
                .setHeartbeatValue(new long[]{10000, 10000});
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authorization);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(sessions.outboundGuard());
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.addDecoratorFactory(sessions::decorate);
        registry.setMessageSizeLimit(8192).setSendBufferSizeLimit(65536).setSendTimeLimit(10000);
        registry.addDecoratorFactory(handler -> new WebSocketHandlerDecorator(handler) {
            private final Map<String, ScheduledFuture<?>> expiryTasks = new ConcurrentHashMap<>();

            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                if (!(session.getPrincipal() instanceof JwtAuthenticationToken auth)
                        || auth.getToken().getExpiresAt() == null) {
                    session.close(CloseStatus.POLICY_VIOLATION);
                    return;
                }
                super.afterConnectionEstablished(session);
                expiryTasks.put(session.getId(), broadcastSocketScheduler().schedule(() -> {
                    try { session.close(CloseStatus.POLICY_VIOLATION); } catch (Exception ignored) { }
                }, auth.getToken().getExpiresAt()));
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                var task = expiryTasks.remove(session.getId());
                if (task != null) task.cancel(false);
                super.afterConnectionClosed(session, status);
            }
        });
    }
}
