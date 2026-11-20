package com.sporthub.security;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {
  private final JwtService jwtService;
  private final CustomUserDetailsService userDetailsService;

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    var a = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (a == null) return message;
    if (a.getCommand() == StompCommand.CONNECT) {
      String h = a.getFirstNativeHeader("Authorization");
      if (h == null || !h.startsWith("Bearer ")) throw new AccessDeniedException("Thiếu JWT");
      try {
        String token = h.substring(7);
        var d = userDetailsService.loadUserByUsername(jwtService.extractUsername(token));
        if (!jwtService.isTokenValid(token, d)) throw new AccessDeniedException("JWT không hợp lệ");
        a.setUser(new UsernamePasswordAuthenticationToken(d, null, d.getAuthorities()));
      } catch (Exception e) {
        throw new AccessDeniedException("Không thể xác thực WebSocket", e);
      }
    }
    if (a.getCommand() == StompCommand.SUBSCRIBE) {
      if (!(a.getUser() instanceof Authentication auth)
          || !"/user/queue/support".equals(a.getDestination()))
        throw new AccessDeniedException("Không có quyền subscribe");
      if (!userDetailsService.loadUserByUsername(auth.getName()).isEnabled())
        throw new AccessDeniedException("Tài khoản đã bị khóa");
    }
    // All writes use authenticated, authorized REST; clients cannot impersonate broker events.
    if (a.getCommand() == StompCommand.SEND)
      throw new AccessDeniedException("Dùng REST để gửi tin nhắn");
    return message;
  }
}
