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

    private record SessionCredential(Long userId, String username, long version) {}

    private final java.util.concurrent.ConcurrentMap<String, SessionCredential> credentials =
            new java.util.concurrent.ConcurrentHashMap<>();

    @org.springframework.context.event.EventListener
    public void disconnected(
            org.springframework.web.socket.messaging.SessionDisconnectEvent event) {
        credentials.remove(event.getSessionId());
    }

    public Message<?> filterOutbound(Message<?> message) {
        if (org.springframework.messaging.simp.SimpMessageHeaderAccessor.getMessageType(
                        message.getHeaders())
                != org.springframework.messaging.simp.SimpMessageType.MESSAGE) return message;
        String session =
                org.springframework.messaging.simp.SimpMessageHeaderAccessor.getSessionId(
                        message.getHeaders());
        var issued = session == null ? null : credentials.get(session);
        if (issued == null) return null;
        try {
            var current = userDetailsService.loadUserByUsername(issued.username());
            if (current instanceof CustomUserDetails fresh
                    && fresh.isEnabled()
                    && java.util.Objects.equals(fresh.getId(), issued.userId())
                    && fresh.getCredentialVersion() == issued.version()) return message;
        } catch (RuntimeException ignored) {
        }
        credentials.remove(session);
        return null;
    }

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
                if (!jwtService.isTokenValid(token, d))
                    throw new AccessDeniedException("JWT không hợp lệ");
                a.setUser(new UsernamePasswordAuthenticationToken(d, null, d.getAuthorities()));
                if (d instanceof CustomUserDetails details && a.getSessionId() != null)
                    credentials.put(
                            a.getSessionId(),
                            new SessionCredential(
                                    details.getId(),
                                    details.getUsername(),
                                    details.getCredentialVersion()));
            } catch (Exception e) {
                throw new AccessDeniedException("Không thể xác thực WebSocket");
            }
        }
        if (a.getCommand() == StompCommand.SUBSCRIBE) {
            if (!(a.getUser() instanceof Authentication auth)
                    || !"/user/queue/support".equals(a.getDestination()))
                throw new AccessDeniedException("Không có quyền subscribe");
            var current = userDetailsService.loadUserByUsername(auth.getName());
            if (auth.getPrincipal() instanceof CustomUserDetails issued
                    && current instanceof CustomUserDetails fresh
                    && (!java.util.Objects.equals(issued.getId(), fresh.getId())
                            || issued.getCredentialVersion() != fresh.getCredentialVersion()))
                throw new AccessDeniedException("Phiên đăng nhập đã hết hiệu lực");
            if (!current.isEnabled()) throw new AccessDeniedException("Tài khoản đã bị khóa");
        }

        if (a.getCommand() == StompCommand.SEND)
            throw new AccessDeniedException("Dùng REST để gửi tin nhắn");
        return message;
    }
}
