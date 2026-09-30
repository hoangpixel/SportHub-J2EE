package com.sporthub.security;

import com.sporthub.repository.SupportConversationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtService jwtService;
    private final CustomUserDetailsService userDetailsService;
    private final SupportConversationRepository conversationRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

        if (accessor == null) return message;

        System.out.println("STOMP COMMAND: " + accessor.getCommand());
        System.out.println("STOMP DESTINATION: " + accessor.getDestination());
        System.out.println("STOMP USER: " + accessor.getUser());

        if (StompCommand.CONNECT.equals(accessor.getCommand())) authenticate(accessor);
        if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) authorizeSubscription(accessor);

        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) throw new AccessDeniedException("Thiếu JWT cho WebSocket");

        String token = authHeader.substring(7);
        String username = jwtService.extractUsername(token);
        UserDetails userDetails = userDetailsService.loadUserByUsername(username);

        if (!jwtService.isTokenValid(token, userDetails)) throw new AccessDeniedException("JWT WebSocket không hợp lệ");

        Authentication authentication = new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        accessor.setUser(authentication);

        System.out.println("WEBSOCKET AUTH OK: " + authentication.getName());
        System.out.println("AUTHORITIES: " + authentication.getAuthorities());
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof Authentication authentication)) throw new AccessDeniedException("WebSocket chưa xác thực");

        String destination = accessor.getDestination();
        if (destination == null) return;

        boolean supportStaff = authentication.getAuthorities().stream().anyMatch(a ->
                a.getAuthority().equals("ROLE_ADMIN") ||
                a.getAuthority().equals("ADMIN") ||
                a.getAuthority().equals("ROLE_STAFF") ||
                a.getAuthority().equals("STAFF")
        );

        System.out.println("SUBSCRIBE: " + destination);
        System.out.println("USER: " + authentication.getName());
        System.out.println("SUPPORT STAFF: " + supportStaff);

        if (destination.equals("/topic/support-inbox")) {
            if (!supportStaff) throw new AccessDeniedException("Không có quyền subscribe Support Inbox");
            return;
        }

        if (destination.startsWith("/topic/support/")) {
            if (supportStaff) return;

            String idValue = destination.substring("/topic/support/".length());

            try {
                Long conversationId = Long.valueOf(idValue);
                boolean allowed = conversationRepository.existsByIdAndCustomerUser_Username(conversationId, authentication.getName());

                System.out.println("CONVERSATION: " + conversationId);
                System.out.println("CAN SUBSCRIBE: " + allowed);

                if (!allowed) throw new AccessDeniedException("Không có quyền subscribe conversation này");
            } catch (NumberFormatException ex) {
                throw new AccessDeniedException("Conversation ID không hợp lệ");
            }
        }
    }
}