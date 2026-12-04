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

@SpringBootApplication(
        exclude = org.springframework.boot.autoconfigure.batch.BatchAutoConfiguration.class)
public class SporthubApiApplication {
    private static final Set<String> DEV_KEYS =
            Set.of(
                    "DB_URL",
                    "DB_USERNAME",
                    "DB_PASSWORD",
                    "FRONTEND_ORIGIN",
                    "JWT_SECRET",
                    "JWT_EXPIRATION",
                    "AZURE_STORAGE_CONNECTION_STRING",
                    "AZURE_STORAGE_CONTAINER",
                    "PAYOS_ENABLED",
                    "PAYOS_CLIENT_ID",
                    "PAYOS_API_KEY",
                    "PAYOS_CHECKSUM_KEY",
                    "PAYOS_RETURN_URL",
                    "PAYOS_CANCEL_URL",
                    "GOOGLE_CLIENT_ID",
                    "MAPBOX_ACCESS_TOKEN",
                    "MAIL_USERNAME",
                    "MAIL_APP_PASSWORD",
                    "PASSWORD_RESET_HMAC_SECRET",
                    "PASSWORD_RESET_ENABLED",
                    "SUPPORT_EMAIL_ENABLED",
                    "DEMO_ACCOUNTS_ENABLED",
                    "DEMO_DEFAULT_PASSWORD",
                    "DEVELOPMENT_DEMO_SHARED_PASSWORD",
                    "DB_AUTO_MIGRATE_V11",
                    "DB_AUTO_MIGRATE_V13",
                    "DB_AUTO_MIGRATE_V15",
                    "TEAM_RANK_RUNTIME_ENABLED",
                    "LOCAL_V11_WORKFLOW_ENABLED");

    public static void main(String[] args) {
        var early = new StandardEnvironment();
        if (args.length > 0)
            early.getPropertySources().addFirst(new SimpleCommandLinePropertySource(args));
        var fresh = freshInstallInputs(early);
        var application = new SpringApplication(SporthubApiApplication.class);
        application.addInitializers(
                context -> verifyFreshInstallInputs(fresh, context.getEnvironment()));

        application.setDefaultProperties(
                developmentStartupDefaults(
                        early, devDotenvDefaults(early, SporthubApiApplication::readDevDotenv)));
        application.run(args);
    }

    static Map<String, Object> developmentStartupDefaults(
            Environment early, Map<String, Object> dotenv) {
        var defaults = new HashMap<String, Object>(dotenv);
        String profiles =
                early.getProperty(
                        "spring.profiles.active",
                        early.getProperty("spring.profiles.default", "dev"));
        if (!"dev".equals(profiles.strip())
                || early.containsProperty("spring.profiles.include")
                || early.containsProperty("spring.profiles.group.dev")
                || early.containsProperty("spring.profiles.group.dev[0]"))
            return Map.copyOf(defaults);
        for (String key :
                new String[] {
                    "sporthub.workflow.migrations.operation",
                    "sporthub.workflow.migrations.lineage",
                    "spring.flyway.target",
                    "sporthub.team.membership.migration-consent"
                }) if (early.containsProperty(key)) return Map.copyOf(defaults);
        java.util.function.Function<String, Boolean> flag =
                key ->
                        early.getProperty(
                                key,
                                Boolean.class,
                                Boolean.parseBoolean(
                                        String.valueOf(dotenv.getOrDefault(key, false))));
        if (com.sporthub.config.RankDemoMode.enabled(early)
                || flag.apply("sporthub.development.v12-application")
                || flag.apply("sporthub.development.v12-startup-test")
                || flag.apply("LOCAL_V12_STARTUP_TEST")
                || flag.apply("sporthub.development.auto-migrate-v11")
                || flag.apply("DB_AUTO_MIGRATE_V11")) return Map.copyOf(defaults);
        if (flag.apply("sporthub.development.auto-migrate-v15")
                || flag.apply("DB_AUTO_MIGRATE_V15")) {
            boolean runtime =
                    early.getProperty(
                            "sporthub.development.team-rank-runtime",
                            Boolean.class,
                            early.getProperty(
                                    "TEAM_RANK_RUNTIME_ENABLED",
                                    Boolean.class,
                                    Boolean.parseBoolean(
                                            String.valueOf(
                                                    dotenv.getOrDefault(
                                                            "TEAM_RANK_RUNTIME_ENABLED", false)))));
            if (runtime) defaults.put("sporthub.batch.enabled", true);
            return Map.copyOf(defaults);
        }
        boolean latest =
                early.getProperty(
                        "sporthub.development.auto-migrate-v13",
                        Boolean.class,
                        early.getProperty(
                                "DB_AUTO_MIGRATE_V13",
                                Boolean.class,
                                Boolean.parseBoolean(
                                        String.valueOf(
                                                dotenv.getOrDefault(
                                                        "DB_AUTO_MIGRATE_V13", true)))));
        if (!latest) return Map.copyOf(defaults);
        defaults.putIfAbsent("DB_AUTO_MIGRATE_V13", true);
        defaults.putIfAbsent("TEAM_RANK_RUNTIME_ENABLED", true);
        boolean runtime =
                early.getProperty(
                        "sporthub.development.team-rank-runtime",
                        Boolean.class,
                        early.getProperty(
                                "TEAM_RANK_RUNTIME_ENABLED",
                                Boolean.class,
                                Boolean.parseBoolean(
                                        String.valueOf(
                                                defaults.get("TEAM_RANK_RUNTIME_ENABLED")))));
        if (runtime) defaults.put("sporthub.batch.enabled", true);
        return Map.copyOf(defaults);
    }

