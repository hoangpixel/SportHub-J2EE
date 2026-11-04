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
                MessageBuilder.createMessage(new byte[0], a.getMessageHeaders()), null));
  }
}
