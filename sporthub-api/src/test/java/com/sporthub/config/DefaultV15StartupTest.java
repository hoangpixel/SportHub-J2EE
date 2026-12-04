package com.sporthub.config;

import com.sporthub.SporthubApiApplication;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultV15StartupTest {
    Map<String, Object> defaults(MockEnvironment env, Map<String, Object> dotenv) throws Exception {
        var method =
                SporthubApiApplication.class.getDeclaredMethod(
                        "developmentStartupDefaults", Environment.class, Map.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        var result = (Map<String, Object>) method.invoke(null, env, dotenv);
        return result;
    }

    MockEnvironment dev() throws Exception {
        var env =
                new MockEnvironment()
                        .withProperty(
                                "spring.datasource.url",
                                "jdbc:mysql://localhost:3306/nhom14?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true")
                        .withProperty("spring.datasource.username", "teamdev")
                        .withProperty("spring.datasource.password", "synthetic-offline-only")
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true")
                        .withProperty("spring.sql.init.mode", "never");
        env.setActiveProfiles("dev");
        env.getPropertySources()
                .addLast(new MapPropertySource("normal-main-defaults", defaults(env, Map.of())));
        return env;
    }

    List<SeasonRegistrationCandidate.Applied> facts(Map<String, byte[]> source) {
        var rows = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : source.entrySet())
            rows.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++i,
                            "" + i,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        return rows;
    }

    @Test
    void normalDevSelectsFifteenOnceOnExistingProviderWithoutAnyOptInOrConnection()
            throws Exception {
        var env = dev();
        assertTrue(DevelopmentV13Bootstrap.runtime(env));
        assertTrue(BatchSchemaVerifier.enabled(env));
        assertEquals(15, DevelopmentV13Bootstrap.target(env));
        var ds = mock(javax.sql.DataSource.class);
        var config = new RuntimeMigrationSelectionTest().config(env, ds);
        RuntimeMigrationSelection.requireSelection(env, config);
        assertEquals("15", config.getTarget().getVersion());
        var names =
                config.getResourceProvider().getResources("V", new String[] {".sql"}).stream()
                        .map(r -> r.getFilename())
                        .toList();
        assertEquals(15, names.size());
        assertEquals(1, names.stream().filter(BatchSchemaVerifier.SCRIPT::equals).count());
        verifyNoInteractions(ds);
    }

    @Test
    void selectedHistoryAcceptsEmptyAuthenticFourteenAndFifteenButRejectsDrift() throws Exception {
        var env = dev();
        var selected = DevelopmentV13Bootstrap.sources(env);
        var rows = facts(selected);
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(selected, List.of()));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(selected, rows.subList(0, 14)));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(selected, rows));
        assertEquals(15, selected.size());
        assertEquals(BatchSchemaVerifier.SCRIPT, new ArrayList<>(selected.keySet()).get(14));
        for (int n : new int[] {1, 7, 12})
            assertThrows(
                    IllegalStateException.class,
                    () -> DevelopmentV13Bootstrap.history(selected, rows.subList(0, n)));
        var bad = new ArrayList<>(rows);
        var last = bad.getLast();
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(selected, bad));
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", "V15__unknown.sql", last.checksum(), true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(selected, bad));
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", last.script(), last.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(selected, bad));
    }

    @Test
    void explicitLegacyModesAndProductionNeverReceiveLatestDefaults() throws Exception {
        for (String profile : List.of("prod", "production", "test", "dev,prod"))
            assertTrue(
                    defaults(
                                    new MockEnvironment()
                                            .withProperty("spring.profiles.active", profile),
                                    Map.of())
                            .isEmpty());
        for (var values :
                List.of(
                        Map.<String, Object>of("DB_AUTO_MIGRATE_V11", "true"),
                        Map.<String, Object>of("DB_AUTO_MIGRATE_V13", "false"),
                        Map.<String, Object>of("LOCAL_V12_STARTUP_TEST", "true")))
            assertEquals(values, defaults(new MockEnvironment(), values));
        for (String key :
                List.of(
                        "spring.flyway.target",
                        "sporthub.workflow.migrations.lineage",
                        "sporthub.workflow.migrations.operation"))
            assertTrue(
                    defaults(
                                    new MockEnvironment().withProperty(key, "synthetic-explicit"),
                                    Map.of())
                            .isEmpty());
        var disabled =
                defaults(
                        new MockEnvironment().withProperty("TEAM_RANK_RUNTIME_ENABLED", "false"),
                        Map.of());
        assertFalse(disabled.containsKey("sporthub.batch.enabled"));
    }

    @Test
    void externalOverridesRetainPrecedenceAndSeederStaysExplicit() throws Exception {
        var env = dev();
        assertNull(env.getProperty("DEMO_ACCOUNTS_ENABLED"));
        env.setProperty("sporthub.batch.enabled", "false");
        assertFalse(BatchSchemaVerifier.enabled(env));
        assertEquals(14, DevelopmentV13Bootstrap.target(env));
        assertFalse(defaults(new MockEnvironment(), Map.of()).containsKey("DEMO_ACCOUNTS_ENABLED"));
    }
}
