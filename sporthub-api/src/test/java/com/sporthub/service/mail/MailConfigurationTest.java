package com.sporthub.service.mail;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class MailConfigurationTest {
    private final ApplicationContextRunner context =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                    .withUserConfiguration(SmtpMailService.class)
                    .withPropertyValues(
                            "MAIL_USERNAME=sender@example.invalid",
                            "MAIL_APP_PASSWORD=synthetic-config-credential");

    @Test
    void bootBindsLocalPlaceholderNamesToGmailStarttlsWithoutConnecting() {
        context.run(
                ctx -> {
                    assertNull(ctx.getStartupFailure());
                    assertInstanceOf(SmtpMailService.class, ctx.getBean(MailService.class));
                    var sender = (JavaMailSenderImpl) ctx.getBean(JavaMailSender.class);
                    assertEquals("smtp.gmail.com", sender.getHost());
                    assertEquals(587, sender.getPort());
                    assertEquals("sender@example.invalid", sender.getUsername());
                    assertEquals("synthetic-config-credential", sender.getPassword());
                    var config = ctx.getBean(MailProperties.class);
                    for (String key :
                            new String[] {
                                "mail.smtp.auth",
                                "mail.smtp.starttls.enable",
                                "mail.smtp.starttls.required"
                            }) assertEquals("true", config.getProperties().get(key));
                    for (String key :
                            new String[] {
                                "mail.smtp.connectiontimeout",
                                "mail.smtp.timeout",
                                "mail.smtp.writetimeout"
                            }) assertEquals("5000", config.getProperties().get(key));
                    assertEquals("false", config.getProperties().get("mail.debug"));
                    assertEquals(
                            "false",
                            ctx.getEnvironment().getProperty("spring.mail.test-connection"));
                });
    }

    @Test
    void missingLocalCredentialsDoNotPreventStartupAndFailBeforeNetwork() {
        context.withPropertyValues("MAIL_USERNAME=", "MAIL_APP_PASSWORD=")
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            var error =
                                    assertThrows(
                                            MailDeliveryException.class,
                                            () ->
                                                    ctx.getBean(MailService.class)
                                                            .sendText(
                                                                    "to@example.invalid",
                                                                    "Subject",
                                                                    "Body"));
                            assertEquals(
                                    MailDeliveryException.Failure.CONFIGURATION,
                                    error.getFailure());
                        });
    }
}
