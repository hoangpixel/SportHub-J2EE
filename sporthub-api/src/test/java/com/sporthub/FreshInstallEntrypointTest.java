package com.sporthub;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

class FreshInstallEntrypointTest {
    static final String P = "sporthub.workflow.migrations.";

    Map<String, Object> inputs() {
        var values = new HashMap<String, Object>();
        values.put(
                "DB_URL", "jdbc:mysql://localhost:3306/sporthub_dev_fresh?connectionTimeZone=UTC");
        values.put("DB_USERNAME", "root");
        values.put(P + "operation", "INSTALL_FRESH_V1_V11");
        values.put(P + "lineage", "11");
        values.put("spring.flyway.target", "11");
        values.put(P + "consent", "INSTALL_FRESH_V1_V11_ON_APPROVED_EMPTY_TARGET");
        values.put(P + "fresh-install-approved", "true");
        values.put(P + "approved-schema", "sporthub_dev_fresh");
        values.put(P + "approved-server-uuid", "00000000-0000-4000-8000-000000000001");
        values.put(P + "approved-server-port", "3306");
        values.put(P + "approved-mysql-version", "8.0.46");
        values.put(P + "migrator-definer", "root@localhost");
        for (int i = 1; i <= 11; i++) values.put(P + "approved-v" + i + "-sha256", "a".repeat(64));
        return values;
    }

    MockEnvironment env(Map<String, Object> values) {
        var e = new MockEnvironment();
        e.getPropertySources().addFirst(new MapPropertySource("external", values));
        return e;
    }

