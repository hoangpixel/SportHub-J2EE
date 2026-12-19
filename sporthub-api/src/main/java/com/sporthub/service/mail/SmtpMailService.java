package com.sporthub.service.mail;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Service
public class SmtpMailService implements MailService {
    private final JavaMailSender sender;
    private final MailProperties properties;

    public SmtpMailService(JavaMailSender sender, MailProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void sendText(String recipient, String subject, String body) {
        InternetAddress to = mailbox(recipient);
        if (subject == null
                || subject.isBlank()
                || subject.length() > 200
                || hasControl(subject, false)) {
            throw new IllegalArgumentException(
                    "Email subject must contain 1–200 characters without control characters");
        }
        if (body == null || body.isBlank() || body.length() > 100_000 || hasControl(body, true)) {
            throw new IllegalArgumentException(
                    "Email body must contain 1–100000 characters without unsupported control characters");
        }
        InternetAddress from = configuredSender();
        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);

            helper.setText(body, false);
            sender.send(message);
        } catch (MessagingException | RuntimeException ex) {
            throw new MailDeliveryException(classify(ex));
        }
    }

    private InternetAddress configuredSender() {
        try {
            var from = mailbox(properties.getUsername());
            if (missing(properties.getHost())
                    || missing(properties.getPassword())
                    || properties.getPort() == null
                    || properties.getPort() < 1
                    || properties.getPort() > 65535
                    || !"smtp".equals(properties.getProtocol())
                    || !enabled("mail.smtp.auth")
                    || !enabled("mail.smtp.starttls.enable")
                    || !enabled("mail.smtp.starttls.required")
                    || Boolean.parseBoolean(properties.getProperties().get("mail.debug"))) {
                throw new IllegalArgumentException();
            }
            return from;
        } catch (IllegalArgumentException ex) {
            throw new MailDeliveryException(MailDeliveryException.Failure.CONFIGURATION);
        }
    }

    private boolean enabled(String key) {
        return Boolean.parseBoolean(properties.getProperties().get(key));
    }

    private static boolean missing(String value) {
        return value == null || value.isBlank() || value.contains("${");
    }

    private static InternetAddress mailbox(String value) {
        if (missing(value) || value.length() > 254 || hasControl(value, false)) {
            throw new IllegalArgumentException("A single valid email address is required");
        }
        try {
            String address = value.strip();
            var parsed = new InternetAddress(address, true);
            parsed.validate();
            if (parsed.isGroup()
                    || parsed.getPersonal() != null
                    || !address.equals(parsed.getAddress())
                    || !address.contains("@")
                    || address.chars().anyMatch(c -> c > 127)) {
                throw new AddressException();
            }
            return parsed;
        } catch (AddressException ex) {
            throw new IllegalArgumentException("A single valid email address is required");
        }
    }

    private static boolean hasControl(String value, boolean body) {
        return value.chars()
                .anyMatch(
                        c ->
                                Character.isISOControl(c)
                                        && !(body && (c == '\r' || c == '\n' || c == '\t')));
    }

    private static MailDeliveryException.Failure classify(Throwable error) {
        var queue = new ArrayDeque<Throwable>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        queue.add(error);
        boolean connection = false;
        while (!queue.isEmpty() && seen.size() < 64) {
            var current = queue.remove();
            if (!seen.add(current)) continue;
            if (current instanceof MailAuthenticationException
                    || current instanceof AuthenticationFailedException) {
                return MailDeliveryException.Failure.AUTHENTICATION;
            }
            if (current instanceof IOException) connection = true;
            if (current.getCause() != null) queue.add(current.getCause());
            if (current instanceof MessagingException messaging
                    && messaging.getNextException() != null) {
                queue.add(messaging.getNextException());
            }
            if (current instanceof MailSendException sending) {
                for (Exception failure : sending.getFailedMessages().values()) queue.add(failure);
            }
        }
        return connection
                ? MailDeliveryException.Failure.CONNECTION
                : MailDeliveryException.Failure.DELIVERY;
    }
}
