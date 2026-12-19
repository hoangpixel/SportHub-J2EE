package com.sporthub;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.mock.env.MockEnvironment;

class SporthubApiApplicationTest {
    @Test
    void runtimeDotenvRetainsCredentialsButNeverDevelopmentV15Switches() {
        var env = new MockEnvironment().withProperty("spring.profiles.active", "runtime");
        var defaults =
                SporthubApiApplication.devDotenvDefaults(
                        env,
                        () ->
                                Map.of(
                                        "DB_AUTO_MIGRATE_V15",
                                        "true",
                                        "TEAM_RANK_RUNTIME_ENABLED",
                                        "true",
                                        "DEMO_ACCOUNTS_ENABLED",
                                        "true",
                                        "DB_USERNAME",
                                        "synthetic_runtime"));
        assertEquals(Map.of("DB_USERNAME", "synthetic_runtime"), defaults);
    }

    @Test
    void explicitV12StartupNeverLoadsDotenvOrLegacyTarget() {
        @SuppressWarnings("unchecked")
        Supplier<Map<String, Object>> source = mock(Supplier.class);
        for (String key :
                new String[] {"sporthub.development.v12-startup-test", "LOCAL_V12_STARTUP_TEST"}) {
            var env = new MockEnvironment().withProperty(key, "true");
            assertTrue(SporthubApiApplication.devDotenvDefaults(env, source).isEmpty());
        }
        verifyNoInteractions(source);
    }

    @Test
    void defaultDevLoadsOnlyTheFourCredentialKeysWithoutChangingProfiles() {
        var env = new MockEnvironment();
        var defaults =
                SporthubApiApplication.devDotenvDefaults(
                        env,
                        () ->
                                Map.of(
                                        "DB_URL",
                                        "synthetic-url",
                                        "DB_USERNAME",
                                        "synthetic-user",
                                        "DB_PASSWORD",
                                        "synthetic-password",
                                        "JWT_SECRET",
                                        "synthetic-key",
                                        "SPRING_PROFILES_ACTIVE",
                                        "production",
                                        "sporthub.team.membership.migration-consent",
                                        "not-authority"));
        assertEquals(4, defaults.size());
        assertEquals("synthetic-url", defaults.get("DB_URL"));
        assertFalse(defaults.containsKey("SPRING_PROFILES_ACTIVE"));
        assertNull(env.getProperty("DB_PASSWORD"));
    }

