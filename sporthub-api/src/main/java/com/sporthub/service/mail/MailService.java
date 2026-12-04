package com.sporthub.service.mail;

public interface MailService {

    void sendText(String recipient, String subject, String body);
}