    @Test
    void completeFreshInputNeverInvokesDotenvSupplier() {
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                env(inputs()),
                                () -> {
                                    throw new AssertionError("DOTENV_FORBIDDEN");
                                })
                        .isEmpty());
    }

    @Test
    void actualMainNeverChecksOrReadsDotenvForFreshOperation() {
        String[] args =
                inputs().entrySet().stream()
                        .map(e -> "--" + e.getKey() + "=" + e.getValue())
                        .toArray(String[]::new);
        try (var files = mockStatic(Files.class);
                var dotenv = mockStatic(io.github.cdimascio.dotenv.Dotenv.class);
                var apps = mockConstruction(SpringApplication.class)) {
            SporthubApiApplication.main(args);
            files.verifyNoInteractions();
            dotenv.verifyNoInteractions();
            var app = apps.constructed().getFirst();
            verify(app).setDefaultProperties(Map.of());
            verify(app).addInitializers(any());
            verify(app).run(args);
        }
    }

    @Test
    void eachMissingApprovalRejectsWithoutDotenv() {
        for (String key : inputs().keySet()) {
            var values = inputs();
            values.remove(key);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            SporthubApiApplication.devDotenvDefaults(
                                    env(values),
                                    () -> {
                                        throw new AssertionError("DOTENV_FORBIDDEN");
                                    }),
                    key);
        }
    }

    @Test
    void malformedAndDuplicateOperationRejectBeforeFileChecks() {
        for (String operation :
                List.of(
                        "",
                        "INSTALL_FRESH_V1_V11,INSTALL_FRESH_V1_V11",
                        "install_fresh_v1_v11",
                        "UNKNOWN")) {
            var values = inputs();
            values.put(P + "operation", operation);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            SporthubApiApplication.devDotenvDefaults(
                                    env(values),
                                    () -> {
                                        throw new AssertionError();
                                    }));
        }
        var values = inputs();
        values.put(P + "consent", "wrong");
        assertThrows(
                IllegalStateException.class,
                () -> SporthubApiApplication.freshInstallInputs(env(values)));
    }

    @Test
    void cliJvmOsConflictsRejectEvenWhenPrecedenceWouldSelectOne() {
        for (String key :
                List.of(
                        P + "operation",
                        P + "approved-schema",
                        P + "approved-v11-sha256",
                        P + "approved-server-uuid",
                        "spring.flyway.target")) {
            var e = env(inputs());
            e.getPropertySources()
                    .addLast(new MapPropertySource("systemProperties", Map.of(key, "conflict")));
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            SporthubApiApplication.devDotenvDefaults(
                                    e,
                                    () -> {
                                        throw new AssertionError();
                                    }));
        }
    }

    @Test
    void osRelaxedPropertyNamesAreDetectedBeforeDotenv() {
        var os = new HashMap<String, Object>();
        inputs().forEach(
                        (key, value) ->
                                os.put(
                                        key.toUpperCase(Locale.ROOT)
                                                .replace('.', '_')
                                                .replace('-', '_'),
                                        value));
        var e = new MockEnvironment();
        e.getPropertySources()
                .addFirst(new SystemEnvironmentPropertySource("systemEnvironment", os));
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                e,
                                () -> {
                                    throw new AssertionError();
                                })
                        .isEmpty());
    }

    @Test
    void lateOrChangedOperationalConfigCannotAuthorizeFreshInstall() {
        assertThrows(
                IllegalStateException.class,
                () -> SporthubApiApplication.verifyFreshInstallInputs(Map.of(), env(inputs())));
        var before = SporthubApiApplication.freshInstallInputs(env(inputs()));
        var changed = inputs();
        changed.put(P + "approved-schema", "sporthub_dev_other");
        assertThrows(
                IllegalStateException.class,
                () -> SporthubApiApplication.verifyFreshInstallInputs(before, env(changed)));
        assertDoesNotThrow(
                () -> SporthubApiApplication.verifyFreshInstallInputs(before, env(inputs())));
    }

    @Test
    void datasourceAliasesAndLateRetargetingMustAgree() {
        var before = SporthubApiApplication.freshInstallInputs(env(inputs()));
        var later = env(inputs());
        later.getPropertySources()
                .addLast(
                        new MapPropertySource(
                                "application-dev.properties",
                                Map.of(
                                        "spring.datasource.url",
                                        "${DB_URL}",
                                        "spring.datasource.username",
                                        "${DB_USERNAME}")));
        assertDoesNotThrow(() -> SporthubApiApplication.verifyFreshInstallInputs(before, later));
        later.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "unexpected-target",
                                Map.of(
                                        "spring.datasource.url",
                                        "jdbc:mysql://localhost:3306/sporthub_dev_other")));
        assertThrows(
                IllegalStateException.class,
                () -> SporthubApiApplication.verifyFreshInstallInputs(before, later));
        var values = inputs();
        values.put("spring.datasource.username", "other");
        assertThrows(
                IllegalStateException.class,
                () -> SporthubApiApplication.freshInstallInputs(env(values)));
    }

    @Test
    void normalDevAndAcceptedTenKeepDotenvAllowlistAndOsPrecedence() {
        for (String lineage : List.of("7", "10")) {
            var e =
                    new MockEnvironment()
                            .withProperty(P + "lineage", lineage)
                            .withProperty("DB_URL", "synthetic-os-target");
            var values =
                    SporthubApiApplication.devDotenvDefaults(
                            e,
                            () ->
                                    Map.of(
                                            "DB_URL",
                                            "synthetic-dotenv-target",
                                            P + "operation",
                                            "INSTALL_FRESH_V1_V11"));
            assertEquals(Map.of("DB_URL", "synthetic-dotenv-target"), values);
            e.getPropertySources().addLast(new MapPropertySource("defaultProperties", values));
            assertEquals("synthetic-os-target", e.getProperty("DB_URL"));
            assertNull(e.getProperty(P + "operation"));
        }
    }

    @Test
    void explicitLocalUpgradeKeepsNormalDotenvButCannotAuthorizeFromDotenv() {
        var e =
                new MockEnvironment()
                        .withProperty(P + "operation", "UPGRADE_LOCAL_V6_V11")
                        .withProperty(P + "lineage", "11");
        var values =
                SporthubApiApplication.devDotenvDefaults(
                        e,
                        () ->
                                Map.of(
                                        "DB_URL",
                                        "synthetic-target",
                                        P + "local-upgrade-approved",
                                        "true"));
        assertEquals(Map.of("DB_URL", "synthetic-target"), values);
        assertDoesNotThrow(() -> SporthubApiApplication.verifyFreshInstallInputs(Map.of(), e));
        assertNull(e.getProperty(P + "local-upgrade-approved"));
    }

    @Test
    void singleAutoDevSwitchLoadsFromDotenvAndDoesNotRequireFreshApprovals() {
        var e = new MockEnvironment();
        var values =
                SporthubApiApplication.devDotenvDefaults(
                        e, () -> Map.of("DB_AUTO_MIGRATE_V11", "true", "DB_URL", "synthetic-url"));
        assertEquals("true", values.get("DB_AUTO_MIGRATE_V11"));
        e.getPropertySources().addLast(new MapPropertySource("defaultProperties", values));
        assertDoesNotThrow(() -> SporthubApiApplication.verifyFreshInstallInputs(Map.of(), e));
        e.setProperty(P + "operation", "INSTALL_FRESH_V1_V11");
        assertThrows(
                IllegalStateException.class, () -> SporthubApiApplication.freshInstallInputs(e));
    }

    @Test
    void localWorkflowOptInUsesDevAllowlistButCannotOverrideExternalFalse() {
        var e = new MockEnvironment().withProperty("LOCAL_V11_WORKFLOW_ENABLED", "false");
        var values =
                SporthubApiApplication.devDotenvDefaults(
                        e,
                        () ->
                                Map.of(
                                        "LOCAL_V11_WORKFLOW_ENABLED",
                                        "true",
                                        "DB_AUTO_MIGRATE_V11",
                                        "true"));
        assertEquals("true", values.get("LOCAL_V11_WORKFLOW_ENABLED"));
        e.getPropertySources().addLast(new MapPropertySource("defaultProperties", values));
        assertEquals("false", e.getProperty("LOCAL_V11_WORKFLOW_ENABLED"));
        assertEquals("true", e.getProperty("DB_AUTO_MIGRATE_V11"));
        var prod = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        assertTrue(
                SporthubApiApplication.devDotenvDefaults(
                                prod,
                                () -> {
                                    throw new AssertionError("NO_DOTENV_IN_PROD");
                                })
                        .isEmpty());
    }
}
