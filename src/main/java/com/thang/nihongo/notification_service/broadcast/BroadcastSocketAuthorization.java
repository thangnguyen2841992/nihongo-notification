package com.thang.nihongo.notification_service.broadcast;

import java.time.Instant;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class BroadcastSocketAuthorization implements ChannelInterceptor {
    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null) throw new AccessDeniedException("Missing STOMP headers");
        var command = headers.getCommand();
        if (command == StompCommand.DISCONNECT) return message;
        if (!(headers.getUser() instanceof JwtAuthenticationToken auth) || !valid(auth))
            throw new AccessDeniedException("Authentication required");
        if (command == StompCommand.SUBSCRIBE && !canSubscribe(auth, headers.getDestination()))
            throw new AccessDeniedException("Subscription forbidden");
        if (command != null && command != StompCommand.CONNECT && command != StompCommand.STOMP
                && command != StompCommand.SUBSCRIBE && command != StompCommand.UNSUBSCRIBE)
            throw new AccessDeniedException("Client publishing forbidden");
        return message;
    }

    private boolean valid(JwtAuthenticationToken auth) {
        return auth.isAuthenticated() && "access".equals(auth.getToken().getClaimAsString("type"))
                && auth.getToken().getExpiresAt() != null && auth.getToken().getExpiresAt().isAfter(Instant.now());
    }

    private boolean canSubscribe(JwtAuthenticationToken auth, String destination) {
        boolean admin = hasRole(auth, "ROLE_ADMIN");
        boolean staff = hasRole(auth, "ROLE_STAFF");
        boolean user = hasRole(auth, "ROLE_USER");
        return ((admin || staff || user) && "/topic/broadcast/all".equals(destination))
                || ("/topic/broadcast/staff".equals(destination) && (admin || staff))
                || ("/topic/broadcast/user".equals(destination) && (admin || user));
    }

    private boolean hasRole(JwtAuthenticationToken auth, String role) {
        return auth.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals(role));
    }
}
