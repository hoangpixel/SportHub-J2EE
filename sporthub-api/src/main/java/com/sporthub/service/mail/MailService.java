package com.sporthub.service.mail;

/** Internal outbound mail boundary. Callers own authorization, templates and retry policy. */
public interface MailService {
    /** Sends one plain-text message; acceptance by SMTP does not guarantee inbox delivery. */
    void sendText(String recipient, String subject, String body);
}
