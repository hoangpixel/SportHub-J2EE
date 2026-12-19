package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorkflowSchemaVerifierTest {
    static Map<String, byte[]> sources() throws Exception {
        var map = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((k, v) -> map.put(k, v.getBytes(StandardCharsets.UTF_8)));
        for (String name : List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9))
            map.put(
                    name,
                    Files.readAllBytes(
                            Path.of(
                                    "../docs/database/drafts/season-registration-v2/"
                                            + name.replace(".sql", ".READY-FOR-REVIEW.sql"))));
        return map;
    }

    static Map<String, Object> row(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }

    static final class Metadata {
        final Map<String, List<Map<String, Object>>> facts = new HashMap<>();
        final SortedMap<String, String> sources;
        final WorkflowSchemaModel model;

        Metadata() throws Exception {
            sources = SeasonRegistrationCandidate.inventory(sources());
            model = new WorkflowSchemaModel(sources);
            for (String key :
                    List.of(
                            "TABLES",
                            "COLUMNS",
                            "STATISTICS",
                            "KEY_COLUMN_USAGE",
                            "TABLE_CONSTRAINTS",
                            "TRIGGERS")) facts.put(key, new ArrayList<>());
            for (var entry : model.tables.entrySet()) {
                String name = entry.getKey();
                var table = entry.getValue();
                facts.get("TABLES")
                        .add(
                                row(
                                        "TABLE_NAME",
                                        name,
                                        "TABLE_TYPE",
                                        "BASE TABLE",
                                        "ENGINE",
                                        "InnoDB",
                                        "TABLE_COLLATION",
                                        "utf8mb4_0900_ai_ci"));
                int ordinal = 0;
                for (var c : table.columns.entrySet()) {
                    var v = c.getValue();
                    facts.get("COLUMNS")
                            .add(
                                    row(
                                            "TABLE_NAME",
                                            name,
                                            "COLUMN_NAME",
                                            c.getKey(),
                                            "ORDINAL_POSITION",
                                            ++ordinal,
                                            "COLUMN_TYPE",
                                            v.type().equals("boolean") ? "tinyint(1)" : v.type(),
                                            "IS_NULLABLE",
                                            v.nullable() ? "YES" : "NO",
                                            "EXTRA",
                                            v.extra(),
                                            "COLUMN_DEFAULT",
                                            v.defaultValue(),
                                            "COLLATION_NAME",
                                            v.collation(),
                                            "DATETIME_PRECISION",
                                            v.type().equals("datetime(6)") ? 6 : null,
                                            "GENERATION_EXPRESSION",
                                            v.generated()));
                }
                for (var k : table.keys.entrySet()) {
                    int i = 0;
                    for (String col : k.getValue().columns())
                        facts.get("STATISTICS")
                                .add(
                                        row(
                                                "TABLE_NAME",
                                                name,
                                                "INDEX_NAME",
                                                k.getKey(),
                                                "COLUMN_NAME",
                                                col,
                                                "SEQ_IN_INDEX",
                                                ++i,
                                                "NON_UNIQUE",
                                                k.getValue().unique() ? 0 : 1,
                                                "SUB_PART",
                                                null,
                                                "EXPRESSION",
                                                null,
                                                "INDEX_TYPE",
                                                "BTREE",
                                                "IS_VISIBLE",
                                                "YES"));
                }
                for (var fk : table.fks.entrySet()) {
                    var v = fk.getValue();
                    for (int i = 0; i < v.columns().size(); i++)
                        facts.get("KEY_COLUMN_USAGE")
                                .add(
                                        row(
                                                "TABLE_NAME",
                                                name,
                                                "CONSTRAINT_NAME",
                                                fk.getKey(),
                                                "COLUMN_NAME",
                                                v.columns().get(i),
                                                "ORDINAL_POSITION",
                                                i + 1,
                                                "REFERENCED_TABLE_SCHEMA",
                                                "sporthub_dev_fixture",
                                                "REFERENCED_TABLE_NAME",
                                                v.parent(),
                                                "REFERENCED_COLUMN_NAME",
                                                v.parentColumns().get(i),
                                                "UPDATE_RULE",
                                                "RESTRICT",
                                                "DELETE_RULE",
                                                "RESTRICT"));
                }
                for (var ck : table.checks.entrySet())
                    facts.get("TABLE_CONSTRAINTS")
                            .add(
                                    row(
                                            "TABLE_NAME",
                                            name,
                                            "CONSTRAINT_NAME",
                                            ck.getKey(),
                                            "ENFORCED",
                                            "YES",
                                            "CHECK_CLAUSE",
                                            ck.getValue()));
            }
            for (var tr : model.triggers)
                facts.get("TRIGGERS")
                        .add(
                                row(
                                        "TRIGGER_NAME",
                                        tr.name(),
                                        "EVENT_OBJECT_TABLE",
                                        tr.table(),
                                        "ACTION_TIMING",
                                        "BEFORE",
                                        "EVENT_MANIPULATION",
                                        tr.event(),
                                        "ACTION_STATEMENT",
                                        tr.body(),
                                        "ACTION_ORDER",
                                        tr.order()));
        }

        List<Map<String, Object>> query(String sql) {
            for (String key : facts.keySet())
                if (sql.contains("FROM information_schema." + key + " ")) return facts.get(key);
            throw new AssertionError("Unexpected query: " + sql);
        }

        void verify() {
            WorkflowSchemaVerifier.verifyObjects(this::query, sources, "sporthub_dev_fixture");
        }
    }

    @Test
    void allPinnedColumnsKeysFksChecksAndTriggerGroupsValidate() throws Exception {
        var metadata = new Metadata();
        metadata.verify();
        assertEquals(13, metadata.model.tables.values().stream().filter(t -> t.exact).count());
        assertTrue(
                metadata.model.triggers.stream()
                        .anyMatch(
                                t ->
                                        t.name().equals("tr_v2_season_period_immutable")
                                                && t.order() == 2));
    }

    @Test
    void officialEntryFkAndImmutableReceiptMetadataCannotBeWeakened() throws Exception {
        var m = new Metadata();
        var table = m.model.tables.get("tournament_official_entries");
        assertEquals(
                List.of("tournament_team_id", "tournament_id", "team_id"),
                table.fks.get("fk_v2_official_entry").columns());
        assertEquals(
                List.of("id", "tournament_id", "team_id"),
                table.fks.get("fk_v2_official_entry").parentColumns());
        assertTrue(table.keys.get("PRIMARY").unique());
        assertEquals(List.of("request_id"), table.keys.get("PRIMARY").columns());
        assertEquals(
                List.of("tournament_team_id"), table.keys.get("uk_v2_official_entry").columns());
        assertEquals(
                "tournament_approved_rosters", table.fks.get("fk_v2_official_snapshot").parent());
        assertEquals(
                "registration_workflow_commands", table.fks.get("fk_v2_official_approve").parent());
        var fk =
                m.facts.get("KEY_COLUMN_USAGE").stream()
                        .filter(r -> "fk_v2_official_entry".equals(r.get("CONSTRAINT_NAME")))
                        .findFirst()
                        .orElseThrow();
        fk.put("REFERENCED_COLUMN_NAME", "team_id");
        assertThrows(IllegalStateException.class, m::verify);
    }

    @Test
    void eachMissingMetadataCategoryFailsClosed() throws Exception {
        for (String kind :
                List.of(
                        "TABLES",
                        "COLUMNS",
                        "STATISTICS",
                        "KEY_COLUMN_USAGE",
                        "TABLE_CONSTRAINTS",
                        "TRIGGERS")) {
            var m = new Metadata();
            m.facts.get(kind).removeFirst();
            assertThrows(IllegalStateException.class, m::verify, kind);
        }
    }

    @Test
    void alteredTriggerBodyAndOrderRejected() throws Exception {
        var m = new Metadata();
        m.facts.get("TRIGGERS").getFirst().put("ACTION_STATEMENT", "BEGIN SELECT 1; END");
        assertThrows(IllegalStateException.class, m::verify);
        m = new Metadata();
        m.facts.get("TRIGGERS").getLast().put("ACTION_ORDER", 999);
        assertThrows(IllegalStateException.class, m::verify);
    }

    @Test
    void weakenedCheckAndCrossSchemaForeignKeyRejected() throws Exception {
        var m = new Metadata();
        m.facts.get("TABLE_CONSTRAINTS").getFirst().put("CHECK_CLAUSE", "1=1");
        assertThrows(IllegalStateException.class, m::verify);
        m = new Metadata();
        m.facts.get("KEY_COLUMN_USAGE").getFirst().put("REFERENCED_TABLE_SCHEMA", "another_db");
        assertThrows(IllegalStateException.class, m::verify);
    }

    @Test
    void extraTriggerNullableVersionAndWrongIndexRejected() throws Exception {
        var m = new Metadata();
        m.facts.get("TRIGGERS").add(new HashMap<>(m.facts.get("TRIGGERS").getFirst()));
        assertThrows(IllegalStateException.class, m::verify);
        m = new Metadata();
        m.facts.get("COLUMNS").stream()
                .filter(r -> "version".equals(r.get("COLUMN_NAME")))
                .findFirst()
                .orElseThrow()
                .put("IS_NULLABLE", "YES");
        assertThrows(IllegalStateException.class, m::verify);
        m = new Metadata();
        m.facts.get("STATISTICS").getFirst().put("NON_UNIQUE", 1);
        assertThrows(IllegalStateException.class, m::verify);
    }

    @Test
    void mysqlNormalizedExpressionsPreserveGroupingAndBinaryCase() {
        assertEquals(
                WorkflowSqlExpression.normalize("BINARY status IN ('ACTIVE','CLOSING')"),
                WorkflowSqlExpression.normalize(
                        "(cast(\u0060status\u0060 as char charset binary) in (_utf8mb4'ACTIVE',_utf8mb4'CLOSING'))"));
        assertEquals(
                WorkflowSqlExpression.normalize("CAST(version AS SIGNED)+1"),
                WorkflowSqlExpression.normalize("(cast(\u0060version\u0060 as signed) + 1)"));
        assertNotEquals(
                WorkflowSqlExpression.normalize("a AND (b OR c)"),
                WorkflowSqlExpression.normalize("(a AND b) OR c"));
        assertThrows(
                IllegalStateException.class,
                () -> WorkflowSqlExpression.normalize("x; DROP TABLE y"));
    }

    @Test
    void unknownLineageRejectedBeforeMetadataOrBaseQueries() throws Exception {
        var supplied = sources();
        var called = new ArrayList<String>();
        assertThrows(
                IllegalStateException.class,
                () ->
                        WorkflowSchemaVerifier.verify(
                                sql -> {
                                    called.add(sql);
                                    return sql.startsWith("SELECT DATABASE")
                                            ? List.of(
                                                    row(
                                                            "db",
                                                            "sporthub_dev_fixture",
                                                            "fk",
                                                            1,
                                                            "uk",
                                                            1,
                                                            "mode",
                                                            "STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION",
                                                            "tz",
                                                            "+00:00"))
                                            : List.of();
                                },
                                supplied,
                                "sporthub_dev_fixture",
                                "fixture"));
        assertEquals(2, called.size());
        assertTrue(called.getLast().contains("flyway_schema_history"));
    }

    @Test
    void v9ReviewBodyCannotLoseRequestIdentityProtection() throws Exception {
        var metadata = new Metadata();
        var row =
                metadata.facts.get("TRIGGERS").stream()
                        .filter(r -> "tr_v2_request_review".equals(r.get("TRIGGER_NAME")))
                        .findFirst()
                        .orElseThrow();
        String body = (String) row.get("ACTION_STATEMENT");
        assertTrue(body.contains("OLD.id<>NEW.id OR "));
        row.put("ACTION_STATEMENT", body.replace("OLD.id<>NEW.id OR ", ""));
        assertThrows(IllegalStateException.class, metadata::verify);
    }

    @Test
    void betweenRejectionReasonBoundsParseWithoutErasingGrouping() {
        assertEquals(
                WorkflowSqlExpression.normalize(
                        "CHAR_LENGTH(TRIM(rejection_reason)) BETWEEN 1 AND 500"),
                WorkflowSqlExpression.normalize(
                        "(char_length(trim("
                                + (char) 96
                                + "rejection_reason"
                                + (char) 96
                                + ")) between 1 and 500)"));
        assertNotEquals(
                WorkflowSqlExpression.normalize("x BETWEEN 1 AND 500"),
                WorkflowSqlExpression.normalize("x BETWEEN 1 AND 501"));
        assertNotEquals(
                WorkflowSqlExpression.normalize("x BETWEEN 1 AND 500 AND y=1"),
                WorkflowSqlExpression.normalize("x BETWEEN 1 AND (500 AND y=1)"));
    }
}
