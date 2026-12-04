package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class TournamentOperationsRuntimeMetadataTest {
    private static final String SQL =
            new String(TournamentOperationsMigration.source(), StandardCharsets.UTF_8);
    private static final String TRIGGER_PROJECTION =
            "SELECT TRIGGER_NAME,EVENT_MANIPULATION,ACTION_TIMING,ACTION_STATEMENT FROM ";
    private static final String TRIGGER_SCOPE =
            " WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='tournament_operation_events'";

    @Test
    void runtimeUsesMetadataViewAndDevelopmentKeepsUsingInformationSchema() {
        var rows = installedTriggers();
        assertDoesNotThrow(() -> TournamentOperationsMigration.verify(jdbc(rows, List.of()), true));
        assertDoesNotThrow(() -> TournamentOperationsMigration.verify(jdbc(List.of(), rows)));
        var rawInvisible = assertThrows(IllegalStateException.class,
                () -> TournamentOperationsMigration.verify(jdbc(rows, List.of())));
        assertEquals("V18_AUDIT_GUARDS_REQUIRED", rawInvisible.getMessage());
    }

    @Test
    void runtimeRejectsAMissingTriggerAndAChangedBody() {
        var rows = installedTriggers();
        var missing = assertThrows(IllegalStateException.class,
                () -> TournamentOperationsMigration.verify(jdbc(rows.subList(0, 1), rows), true));
        assertEquals("V18_AUDIT_GUARDS_REQUIRED", missing.getMessage());

        var modified = new ArrayList<>(rows);
        var changed = new HashMap<>(modified.getFirst());
        changed.put("ACTION_STATEMENT", "BEGIN SET @unexpected=1; END");
        modified.set(0, changed);
        var body = assertThrows(IllegalStateException.class,
                () -> TournamentOperationsMigration.verify(jdbc(modified, rows), true));
        assertEquals("V18_AUDIT_GUARD_BODY_CHANGED", body.getMessage());
    }

    private static List<Map<String, Object>> installedTriggers() {
        var matches = Pattern.compile("(?s)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON "
                + "tournament_operation_events FOR EACH ROW\\s*(.*?)\\$\\$").matcher(SQL);
        var rows = new ArrayList<Map<String, Object>>();
        while (matches.find()) {
            rows.add(Map.of("TRIGGER_NAME", matches.group(1), "EVENT_MANIPULATION", matches.group(2),
                    "ACTION_TIMING", "BEFORE", "ACTION_STATEMENT", matches.group(3)));
        }
        assertEquals(2, rows.size());
        return rows;
    }

    private static JdbcTemplate jdbc(List<Map<String, Object>> inView, List<Map<String, Object>> raw) {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'",
                Integer.class)).thenReturn(1);
        when(jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class)).thenReturn(List.of(
                "tournament_operation_events.reason varchar(500) NO - -",
                "tournament_operation_events.revision bigint NO - -",
                "tournament_operation_events.occurred_at datetime(6) NO - -"));
        var history = new ArrayList<Map<String, Object>>();
        for (int version = 1; version < 18; version++) {
            history.add(Map.of("installed_rank", version, "version", String.valueOf(version),
                    "script", "previous", "checksum", 0, "success", 1, "type", "SQL"));
        }
        var script = TournamentOperationsMigration.SCRIPT;
        history.add(Map.of("installed_rank", 18, "version", "18", "script", script,
                "checksum", MembershipMigrationManifest.checksum(script, SQL), "success", 1, "type", "SQL"));
        when(jdbc.queryForList(anyString())).thenAnswer(call -> switch ((String) call.getArgument(0)) {
            case "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank" -> history;
            case TRIGGER_PROJECTION + "sporthub_runtime_trigger_metadata" + TRIGGER_SCOPE -> inView;
            case TRIGGER_PROJECTION + "information_schema.TRIGGERS" + TRIGGER_SCOPE -> raw;
            default -> throw new AssertionError("Unexpected SQL path");
        });
        return jdbc;
    }
}
