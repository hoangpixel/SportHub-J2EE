package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class AccountForwardHistoryTest {
    List<SeasonRegistrationCandidate.Applied> history() {
        var rows = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : DevelopmentV13Bootstrap.sources().entrySet())
            rows.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++i,
                            Integer.toString(i),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        return rows;
    }

    void verify(MockEnvironment env, List<SeasonRegistrationCandidate.Applied> rows) {
        LocalV11WorkflowConfiguration.verifyAccountHistory(
                env,
                RuntimeMigrationSelection.sources(),
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                rows);
    }

    List<SeasonRegistrationCandidate.Applied> batchHistory() {
        var rows = history();
        rows.add(
                new SeasonRegistrationCandidate.Applied(
                        15,
                        "15",
                        BatchSchemaVerifier.SCRIPT,
                        MembershipMigrationManifest.checksum(
                                BatchSchemaVerifier.SCRIPT,
                                new String(BatchSchemaVerifier.source(), StandardCharsets.UTF_8)),
                        true,
                        "SQL"));
        return rows;
    }

    MockEnvironment batchMode() {
        return new MockEnvironment()
                .withProperty("DB_AUTO_MIGRATE_V13", "true")
                .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                .withProperty("sporthub.batch.enabled", "true");
    }

    @Test
    void explicitBatchUsesCompleteFifteenAndDoesNotAcceptOnlyFourteen() {
        assertDoesNotThrow(() -> verify(batchMode(), batchHistory()));
        assertThrows(IllegalStateException.class, () -> verify(batchMode(), history()));
        assertThrows(
                IllegalStateException.class,
                () ->
                        verify(
                                batchMode().withProperty("sporthub.batch.enabled", "false"),
                                batchHistory()));
        assertThrows(
                IllegalStateException.class,
                () ->
                        verify(
                                batchMode().withProperty("TEAM_RANK_RUNTIME_ENABLED", "false"),
                                batchHistory()));
    }

    @Test
    void batchRejectsModifiedUnknownFailedDuplicateAndCorruptPrefix() {
        var env = batchMode();
        var original = batchHistory();
        var last = original.getLast();
        for (var invalid :
                List.of(
                        new SeasonRegistrationCandidate.Applied(
                                15, "15", last.script(), last.checksum() + 1, true, "SQL"),
                        new SeasonRegistrationCandidate.Applied(
                                15, "15", "V15__unknown.sql", last.checksum(), true, "SQL"),
                        new SeasonRegistrationCandidate.Applied(
                                15, "15", last.script(), last.checksum(), false, "SQL"))) {
            var rows = new ArrayList<>(original);
            rows.set(14, invalid);
            assertThrows(IllegalStateException.class, () -> verify(env, rows));
        }
        var duplicate = new ArrayList<>(original);
        duplicate.add(last);
        assertThrows(IllegalStateException.class, () -> verify(env, duplicate));
        var prefix = new ArrayList<>(original);
        var first = prefix.getFirst();
        prefix.set(
                0,
                new SeasonRegistrationCandidate.Applied(
                        1, "1", first.script(), first.checksum() + 1, true, "SQL"));
        assertThrows(IllegalStateException.class, () -> verify(env, prefix));
    }

    @Test
    void teamRuntimeAcceptsRealFourteenAndRejectsIncompleteOrCorruptHistory() {
        var env =
                new MockEnvironment()
                        .withProperty("DB_AUTO_MIGRATE_V13", "true")
                        .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true");
        var rows = history();
        assertDoesNotThrow(() -> verify(env, rows));
        assertThrows(IllegalStateException.class, () -> verify(env, rows.subList(0, 13)));
        var last = rows.getLast();
        rows.set(
                13,
                new SeasonRegistrationCandidate.Applied(
                        14, "14", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(IllegalStateException.class, () -> verify(env, rows));
    }

    @Test
    void legacyTwelveStillRequiresExactTwelveNotFourteen() {
        var rows = history();
        assertDoesNotThrow(() -> verify(new MockEnvironment(), rows.subList(0, 12)));
        assertThrows(IllegalStateException.class, () -> verify(new MockEnvironment(), rows));
    }
}
