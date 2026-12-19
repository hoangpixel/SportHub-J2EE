package com.sporthub.service.mail;

import io.github.cdimascio.dotenv.Dotenv;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import java.util.Map;

@EnabledIfSystemProperty(named = "sporthub.mail.smoke", matches = "true")
class SmtpMailSmokeTest {
    @Test
    void sendsOneMessageToOwnerControlledRecipient() throws Exception {
        String recipient = System.getProperty("sporthub.mail.smoke.to", "");
        if (!Boolean.getBoolean("sporthub.mail.smoke.recipientControlled") || recipient.isBlank())
            throw new IllegalArgumentException(
                    "Smoke test requires an owner-controlled recipient and explicit confirmation");

        var dotenv = Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();
        var mailSettings =
                PropertiesLoaderUtils.loadProperties(
                        new ClassPathResource("application.properties"));
        var runner =
                new ApplicationContextRunner()
                        .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                        .withUserConfiguration(SmtpMailService.class)
                        .withInitializer(
                                ctx ->
                                        ctx.getEnvironment()
                                                .getPropertySources()
                                                .addFirst(
                                                        new MapPropertySource(
                                                                "manual-mail-only",
                                                                Map.of(
                                                                        "MAIL_USERNAME",
                                                                                System.getProperty(
                                                                                        "MAIL_USERNAME",
                                                                                        dotenv.get(
                                                                                                "MAIL_USERNAME",
                                                                                                "")),
                                                                        "MAIL_APP_PASSWORD",
                                                                                System.getProperty(
                                                                                        "MAIL_APP_PASSWORD",
                                                                                        dotenv.get(
                                                                                                "MAIL_APP_PASSWORD",
                                                                                                ""))))));
        for (String key : mailSettings.stringPropertyNames())
            if (key.startsWith("spring.mail."))
                runner = runner.withPropertyValues(key + "=" + mailSettings.getProperty(key));
        runner.run(
                ctx -> {
                    if (ctx.getStartupFailure() != null)
                        throw new MailDeliveryException(
                                MailDeliveryException.Failure.CONFIGURATION);
                    ctx.getBean(MailService.class)
                            .sendText(
                                    recipient,
                                    "SportHub SMTP smoke test",
                                    "SportHub Gmail SMTP text delivery verification. No account action is required.");
                });
    }
}
