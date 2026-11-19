package com.sporthub.event;

/** Internal ID-only intent, never an email address, message body or JPA entity. */
public record SupportEmailNotificationEvent(Kind kind, Long conversationId, Long messageId) {
  public enum Kind { REQUEST_RECEIVED, PUBLIC_REPLY_RECEIVED, CUSTOMER_MESSAGE_RECEIVED }

  public boolean valid() {
    return kind != null && conversationId != null && conversationId > 0
        && messageId != null && messageId > 0;
  }
}
