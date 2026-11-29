package com.sporthub.service.supportmail;

import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.service.mail.MailService;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class SupportEmailNotificationListener {
  private static final Logger log = LoggerFactory.getLogger(SupportEmailNotificationListener.class);
  private final boolean enabled;
  private final Executor executor;
  private final SupportEmailDeduplicator deduplicator;
  private final SupportEmailRecipientResolver resolver;
  private final MailService mail;

  public SupportEmailNotificationListener(
      @Value("${notifications.support-email.enabled:false}") boolean enabled,
      @Qualifier("supportEmailExecutor") Executor executor,
      SupportEmailDeduplicator deduplicator, SupportEmailRecipientResolver resolver, MailService mail) {
    this.enabled = enabled;
    this.executor = executor;
    this.deduplicator = deduplicator;
    this.resolver = resolver;
    this.mail = mail;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
  public void afterCommit(SupportEmailNotificationEvent event) {
    if (!enabled || !event.valid() || !deduplicator.claim(event)) return;
    try {
      executor.execute(() -> deliver(event));
    } catch (RuntimeException ignored) {
      deduplicator.finish(event);
      // No exception/cause/IDs/recipient/body: provider errors can contain secrets.
      log.warn("Support email queue unavailable; notification skipped without retry");
    }
  }

  private void deliver(SupportEmailNotificationEvent event) {
    try {
      for (var value : resolver.resolve(event)) {
        // Resolver's new read-only transaction has ended before any SMTP I/O.
        try {
          mail.sendText(value.recipient(), SupportEmailTemplate.subject(event.kind()),
              SupportEmailTemplate.body(event.kind(), value.conversationId()));
        } catch (RuntimeException ignored) {
          // One mailbox failure must not prevent the remaining authorized deliveries.
          log.warn("Support email delivery failed; continuing without automatic retry");
        }
      }
    } catch (RuntimeException ignored) {
      log.warn("Support email dispatch failed; no automatic retry");
    } finally {
      // Retain tombstone on success, skip and uncertain failure alike.
      deduplicator.finish(event);
    }
  }
}