    static Map<String, Object> devDotenvDefaults(
            Environment early, Supplier<Map<String, Object>> source) {
        if (com.sporthub.config.RankDemoMode.enabled(early)) return Map.of();
        if (early.getProperty("sporthub.development.v12-application", Boolean.class, false))
            return Map.of();
        if (early.getProperty(
                "sporthub.development.v12-startup-test",
                Boolean.class,
                early.getProperty("LOCAL_V12_STARTUP_TEST", Boolean.class, false))) return Map.of();
        if (!freshInstallInputs(early).isEmpty()) return Map.of();
        String profiles = early.getProperty("spring.profiles.active");
        if (profiles == null || profiles.isBlank())
            profiles = early.getProperty("spring.profiles.default", "dev");

        boolean bookingMigration =
                "migrate".equals(profiles.strip())
                        && early.getProperty(
                                "sporthub.booking.parity-migration", Boolean.class, false)
                        && early.getProperty("sporthub.migration.schema", "")
                                .matches(
                                        "(?:sporthub_j2ee_test_parity_|sporthub_dev_booking_)[a-z0-9_]+")
                        && early.containsProperty("sporthub.migration.server-uuid");
        if ((!Set.of("dev", "runtime").contains(profiles.strip()) && !bookingMigration)
                || early.containsProperty("sporthub.team.membership.migration-consent")
                || early.containsProperty("spring.profiles.include")
                || early.containsProperty("spring.profiles.group.dev")
                || early.containsProperty("spring.profiles.group.dev[0]")) return Map.of();
        var defaults = new HashMap<String, Object>();
        var developmentSwitches =
                Set.of(
                        "DEMO_ACCOUNTS_ENABLED",
                        "DEMO_DEFAULT_PASSWORD",
                        "DEVELOPMENT_DEMO_SHARED_PASSWORD",
                        "DB_AUTO_MIGRATE_V11",
                        "DB_AUTO_MIGRATE_V13",
                        "DB_AUTO_MIGRATE_V15",
                        "TEAM_RANK_RUNTIME_ENABLED",
                        "LOCAL_V11_WORKFLOW_ENABLED");
        boolean development = "dev".equals(profiles.strip());
        source.get()
                .forEach(
                        (key, value) -> {
                            if (DEV_KEYS.contains(key)
                                    && value != null
                                    && (development || !developmentSwitches.contains(key)))
                                defaults.put(key, value);
                        });
        return Map.copyOf(defaults);
    }

    private static final String MIGRATIONS = "sporthub.workflow.migrations.";
    private static final String FRESH_OPERATION = "INSTALL_FRESH_V1_V11";

