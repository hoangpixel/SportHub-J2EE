package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.event.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.event.*;

class SupportRealtimePublisherTest {
    @Test
    void onlyPrivateAuthorizedRecipientsReceiveInvalidation() throws Exception {
        var template = mock(SimpMessagingTemplate.class);
        var publisher = new SupportRealtimePublisher(template);
        publisher.changed(new SupportChangedEvent(5L, List.of("customer", "admin")));
        verify(template)
                .convertAndSendToUser(eq("customer"), eq("/queue/support"), any(Object.class));
        verify(template).convertAndSendToUser(eq("admin"), eq("/queue/support"), any(Object.class));
        verifyNoMoreInteractions(template);
        assertEquals(
                TransactionPhase.AFTER_COMMIT,
                SupportRealtimePublisher.class
                        .getMethod("changed", SupportChangedEvent.class)
                        .getAnnotation(TransactionalEventListener.class)
                        .phase());
    }
}
