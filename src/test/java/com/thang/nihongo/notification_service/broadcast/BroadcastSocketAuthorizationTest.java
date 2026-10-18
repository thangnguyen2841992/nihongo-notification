package com.thang.nihongo.notification_service.broadcast;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class BroadcastSocketAuthorizationTest {
    private final BroadcastSocketAuthorization guard = new BroadcastSocketAuthorization();

    private JwtAuthenticationToken auth(String role, String type, Instant expiry) {
        return new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg", "RS256").subject("recipient")
                .claim("type", type).expiresAt(expiry).build(), List.of(new SimpleGrantedAuthority(role)));
    }

    private void send(StompCommand command, String destination, JwtAuthenticationToken user) {
        var headers = StompHeaderAccessor.create(command);
        headers.setUser(user);
        headers.setDestination(destination);
        guard.preSend(MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders()), null);
    }

    @Test
    void recipientsCanOnlySubscribeToTheirBroadcastTopics() {
        var staff = auth("ROLE_STAFF", "access", Instant.now().plusSeconds(60));
        var user = auth("ROLE_USER", "access", Instant.now().plusSeconds(60));
        assertDoesNotThrow(() -> send(StompCommand.SUBSCRIBE, "/topic/broadcast/all", staff));
        assertDoesNotThrow(() -> send(StompCommand.SUBSCRIBE, "/topic/broadcast/staff", staff));
        assertThrows(AccessDeniedException.class, () -> send(StompCommand.SUBSCRIBE, "/topic/broadcast/user", staff));
        assertDoesNotThrow(() -> send(StompCommand.SUBSCRIBE, "/topic/broadcast/user", user));
        assertThrows(AccessDeniedException.class, () -> send(StompCommand.SUBSCRIBE, "/topic/broadcast/staff", user));
    }

    @Test
    void clientsCannotPublishAndInvalidTokensCannotConnect() {
        var user = auth("ROLE_USER", "access", Instant.now().plusSeconds(60));
        assertThrows(AccessDeniedException.class, () -> send(StompCommand.SEND, "/topic/broadcast/all", user));
        assertThrows(AccessDeniedException.class, () -> send(StompCommand.CONNECT, null,
                auth("ROLE_USER", "refresh", Instant.now().plusSeconds(60))));
        assertThrows(AccessDeniedException.class, () -> send(StompCommand.CONNECT, null,
                auth("ROLE_USER", "access", Instant.now().minusSeconds(1))));
    }
}
