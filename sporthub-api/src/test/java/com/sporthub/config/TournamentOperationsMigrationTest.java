package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class TournamentOperationsMigrationTest {
    @Test
    void sourcesAdvanceSingleHistoryAndAcceptVerifiedSeventeenAsPredecessor() {
        var env = new MockEnvironment().withProperty("DB_AUTO_MIGRATE_V15", "true");
        var sources = DevelopmentV13Bootstrap.sources(env);
        assertEquals(22, DevelopmentV13Bootstrap.targetVersion(env));
        assertEquals(22, sources.size());
        var history = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int version = 0;
        for (var e : sources.entrySet()) {
            version++;
            history.add(
                    new SeasonRegistrationCandidate.Applied(
                            version,
                            Integer.toString(version),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, history.subList(0, 17)));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, history));
        assertDoesNotThrow(
                () ->
                        VenueMigration.history(
                                RuntimeMigrationSelection.sources(),
                                RuntimeMigrationSelection.repositorySources()
                                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                history));
        var corrupted = new ArrayList<>(history);
        var last = corrupted.removeLast();
        corrupted.add(
                new SeasonRegistrationCandidate.Applied(
                        19, "19", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.history(sources, corrupted));
        String sql = new String(TournamentOperationsMigration.source(), StandardCharsets.UTF_8);
        assertFalse(sql.contains("UPDATE matches"));
        assertFalse(sql.contains("DROP TRIGGER"));
        assertTrue(sql.contains("history is immutable"));
    }

    @Test
    void auditTriggerBodiesAreVerifiedAndUnknownOrMissingTriggersStillReject() {
        String sql = new String(TournamentOperationsMigration.source(), StandardCharsets.UTF_8);
        var matcher =
                java.util.regex.Pattern.compile(
                                "(?s)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON tournament_operation_events FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(sql);
        var rows = new ArrayList<Map<String, Object>>();
        while (matcher.find())
            rows.add(
                    Map.of(
                            "TRIGGER_NAME",
                            matcher.group(1),
                            "EVENT_MANIPULATION",
                            matcher.group(2),
                            "ACTION_TIMING",
                            "BEFORE",
                            "ACTION_STATEMENT",
                            matcher.group(3)));
        assertEquals(
                TournamentOperationsMigration.TRIGGERS,
                rows.stream()
                        .map(r -> r.get("TRIGGER_NAME"))
                        .collect(java.util.stream.Collectors.toSet()));
        assertDoesNotThrow(() -> TournamentOperationsMigration.verifyTriggers(q -> rows));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentOperationsMigration.verifyTriggers(q -> rows.subList(0, 1)));
        var extra = new ArrayList<>(rows);
        extra.add(Map.of("TRIGGER_NAME", "unknown_trigger"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentOperationsMigration.verifyTriggers(q -> extra));
        var modified = new ArrayList<>(rows);
        var row = new HashMap<>(modified.getFirst());
        row.put("ACTION_STATEMENT", "BEGIN SET @disabled=1; END");
        modified.set(0, row);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentOperationsMigration.verifyTriggers(q -> modified));
    }
}
