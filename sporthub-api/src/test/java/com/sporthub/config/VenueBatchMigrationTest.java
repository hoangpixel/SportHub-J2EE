package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VenueBatchMigrationTest {
    private org.springframework.mock.env.MockEnvironment env() {
        return new DevelopmentV13BootstrapTest()
                .env()
                .withProperty("DB_AUTO_MIGRATE_V13", "false")
                .withProperty("DB_AUTO_MIGRATE_V15", "true")
                .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                .withProperty("sporthub.batch.enabled", "true");
    }

    @Test
    void venueAndStandaloneUseDifferentScriptsWithIdenticalBatchDdl() {
        var e = env();
        var ds = mock(javax.sql.DataSource.class);
        var config = FreshLineageInstallationGateTest.config(e, ds);
        assertEquals("30", config.getTarget().getVersion());
        RuntimeMigrationSelection.requireSelection(e, config);
        var sources = DevelopmentV13Bootstrap.sources(e);
        assertEquals(30, sources.size());
        assertTrue(sources.containsKey(VenueMigration.SCRIPT));
        assertFalse(sources.containsKey(BatchSchemaVerifier.SCRIPT));
        assertArrayEquals(BatchSchemaVerifier.source(), sources.get(VenueBatchMigration.SCRIPT));
        assertArrayEquals(VenueMigration.source(), sources.get(VenueMigration.SCRIPT));
        verifyNoInteractions(ds);
        e.setProperty("DB_AUTO_MIGRATE_V15", "false");
        e.setProperty("DB_AUTO_MIGRATE_V13", "true");
        assertEquals(15, DevelopmentV13Bootstrap.target(e));
        assertTrue(DevelopmentV13Bootstrap.sources(e).containsKey(BatchSchemaVerifier.SCRIPT));
    }

    @Test
    void upgradeKeepsExistingChecksumsAndRejectsDriftOrWrongLineage() {
        var sources = DevelopmentV13Bootstrap.sources(env());
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        for (var entry : sources.entrySet()) {
            int i = facts.size() + 1;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            i,
                            "" + i,
                            entry.getKey(),
                            MembershipMigrationManifest.checksum(
                                    entry.getKey(),
                                    new String(entry.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        for (int n : List.of(0, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30))
            assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, facts.subList(0, n)));
        VenueBatchMigration.history(
                RuntimeMigrationSelection.sources(),
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                facts.subList(0, 23));
        var bad = new ArrayList<>(facts);
        var v15 = bad.get(14);
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", BatchSchemaVerifier.SCRIPT, v15.checksum(), true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, bad));
        bad.set(14, v15);
        var last = bad.get(22);
        bad.set(
                22,
                new SeasonRegistrationCandidate.Applied(
                        23, "23", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, bad));
        var flyway = mock(org.flywaydb.core.Flyway.class);
        assertFalse(DevelopmentV13Bootstrap.validateIfComplete(flyway, 22, 23));
        verifyNoInteractions(flyway);
        assertTrue(DevelopmentV13Bootstrap.validateIfComplete(flyway, 23, 23));
        verify(flyway).validate();
        verify(flyway, never()).migrate();
    }
}