    @Test
    void explicitOsEnvironmentWinsOverDotenvDefaultsAndJvmPropertiesAreNotMutated() {
        var env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        env.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "systemEnvironment",
                                Map.of("DB_PASSWORD", "synthetic-os-password")));
        var defaults =
                SporthubApiApplication.devDotenvDefaults(
                        env,
                        () ->
                                Map.of(
                                        "DB_PASSWORD",
                                        "synthetic-file-password",
                                        "DB_USERNAME",
                                        "synthetic-file-user"));
        env.getPropertySources().addLast(new MapPropertySource("defaultProperties", defaults));
        assertEquals("synthetic-os-password", env.getProperty("DB_PASSWORD"));
        assertEquals("synthetic-file-user", env.getProperty("DB_USERNAME"));
    }

    @Test
    void productionOwnerMigrationAndMixedProfilesNeverEvenResolveDotenv() {
        @SuppressWarnings("unchecked")
        Supplier<Map<String, Object>> source = mock(Supplier.class);
        for (String profile :
                new String[] {"prod", "production", "local-e2e", "dev,prod", "dev,local-e2e"}) {
            assertTrue(
                    SporthubApiApplication.devDotenvDefaults(
                                    new MockEnvironment()
                                            .withProperty("spring.profiles.active", profile),
                                    source)
                            .isEmpty());
        }
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                new MockEnvironment()
                                        .withProperty("spring.profiles.default", "production"),
                                source)
                        .isEmpty());
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                new MockEnvironment()
                                        .withProperty(
                                                "sporthub.team.membership.migration-consent",
                                                "explicit"),
                                source)
                        .isEmpty());
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                new MockEnvironment()
                                        .withProperty("spring.profiles.include", "production"),
                                source)
                        .isEmpty());
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                new MockEnvironment()
                                        .withProperty("spring.profiles.group.dev", "production"),
                                source)
                        .isEmpty());
        verifyNoInteractions(source);
    }

    @Test
    void commandLineProfileOverridesEarlierSelectionBeforeReadingDotenv() {
        @SuppressWarnings("unchecked")
        Supplier<Map<String, Object>> source = mock(Supplier.class);
        var env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        env.getPropertySources()
                .addFirst(
                        new SimpleCommandLinePropertySource("--spring.profiles.active=production"));
        assertTrue(SporthubApiApplication.devDotenvDefaults(env, source).isEmpty());
        verifyNoInteractions(source);
    }

    @Test
    void dotenvSafeUrlResolvesThroughBothPropertiesFilesIntoTheRealGuard() throws Exception {
        String url =
                "jdbc:mysql://localhost:3306/sporthub_dev_hoang?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh";
        var env = new MockEnvironment();
        env.setDefaultProfiles("dev");
        var defaults =
                SporthubApiApplication.devDotenvDefaults(
                        env,
                        () ->
                                Map.of(
                                        "DB_URL",
                                        url,
                                        "DB_USERNAME",
                                        "root",
                                        "DB_PASSWORD",
                                        "synthetic-only",
                                        "JWT_SECRET",
                                        "synthetic-only"));
        env.getPropertySources().addLast(new MapPropertySource("defaultProperties", defaults));
        for (String file : new String[] {"application.properties", "application-dev.properties"}) {
            var props = new java.util.Properties();
            try (var in =
                    java.nio.file.Files.newInputStream(
                            java.nio.file.Path.of("src/main/resources/" + file))) {
                props.load(in);
            }
            env.getPropertySources()
                    .addFirst(
                            new org.springframework.core.env.PropertiesPropertySource(file, props));
        }
        assertEquals(url, env.getProperty("spring.datasource.url"));
        assertEquals(
                "sporthub_dev_hoang",
                com.sporthub.config.PortableDevelopmentGuard.configured(env).schema());
        assertEquals("UTC", env.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone"));
        env.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "explicit-environment",
                                Map.of(
                                        "DB_URL",
                                        "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026")));
        assertThrows(
                IllegalStateException.class,
                () -> com.sporthub.config.PortableDevelopmentGuard.configured(env));
    }

    @Test
    void optionalDemoDotenvSettingsResolveThroughDevPropertiesWithOsPrecedence() throws Exception {
        String synthetic = java.util.UUID.randomUUID() + "Aa!";
        var env = new MockEnvironment();
        env.setDefaultProfiles("dev");
        var defaults =
                SporthubApiApplication.devDotenvDefaults(
                        env,
                        () ->
                                Map.of(
                                        "DEMO_ACCOUNTS_ENABLED",
                                        "true",
                                        "DEMO_DEFAULT_PASSWORD",
                                        synthetic));
        env.getPropertySources().addLast(new MapPropertySource("defaultProperties", defaults));
        for (String file : new String[] {"application.properties", "application-dev.properties"}) {
            var props = new java.util.Properties();
            try (var in =
                    java.nio.file.Files.newInputStream(
                            java.nio.file.Path.of("src/main/resources/" + file))) {
                props.load(in);
            }
            env.getPropertySources()
                    .addFirst(
                            new org.springframework.core.env.PropertiesPropertySource(file, props));
        }
        assertTrue(env.getProperty("app.demo-accounts.enabled", Boolean.class, false));
        assertEquals(synthetic, env.getProperty("DEMO_DEFAULT_PASSWORD"));
        env.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "explicit-os",
                                Map.of(
                                        "DEMO_ACCOUNTS_ENABLED",
                                        "false",
                                        "DEMO_DEFAULT_PASSWORD",
                                        "synthetic-os-only")));
        assertFalse(env.getProperty("app.demo-accounts.enabled", Boolean.class, true));
        assertEquals("synthetic-os-only", env.getProperty("DEMO_DEFAULT_PASSWORD"));
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                new MockEnvironment()
                                        .withProperty("spring.profiles.active", "production"),
                                () -> {
                                    throw new AssertionError("must not load demo input");
                                })
                        .isEmpty());
    }

    @Test
    void originalVariableNamesResolveCommonMappingsWithoutDevServiceOverrides() throws Exception {
        var supplied = new java.util.HashMap<String, Object>();
        for (String key :
                new String[] {
                    "DB_URL",
                    "DB_USERNAME",
                    "DB_PASSWORD",
                    "JWT_SECRET",
                    "JWT_EXPIRATION",
                    "AZURE_STORAGE_CONNECTION_STRING",
                    "AZURE_STORAGE_CONTAINER",
                    "GOOGLE_CLIENT_ID",
                    "MAIL_USERNAME",
                    "MAIL_APP_PASSWORD",
                    "PASSWORD_RESET_HMAC_SECRET",
                    "PASSWORD_RESET_ENABLED",
                    "SUPPORT_EMAIL_ENABLED",
                    "DEMO_ACCOUNTS_ENABLED",
                    "DEMO_DEFAULT_PASSWORD",
                    "DEVELOPMENT_DEMO_SHARED_PASSWORD"
                }) supplied.put(key, "synthetic-" + key);
        supplied.put("PASSWORD_RESET_ENABLED", "false");
        supplied.put("SUPPORT_EMAIL_ENABLED", "false");
        supplied.put("DEMO_ACCOUNTS_ENABLED", "false");
        supplied.put("DEV_AZURE_STORAGE_CONNECTION_STRING", "obsolete");
        supplied.put("DEV_MAIL_USERNAME", "obsolete");
        supplied.put("DEV_MAIL_PASSWORD", "obsolete");
        supplied.put("DEV_DEMO_PASSWORD", "obsolete");
        var defaults =
                SporthubApiApplication.devDotenvDefaults(new MockEnvironment(), () -> supplied);
        assertEquals(16, defaults.size());
        var env = new MockEnvironment();
        env.getPropertySources().addLast(new MapPropertySource("defaultProperties", defaults));
        var common = new java.util.Properties();
        var dev = new java.util.Properties();
        try (var in =
                java.nio.file.Files.newInputStream(
                        java.nio.file.Path.of("src/main/resources/application.properties"))) {
            common.load(in);
        }
        try (var in =
                java.nio.file.Files.newInputStream(
                        java.nio.file.Path.of("src/main/resources/application-dev.properties"))) {
            dev.load(in);
        }
        env.getPropertySources()
                .addFirst(
                        new org.springframework.core.env.PropertiesPropertySource(
                                "common", common));
        env.getPropertySources()
                .addFirst(new org.springframework.core.env.PropertiesPropertySource("dev", dev));
        for (var mapping :
                Map.ofEntries(
                                Map.entry("spring.datasource.url", "DB_URL"),
                                Map.entry("jwt.secret", "JWT_SECRET"),
                                Map.entry("jwt.expiration", "JWT_EXPIRATION"),
                                Map.entry(
                                        "azure.storage.connection-string",
                                        "AZURE_STORAGE_CONNECTION_STRING"),
                                Map.entry(
                                        "azure.storage.container-name", "AZURE_STORAGE_CONTAINER"),
                                Map.entry("google.client-id", "GOOGLE_CLIENT_ID"),
                                Map.entry("spring.mail.username", "MAIL_USERNAME"),
                                Map.entry("spring.mail.password", "MAIL_APP_PASSWORD"),
                                Map.entry(
                                        "security.password-reset.hmac-secret",
                                        "PASSWORD_RESET_HMAC_SECRET"),
                                Map.entry("DEMO_DEFAULT_PASSWORD", "DEMO_DEFAULT_PASSWORD"),
                                Map.entry(
                                        "sporthub.development-demo.shared-password",
                                        "DEVELOPMENT_DEMO_SHARED_PASSWORD"))
                        .entrySet())
            assertEquals(supplied.get(mapping.getValue()), env.getProperty(mapping.getKey()));
        for (String key :
                new String[] {
                    "azure.storage.connection-string",
                    "spring.mail.username",
                    "spring.mail.password",
                    "app.demo-accounts.enabled",
                    "DEMO_DEFAULT_PASSWORD"
                }) assertFalse(dev.containsKey(key));
        assertFalse(env.getProperty("security.password-reset.enabled", Boolean.class, true));
        assertFalse(env.getProperty("notifications.support-email.enabled", Boolean.class, true));
        assertFalse(env.getProperty("app.demo-accounts.enabled", Boolean.class, true));
        env.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "explicit-os", Map.of("MAIL_USERNAME", "synthetic-os-mail")));
        assertEquals("synthetic-os-mail", env.getProperty("spring.mail.username"));
        env.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "systemProperties", Map.of("MAIL_USERNAME", "synthetic-jvm-mail")));
        assertEquals("synthetic-jvm-mail", env.getProperty("spring.mail.username"));
        env.getPropertySources()
                .addFirst(
                        new SimpleCommandLinePropertySource("--MAIL_USERNAME=synthetic-cli-mail"));
        assertEquals("synthetic-cli-mail", env.getProperty("spring.mail.username"));
    }
}
