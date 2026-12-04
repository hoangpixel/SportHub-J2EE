package com.sporthub.service;

import com.sporthub.service.mail.MailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.Executor;

@Component
@Slf4j
public class RecurringBookingNotifications {
    private final ApplicationEventPublisher events;
    private final Executor executor;
    private final MailService mail;
    private final boolean enabled;

    public RecurringBookingNotifications(
            ApplicationEventPublisher events,
            @Qualifier("supportEmailExecutor") Executor executor,
            MailService mail,
            @Value(
                            "${notifications.recurring-email.enabled:${notifications.support-email.enabled:false}}")
                    boolean enabled) {
        this.events = events;
        this.executor = executor;
        this.mail = mail;
        this.enabled = enabled;
    }

    record Notification(String recipient, String subject, Long id) {}

    void send(String email, String subject, Long id) {
        if (enabled && email != null && !email.isBlank())
            events.publishEvent(new Notification(email, subject, id));
    }

    @TransactionalEventListener
    public void deliver(Notification notification) {
        try {
            executor.execute(
                    () -> {
                        try {
                            mail.sendText(
                                    notification.recipient(),
                                    notification.subject(),
                                    "Mã tham chiếu #"
                                            + notification.id()
                                            + ". Đăng nhập SportHub để xem mục Đặt sân cố định.");
                        } catch (RuntimeException failure) {
                            log.warn("Recurring booking notification delivery failed");
                        }
                    });
        } catch (RuntimeException failure) {
            log.warn("Recurring booking notification queue unavailable");
        }
    }
}
