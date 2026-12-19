package com.sporthub.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class WebSocketAuthInterceptorTest {
    CustomUserDetailsService details = mock(CustomUserDetailsService.class);
    WebSocketAuthInterceptor interceptor =
            new WebSocketAuthInterceptor(mock(JwtService.class), details);

    @Test
    void existingSocketStopsReceivingPrivateFramesAfterCredentialVersionChanges() {
        var jwt = mock(JwtService.class);
        var guard = new WebSocketAuthInterceptor(jwt, details);
        var issued =
                new CustomUserDetails(1L, "customer", "p@example.invalid", "", true, List.of(), 0);
        when(jwt.extractUsername("synthetic-token")).thenReturn("customer");
        when(jwt.isTokenValid("synthetic-token", issued)).thenReturn(true);
        when(details.loadUserByUsername("customer")).thenReturn(issued);
        var connect = StompHeaderAccessor.create(StompCommand.CONNECT);
        connect.setLeaveMutable(true);
        connect.setSessionId("session-1");
        connect.setNativeHeader("Authorization", "Bearer synthetic-token");
        guard.preSend(MessageBuilder.createMessage(new byte[0], connect.getMessageHeaders()), null);
        var frame = StompHeaderAccessor.create(StompCommand.MESSAGE);
        frame.setSessionId("session-1");
        var message = MessageBuilder.createMessage(new byte[0], frame.getMessageHeaders());
        assertNotNull(guard.filterOutbound(message));
        when(details.loadUserByUsername("customer"))
                .thenReturn(
                        new CustomUserDetails(
                                1L, "customer", "p@example.invalid", "", true, List.of(), 1));
        assertNull(guard.filterOutbound(message));
    }

    void subscribe(String destination) {
        var a = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        a.setDestination(destination);
        a.setUser(new UsernamePasswordAuthenticationToken("customer", null, List.of()));
        interceptor.preSend(MessageBuilder.createMessage(new byte[0], a.getMessageHeaders()), null);
    }

    @Test
    void deniesPublicAndOtherUsersQueues() {
        for (String dest :
                List.of(
                        "/topic/support/1",
                        "/topic/support-inbox",
                        "/queue/support",
                        "/user/other/queue/support",
                        "/user/queue/support/extra"))
            assertThrows(AccessDeniedException.class, () -> subscribe(dest));
    }

    @Test
    void allowsOnlyOwnUserQueue() {
        when(details.loadUserByUsername("customer"))
                .thenReturn(
                        org.springframework.security.core.userdetails.User.withUsername("customer")
                                .password("")
                                .roles("USER")
                                .build());
        assertDoesNotThrow(() -> subscribe("/user/queue/support"));
    }

    @Test
    void clientsCannotPublishFakeEvents() {
        var a = StompHeaderAccessor.create(StompCommand.SEND);
        a.setDestination("/queue/support");
        assertThrows(
                AccessDeniedException.class,
                () ->
                        interceptor.preSend(
                                MessageBuilder.createMessage(new byte[0], a.getMessageHeaders()),
                                null));
    }
}
