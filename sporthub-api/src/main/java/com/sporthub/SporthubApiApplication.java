package com.sporthub;

import io.github.cdimascio.dotenv.Dotenv;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Environment;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;

@SpringBootApplication
public class SporthubApiApplication {
    private static final Set<String> DEV_KEYS = Set.of("DB_URL", "DB_USERNAME", "DB_PASSWORD",
        "JWT_SECRET", "JWT_EXPIRATION", "AZURE_STORAGE_CONNECTION_STRING", "AZURE_STORAGE_CONTAINER",
        "GOOGLE_CLIENT_ID", "MAIL_USERNAME", "MAIL_APP_PASSWORD", "PASSWORD_RESET_HMAC_SECRET",
        "PASSWORD_RESET_ENABLED", "SUPPORT_EMAIL_ENABLED", "DEMO_ACCOUNTS_ENABLED", "DEMO_DEFAULT_PASSWORD", "DEVELOPMENT_DEMO_SHARED_PASSWORD");

    public static void main(String[] args) {
        var early = new StandardEnvironment();
        if (args.length > 0) early.getPropertySources().addFirst(new SimpleCommandLinePropertySource(args));
        var application = new SpringApplication(SporthubApiApplication.class);
        // Lowest precedence: command line, JVM properties and OS environment always win.
        application.setDefaultProperties(devDotenvDefaults(early, SporthubApiApplication::readDevDotenv));
        application.run(args);
    }

    static Map<String, Object> devDotenvDefaults(Environment early, Supplier<Map<String, Object>> source) {
        String profiles = early.getProperty("spring.profiles.active");
        if (profiles == null || profiles.isBlank()) profiles = early.getProperty("spring.profiles.default", "dev");
        // No dotenv for owner migration paths, mixed profiles or production.
        if (!"dev".equals(profiles.strip()) || early.containsProperty("sporthub.team.membership.migration-consent")
            || early.containsProperty("spring.profiles.include") || early.containsProperty("spring.profiles.group.dev")
            || early.containsProperty("spring.profiles.group.dev[0]")) return Map.of();
        var defaults = new HashMap<String, Object>();
        source.get().forEach((key, value) -> { if (DEV_KEYS.contains(key) && value != null) defaults.put(key, value); });
        return Map.copyOf(defaults);
    }

    private static Map<String, Object> readDevDotenv() {
        // Normal invocation is from sporthub-api. Never search sibling/parent repositories.
        if (!Files.isRegularFile(Path.of(".env"))) return Map.of();
        try {
            var defaults = new HashMap<String, Object>();
            Dotenv.configure().directory(".").filename(".env").ignoreIfMissing().ignoreIfMalformed().load()
                .entries().forEach(entry -> { if (DEV_KEYS.contains(entry.getKey())) defaults.put(entry.getKey(), entry.getValue()); });
            return defaults;
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Development .env could not be loaded; provider details withheld");
        }
    }
}
