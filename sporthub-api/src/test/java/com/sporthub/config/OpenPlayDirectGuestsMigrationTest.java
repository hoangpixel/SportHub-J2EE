package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class OpenPlayDirectGuestsMigrationTest {
    @Test
    void singleHistoryAcceptsVerifiedEighteenAndNineteenButRejectsCorruption() {
        var env = new MockEnvironment().withProperty("DB_AUTO_MIGRATE_V15", "true");
        var sources = DevelopmentV13Bootstrap.sources(env);
        assertEquals(22, sources.size());
        assertEquals(22, DevelopmentV13Bootstrap.targetVersion(env));
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int rank = 0;
        for (var e : sources.entrySet()) {
            rank++;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            rank,
                            Integer.toString(rank),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, facts.subList(0, 18)));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, facts));
        assertDoesNotThrow(
                () ->
                        VenueMigration.history(
                                RuntimeMigrationSelection.sources(),
                                RuntimeMigrationSelection.repositorySources()
                                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                facts));
        var old = facts.removeLast();
        facts.add(
                new SeasonRegistrationCandidate.Applied(
                        19, "19", old.script(), old.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, facts));
        String sql = new String(OpenPlayDirectGuestsMigration.source(), StandardCharsets.UTF_8);
        assertTrue(sql.contains("uq_op_guest_active_phone"));
        assertTrue(sql.contains("uq_op_guest_command"));
        assertFalse(sql.contains("ALTER TABLE matches"));
        assertFalse(sql.contains("DROP"));
    }
}
