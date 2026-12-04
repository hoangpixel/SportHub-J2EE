package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

class PortableDevelopmentGuardTest {
    MockEnvironment env() {
        var env =
                new MockEnvironment()
                        .withProperty(
                                "spring.datasource.url",
                                "jdbc:mysql://localhost:3306/sporthub_dev_alice?connectionTimeZone=UTC")
                        .withProperty("spring.datasource.username", "root")
                        .withProperty("spring.datasource.password", "synthetic-runtime-only")
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true");
        env.setActiveProfiles("dev");
        return env;
    }

    List<PortableDevelopmentGuard.Applied> history(int count) {
        var rows = new ArrayList<PortableDevelopmentGuard.Applied>();
        int i = 0;
        for (var e : RuntimeMigrationManifest.load(env()).entrySet()) {
            if (i++ == count) break;
            rows.add(
                    new PortableDevelopmentGuard.Applied(
                            "" + i,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(e.getKey(), e.getValue()),
                            true,
                            "SQL"));
        }
        return rows;
    }

    @Test
    void localRootAllowedButOwnerRemoteAndMixedProfilesReject() {
        assertEquals("sporthub_dev_alice", PortableDevelopmentGuard.configured(env()).schema());
        for (String url :
                List.of(
                        "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026",
                        "jdbc:mysql://remote:3306/sporthub_dev_alice",
                        "jdbc:mysql://localhost:3306/sporthub_dev_alice?createDatabaseIfNotExist=true")) {
            var e = env().withProperty("spring.datasource.url", url);
            assertThrows(IllegalStateException.class, () -> PortableDevelopmentGuard.configured(e));
        }
        var missing = env().withProperty("spring.datasource.password", "");
        assertThrows(
                IllegalStateException.class, () -> PortableDevelopmentGuard.configured(missing));
        var mixed = env();
        mixed.setActiveProfiles("dev", "prod");
        assertThrows(IllegalStateException.class, () -> PortableDevelopmentGuard.configured(mixed));
        var same = env().withProperty("spring.flyway.user", "app_alice");
        assertThrows(IllegalStateException.class, () -> PortableDevelopmentGuard.configured(same));
    }

    @Test
    void freshSelectsAllSixAndKnownV6IsValidationOnly() {
        var sources = RuntimeMigrationManifest.load(env());
        assertEquals(
                PortableDevelopmentGuard.Plan.FRESH,
                PortableDevelopmentGuard.plan(List.of(), 0, sources, false));
        assertEquals(
                PortableDevelopmentGuard.Plan.VALIDATE,
                PortableDevelopmentGuard.plan(history(6), 40, sources, false));
        var flyway = mock(Flyway.class);
        var result = new MigrateResult("9.22.3", "sporthub_dev_alice", null);
        result.migrationsExecuted = 6;
        when(flyway.migrate()).thenReturn(result);
        PortableDevelopmentGuard.executePlan(PortableDevelopmentGuard.Plan.FRESH, flyway);
        verify(flyway, times(1)).migrate();
        verify(flyway).validate();
        clearInvocations(flyway);
        PortableDevelopmentGuard.executePlan(PortableDevelopmentGuard.Plan.VALIDATE, flyway);
        verify(flyway, never()).migrate();
        verify(flyway).validate();
    }

