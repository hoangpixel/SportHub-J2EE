package com.sporthub.service.mail;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ConnectException;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

@ExtendWith(OutputCaptureExtension.class)
class SmtpMailServiceTest {
    private JavaMailSender sender;
    private MailProperties config;
    private SmtpMailService service;
    private MimeMessage message;
    private CapturedOutput output;

    @BeforeEach
    void setup(CapturedOutput output) {
        this.output = output;
        sender = mock(JavaMailSender.class);
        config = new MailProperties();
        config.setHost("smtp.gmail.com");
        config.setPort(587);
        config.setUsername("sender@example.invalid");
        config.setPassword("synthetic-unit-credential");
        config.getProperties()
                .putAll(
                        Map.of(
                                "mail.smtp.auth",
                                "true",
                                "mail.smtp.starttls.enable",
                                "true",
                                "mail.smtp.starttls.required",
                                "true"));
        service = new SmtpMailService(sender, config);
        message = new MimeMessage(Session.getInstance(new Properties()));
    }

    @Test
    void sendsExactlyOneUtf8TextMessageFromConfiguredAccount() throws Exception {
        when(sender.createMimeMessage()).thenReturn(message);
        service.sendText(
                "receiver@example.invalid", "Thông báo SportHub", "Xin chào\nNội dung thử nghiệm.");
        message.saveChanges();
        assertEquals("sender@example.invalid", message.getFrom()[0].toString());
        assertEquals("receiver@example.invalid", message.getAllRecipients()[0].toString());
        assertEquals(1, message.getAllRecipients().length);
        assertEquals("Thông báo SportHub", message.getSubject());
        assertTrue(message.isMimeType("text/plain"));
        assertTrue(message.getContentType().toLowerCase().contains("utf-8"));
        assertEquals("Xin chào\nNội dung thử nghiệm.", message.getContent());
        verify(sender).createMimeMessage();
        verify(sender).send(message);
        verifyNoMoreInteractions(sender);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                " ",
                "invalid",
                "a@example.invalid,b@example.invalid",
                "Name <a@example.invalid>",
                "list:a@example.invalid;",
                "a@example.invalid\r\nBcc:other@example.invalid",
                "a\u0000@example.invalid"
            })
    void rejectsInvalidOrMultipleRecipientsBeforeTransport(String to) {
        assertThrows(IllegalArgumentException.class, () -> service.sendText(to, "Subject", "Body"));
        verifyNoInteractions(sender);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "Bad\r\nBcc:x", "bad\u0000", "bad\t"})
    void rejectsInvalidSubjectBeforeTransport(String subject) {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.sendText("to@example.invalid", subject, "Body"));
        verifyNoInteractions(sender);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "bad\u0000", "bad\u0001"})
    void rejectsInvalidBodyBeforeTransport(String body) {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.sendText("to@example.invalid", "Subject", body));
        verifyNoInteractions(sender);
    }

    @Test
    void rejectsOversizedInputWithoutSending() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.sendText("to@example.invalid", "s".repeat(201), "Body"));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.sendText("to@example.invalid", "Subject", "b".repeat(100001)));
        verifyNoInteractions(sender);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"username", "password", "host", "port", "tls", "auth", "debug", "protocol"})
    void missingOrUnsafeConfigurationHasSafeTypedFailure(String field) {
        switch (field) {
            case "username" -> config.setUsername("");
            case "password" -> config.setPassword("");
            case "host" -> config.setHost("");
            case "port" -> config.setPort(0);
            case "tls" -> config.getProperties().put("mail.smtp.starttls.required", "false");
            case "auth" -> config.getProperties().put("mail.smtp.auth", "false");
            case "debug" -> config.getProperties().put("mail.debug", "true");
            case "protocol" -> config.setProtocol("invalid");
        }
        var error =
                assertThrows(
                        MailDeliveryException.class,
                        () -> service.sendText("to@example.invalid", "Subject", "Body"));
        assertEquals(MailDeliveryException.Failure.CONFIGURATION, error.getFailure());
        assertNull(error.getCause());
        verifyNoInteractions(sender);
    }

    @Test
    void classifiesAuthenticationWithoutRetainingSensitiveProviderException() {
        when(sender.createMimeMessage()).thenReturn(message);
        doThrow(new MailAuthenticationException("synthetic-private-value"))
                .when(sender)
                .send(any(MimeMessage.class));
        assertSafeFailure(MailDeliveryException.Failure.AUTHENTICATION);
    }

    @Test
    void classifiesConnectionFailureInsideMessagingNextException() {
        when(sender.createMimeMessage()).thenReturn(message);
        var nested =
                new MessagingException(
                        "synthetic-private-value", new ConnectException("synthetic-private-value"));
        doThrow(new MailSendException("synthetic-private-value", nested))
                .when(sender)
                .send(any(MimeMessage.class));
        assertSafeFailure(MailDeliveryException.Failure.CONNECTION);
    }

    @Test
    void inspectsFailedMessageMapWithoutExposingMessageOrContent() {
        when(sender.createMimeMessage()).thenReturn(message);
        doThrow(
                        new MailSendException(
                                Map.of(
                                        message,
                                        new jakarta.mail.AuthenticationFailedException(
                                                "synthetic-private-value"))))
                .when(sender)
                .send(any(MimeMessage.class));
        assertSafeFailure(MailDeliveryException.Failure.AUTHENTICATION);
    }

    @Test
    void classifiesUnspecifiedDeliveryFailureWithoutRetry() {
        when(sender.createMimeMessage()).thenReturn(message);
        doThrow(new MailSendException("synthetic-private-value"))
                .when(sender)
                .send(any(MimeMessage.class));
        assertSafeFailure(MailDeliveryException.Failure.DELIVERY);
        verify(sender, times(1)).send(message);
    }

    @Test
    void sanitizesFailureWhileCreatingMessage() {
        when(sender.createMimeMessage())
                .thenThrow(new IllegalStateException("synthetic-private-value"));
        assertSafeFailure(MailDeliveryException.Failure.DELIVERY);
    }

    private void assertSafeFailure(MailDeliveryException.Failure failure) {
        var error =
                assertThrows(
                        MailDeliveryException.class,
                        () ->
                                service.sendText(
                                        "to@example.invalid", "Private subject", "Private body"));
        assertEquals(failure, error.getFailure());
        assertNull(error.getCause());
        assertEquals(0, error.getSuppressed().length);
        var printed = new StringWriter();
        error.printStackTrace(new PrintWriter(printed));
        for (String privateValue :
                new String[] {
                    "synthetic-private-value",
                    "synthetic-unit-credential",
                    "to@example.invalid",
                    "Private body",
                    "Private subject"
                }) {
            assertFalse(printed.toString().contains(privateValue));
            assertFalse(output.getAll().contains(privateValue));
        }
    }
}
