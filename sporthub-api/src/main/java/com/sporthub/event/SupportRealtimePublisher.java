package com.sporthub.event;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.*;

@Component
@RequiredArgsConstructor
public class SupportRealtimePublisher {
    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void changed(SupportChangedEvent event) {
        for (String name : event.recipients())
            messagingTemplate.convertAndSendToUser(
                    name,
                    "/queue/support",
                    Map.of("conversationId", event.conversationId(), "type", "CHANGED"));
    }
}