    @Test
    void existingV4RequiresExplicitUpgradeAndUnknownOrCorruptHistoryRejects() {
        var sources = RuntimeMigrationManifest.load(env());
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(history(4), 0, sources, false));
        assertEquals(
                PortableDevelopmentGuard.Plan.UPGRADE_V4,
                PortableDevelopmentGuard.plan(history(4), 0, sources, true));
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(List.of(), 1, sources, true));
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(history(2), 0, sources, true));
        var rows = history(5);
        rows.set(
                0,
                new PortableDevelopmentGuard.Applied("1", "V1__core_schema.sql", 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(rows, 0, sources, true));
    }

    @Test
    void ambiguousMigrationFailureNeverRetriesOrRepairs() {
        var flyway = mock(Flyway.class);
        when(flyway.migrate()).thenThrow(new IllegalStateException("synthetic failure"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        PortableDevelopmentGuard.executePlan(
                                PortableDevelopmentGuard.Plan.FRESH, flyway));
        verify(flyway, times(1)).migrate();
        verify(flyway, never()).repair();
        verify(flyway, never()).clean();
        verify(flyway, never()).baseline();
        verify(flyway, never()).validate();
    }

    @Test
    void profileSourceUsesFourPrivateVariablesAndSharedDatasourceNoEmbeddedPassword()
            throws Exception {
        var props = new Properties();
        for (String file : new String[] {"application.properties", "application-dev.properties"})
            try (var in = Files.newInputStream(Path.of("src/main/resources/" + file))) {
                props.load(in);
            }
        String dollar = String.valueOf((char) 36);
        assertEquals(dollar + "{DB_USERNAME}", props.getProperty("spring.datasource.username"));
        assertNull(props.getProperty("spring.flyway.user"));
        assertNull(props.getProperty("spring.flyway.password"));
        assertNull(props.getProperty("spring.flyway.url"));
        assertEquals(dollar + "{JWT_SECRET}", props.getProperty("jwt.secret"));
        assertEquals(dollar + "{DB_PASSWORD}", props.getProperty("spring.datasource.password"));
        assertEquals(
                dollar + "{DEMO_ACCOUNTS_ENABLED:false}",
                props.getProperty("app.demo-accounts.enabled"));
        assertEquals("true", props.getProperty("sporthub.team.membership.enabled"));
        assertEquals("false", props.getProperty("sporthub.rank.seasons.enabled"));
        var resolved = new MockEnvironment();
        resolved.setDefaultProfiles("dev");
        resolved.getPropertySources()
                .addFirst(
                        new org.springframework.core.env.PropertiesPropertySource(
                                "dev-settings", props));
        resolved.getPropertySources()
                .addFirst(
                        new org.springframework.core.env.MapPropertySource(
                                "private-test-input",
                                Map.of(
                                        "DB_URL",
                                        "jdbc:mysql://localhost:3306/sporthub_dev_alice?connectionTimeZone=UTC",
                                        "DB_USERNAME",
                                        "root",
                                        "DB_PASSWORD",
                                        "synthetic-runtime-only")));
        assertEquals("sporthub_dev_alice", PortableDevelopmentGuard.configured(resolved).schema());
        assertFalse(
                resolved.getProperty(
                        "sporthub.development.upgrade-v4-approved", Boolean.class, true));
        assertFalse(resolved.getProperty("app.demo-accounts.enabled", Boolean.class, true));
    }

    @Test
    void defaultDevIsGuardedAndOtherProfilesCannotBorrowPortableApproval() throws Exception {
        var defaults = env();
        defaults.setActiveProfiles();
        defaults.setDefaultProfiles("dev");
        assertEquals("sporthub_dev_alice", PortableDevelopmentGuard.configured(defaults).schema());
        var production = env();
        production.setActiveProfiles("production");
        assertFalse(PortableDevelopmentGuard.active(production));
        var common = new Properties();
        try (var in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            common.load(in);
        }
        assertEquals("dev", common.getProperty("spring.profiles.default"));
        assertFalse(Files.exists(Path.of("src/main/resources/application-local-dev.properties")));
    }

    @Test
    void portableDevWithDemoDisabledDoesNotTouchDatabase() throws Exception {
        var ds = mock(javax.sql.DataSource.class);
        var runner =
                new com.sporthub.seeder.LocalDemoAccountStartup(
                        env(),
                        ds,
                        mock(org.springframework.transaction.PlatformTransactionManager.class),
                        mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                        mock(jakarta.validation.Validator.class),
                        mock(com.sporthub.service.AccountRankInitialization.class));
        runner.run();
        verifyNoInteractions(ds);
    }

    @Test
    void membershipVerifierStillChecksSchemaAndAcceptsIndependentPermissionManagementGrants() {
        var fixture = new MembershipIndependentRuntimeTest();
        var sources = MembershipMigrationManifest.load(env());
        var data = fixture.metadataFixture(sources);
        var grants = new ArrayList<Map<String, Object>>();
        for (var row : MembershipIndependentRuntimeTest.runtimeGrants()) {
            String value = (String) row.get("grant");
            value =
                    value.replace("sporthub\\_demo\\_acceptance\\_2026", "sporthub\\_dev\\_alice")
                            .replace("sporthub_demo_acceptance_2026", "sporthub_dev_alice");
            grants.add(Map.of("grant", value));
        }
        grants.clear();
        grants.add(
                Map.of(
                        "grant",
                        "GRANT SELECT, INSERT, UPDATE, DELETE, SHOW VIEW ON sporthub\\_dev\\_alice.* TO 'runtime'@'localhost'"));
        assertDoesNotThrow(
                () ->
                        MembershipSchemaVerifier.verify(
                                sql ->
                                        sql.startsWith("SHOW GRANTS")
                                                ? grants
                                                : fixture.metadataQuery(sql, data),
                                sources,
                                "sporthub_dev_alice"));
        data.get("triggers").clear();
        assertThrows(
                IllegalStateException.class,
                () ->
                        MembershipSchemaVerifier.verify(
                                sql ->
                                        sql.startsWith("SHOW GRANTS")
                                                ? grants
                                                : fixture.metadataQuery(sql, data),
                                sources,
                                "sporthub_dev_alice"));
    }

    @Test
    void targetCustomizerKeepsOwnerDefaultFourAndDevSix() {
        var config = new org.flywaydb.core.api.configuration.FluentConfiguration();
        var owner = new MockEnvironment();
        org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer customize =
                ReflectionTestUtils.invokeMethod(
                        new SafeFlywayConfiguration(), "membershipMigrationTarget", owner);
        customize.customize(config);
        assertEquals("4", config.getTarget().getVersion());
        customize =
                ReflectionTestUtils.invokeMethod(
                        new SafeFlywayConfiguration(), "membershipMigrationTarget", env());
        customize.customize(config);
        assertEquals("6", config.getTarget().getVersion());
    }

    @Test
    void localRootPrivilegesAreCheckedWithoutRequiringAdditionalAccounts() {
        assertTrue(
                PortableDevelopmentGuard.developmentPrivileges(
                                List.of(
                                        "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"),
                                "sporthub_dev_alice",
                                true,
                                true)
                        .contains("SUPER"));
        assertDoesNotThrow(
                () ->
                        PortableDevelopmentGuard.developmentPrivileges(
                                List.of(
                                        "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, TRIGGER, CREATE VIEW, SHOW VIEW, SUPER ON *.* TO 'root'@'localhost' WITH GRANT OPTION"),
                                "sporthub_dev_alice",
                                true,
                                true));
        assertThrows(
                IllegalStateException.class,
                () ->
                        PortableDevelopmentGuard.developmentPrivileges(
                                List.of("GRANT SELECT ON *.* TO 'root'@'localhost'"),
                                "sporthub_dev_alice",
                                true,
                                true));
        assertThrows(
                IllegalStateException.class,
                () ->
                        PortableDevelopmentGuard.developmentPrivileges(
                                List.of("GRANT ALL PRIVILEGES ON *.* TO 'app'@'localhost'"),
                                "sporthub_dev_alice",
                                false,
                                true));
    }

    @Test
    void rootMembershipVerifierStillRequiresActualPinnedMetadataAndNeverAppliesToProduction() {
        var fixture = new MembershipIndependentRuntimeTest();
        var sources = MembershipMigrationManifest.load(env());
        var data = fixture.metadataFixture(sources);
        var view = new HashMap<String, Object>(data.get("view").getFirst());
        view.put("DEFINER", "root@localhost");
        data.put("view", List.of(view));
        java.util.function.Function<String, List<Map<String, Object>>> query =
                sql -> {
                    if (sql.startsWith("SELECT CURRENT_USER"))
                        return List.of(Map.of("principal", "root@localhost", "roles", "NONE"));
                    if (sql.startsWith("SHOW GRANTS"))
                        return List.of(
                                Map.of(
                                        "grant",
                                        "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"));
                    return fixture.metadataQuery(sql, data);
                };
        assertDoesNotThrow(() -> MembershipSchemaVerifier.verifyDevelopment(env(), query, sources));
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verify(query, sources, "sporthub_dev_alice"));
        var production = env();
        production.setActiveProfiles("production");
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verifyDevelopment(production, query, sources));
        view.put("DEFINER", "unrelated@localhost");
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verifyDevelopment(env(), query, sources));
        view.put("DEFINER", "root@localhost");
        data.get("triggers").clear();
        assertThrows(
                IllegalStateException.class,
                () -> MembershipSchemaVerifier.verifyDevelopment(env(), query, sources));
    }

    @Test
    void exactHoangUrlWithIanaTimezonePassesWithoutChangingTheTargetOrHibernateUtc() {
        String url =
                "jdbc:mysql://localhost:3306/sporthub_dev_hoang?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh";
        var env =
                env().withProperty("spring.datasource.url", url)
                        .withProperty("spring.jpa.properties.hibernate.jdbc.time_zone", "UTC");
        var target = PortableDevelopmentGuard.configured(env);
        assertEquals(url, target.url());
        assertEquals("sporthub_dev_hoang", target.schema());
        assertEquals(3306, target.port());
        assertEquals("UTC", env.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone"));
        assertEquals(
                "sporthub_dev_hoang",
                PortableDevelopmentGuard.configured(
                                env.withProperty(
                                        "spring.datasource.url",
                                        url.replace("localhost", "127.0.0.1")))
                        .schema());
        for (String invalid :
                List.of(
                        url.replace("sporthub_dev_hoang", "sporthub_demo_acceptance_2026"),
                        url.replace("sporthub_dev_hoang", "production"),
                        url.replace("localhost", "remote"),
                        url.replace("localhost", "root@localhost"),
                        url + "#fragment",
                        url.replace("Asia/Ho_Chi_Minh", "Invalid/Timezone"),
                        url + "&createDatabaseIfNotExist=true")) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            PortableDevelopmentGuard.configured(
                                    env.withProperty("spring.datasource.url", invalid)));
        }
    }
}
