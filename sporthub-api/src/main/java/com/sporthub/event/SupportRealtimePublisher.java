package com.sporthub.event;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class SupportRealtimePublisher {

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleSupportMessageCreated(SupportMessageCreatedEvent event) {
        messagingTemplate.convertAndSend("/topic/support/" + event.conversationId(), event.message());
        messagingTemplate.convertAndSend("/topic/support-inbox", Map.of("conversationId", event.conversationId(), "type", "MESSAGE"));
    }
}