    static Map<String, String> freshInstallInputs(Environment env) {
        String operation = env.getProperty(MIGRATIONS + "operation");
        if (env.getProperty(
                "sporthub.development.auto-migrate-v11",
                Boolean.class,
                env.getProperty("DB_AUTO_MIGRATE_V11", Boolean.class, false))) {
            if (operation != null)
                throw new IllegalStateException("AUTO_DEV_MODE_CONFLICTS_WITH_LEGACY_OPERATION");
            return Map.of();
        }
        if (operation == null) {
            if ("11".equals(env.getProperty(MIGRATIONS + "lineage"))
                    || "11".equals(env.getProperty("spring.flyway.target")))
                throw new IllegalStateException("FRESH_OPERATION_MUST_BE_EXPLICIT_BEFORE_DOTENV");
            return Map.of();
        }
        if ("UPGRADE_LOCAL_V6_V11".equals(operation)) return Map.of();
        if (!FRESH_OPERATION.equals(operation))
            throw new IllegalStateException("AMBIGUOUS_FRESH_OPERATION_BEFORE_DOTENV");
        var keys = new java.util.ArrayList<String>();
        for (String name :
                new String[] {
                    "operation",
                    "lineage",
                    "consent",
                    "fresh-install-approved",
                    "approved-schema",
                    "approved-server-uuid",
                    "approved-server-port",
                    "approved-mysql-version",
                    "migrator-definer"
                }) keys.add(MIGRATIONS + name);
        for (int i = 1; i <= 11; i++) keys.add(MIGRATIONS + "approved-v" + i + "-sha256");
        keys.add("spring.flyway.target");
        for (String key :
                new String[] {
                    "DB_URL", "DB_USERNAME", "spring.datasource.url", "spring.datasource.username"
                }) if (env.containsProperty(key)) keys.add(key);
        var inputs = new HashMap<String, String>();
        for (String key : keys) {
            String value = env.getProperty(key);
            if (value == null || value.isBlank() || value.contains("${"))
                throw new IllegalStateException("MISSING_EXPLICIT_FRESH_INPUT:" + key);
            if (env instanceof org.springframework.core.env.ConfigurableEnvironment configured) {
                for (var properties : configured.getPropertySources()) {
                    Object supplied = properties.getProperty(key);
                    if (supplied != null
                            && !value.equals(
                                    env.resolveRequiredPlaceholders(String.valueOf(supplied))))
                        throw new IllegalStateException("CONFLICTING_FRESH_INPUT:" + key);
                }
            }
            inputs.put(key, value);
        }

        for (String[] aliases :
                new String[][] {
                    {"spring.datasource.url", "DB_URL"},
                    {"spring.datasource.username", "DB_USERNAME"}
                }) {
            String direct = inputs.remove(aliases[0]), external = inputs.remove(aliases[1]);
            if (direct != null && external != null && !direct.equals(external))
                throw new IllegalStateException("CONFLICTING_FRESH_DATASOURCE_INPUT");
            String value = direct == null ? external : direct;
            if (value == null)
                throw new IllegalStateException("MISSING_EXPLICIT_FRESH_DATASOURCE_INPUT");
            inputs.put(aliases[0], value);
        }
        if (!"11".equals(inputs.get(MIGRATIONS + "lineage"))
                || !"11".equals(inputs.get("spring.flyway.target"))
                || !"true".equals(inputs.get(MIGRATIONS + "fresh-install-approved"))
                || !"INSTALL_FRESH_V1_V11_ON_APPROVED_EMPTY_TARGET"
                        .equals(inputs.get(MIGRATIONS + "consent")))
            throw new IllegalStateException("INVALID_FRESH_APPROVAL_BEFORE_DOTENV");
        return Map.copyOf(inputs);
    }

    static void verifyFreshInstallInputs(Map<String, String> early, Environment effective) {
        if (!early.equals(freshInstallInputs(effective)))
            throw new IllegalStateException(
                    "FRESH_INSTALL_INPUTS_CHANGED_AFTER_EARLY_CONFIGURATION");
    }

    private static Map<String, Object> readDevDotenv() {

        if (!Files.isRegularFile(Path.of(".env"))) return Map.of();
        try {
            var defaults = new HashMap<String, Object>();
            Dotenv.configure()
                    .directory(".")
                    .filename(".env")
                    .ignoreIfMissing()
                    .ignoreIfMalformed()
                    .load()
                    .entries()
                    .forEach(
                            entry -> {
                                if (DEV_KEYS.contains(entry.getKey()))
                                    defaults.put(entry.getKey(), entry.getValue());
                            });
            return defaults;
        } catch (RuntimeException failure) {
            throw new IllegalStateException(
                    "Development .env could not be loaded; provider details withheld");
        }
    }
}
