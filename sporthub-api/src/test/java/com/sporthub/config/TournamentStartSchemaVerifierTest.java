package com.sporthub.config;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class TournamentStartSchemaVerifierTest {
    static Map<String, byte[]> sources() throws Exception {
        return WorkflowSchemaVerifierTest.sources();
    }

    static byte[] candidate() throws Exception {
        return Files.readAllBytes(
                Path.of(
                        "../docs/database/drafts/tournament-start/V10__tournament_start.READY-FOR-REVIEW.sql"));
    }

    static Map<String, Object> row(Object... v) {
        return WorkflowSchemaVerifierTest.row(v);
    }

    static final class StartMetadata {
        final Map<String, List<Map<String, Object>>> facts = new HashMap<>();
        final SortedMap<String, String> sources;
        final WorkflowSchemaModel model;

        StartMetadata() throws Exception {
            sources = SeasonRegistrationCandidate.inventory(sources());
            model = TournamentStartSchemaVerifier.model(sources(), candidate());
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
            WorkflowSchemaVerifier.verifyModel(this::query, model, "sporthub_dev_fixture");
        }
    }

    @Test
    void canonicalCandidateExactInventoryAndRealMetadataModelPass() throws Exception {
        String sql = TournamentStartSchemaVerifier.source(sources(), candidate());
        assertEquals(9, SeasonRegistrationCandidate.tables(sql).size());
        var m = new StartMetadata();
        m.verify();
        assertEquals(
                30,
                m.model.triggers.stream().filter(t -> t.name().startsWith("tr_start_")).count());
        assertTrue(
                m.model.triggers.stream()
                        .anyMatch(
                                t ->
                                        t.name().equals("tr_start_tournament_status")
                                                && t.order() == 2));
        assertTrue(
                m.model
                        .tables
                        .get("tournament_start_sources")
                        .fks
                        .get("fk_start_source_fixture")
                        .columns()
                        .equals(List.of("tournament_id", "source_fixture", "source_round")));
    }

    @Test
    void candidateDriftCrLfUnknownLineageAndWrongOrderFailClosed() throws Exception {
        var bytes = candidate();
        bytes[10] ^= 1;
        assertThrows(
                IllegalStateException.class,
                () -> TournamentStartSchemaVerifier.source(sources(), bytes));
        byte[] crlf =
                new String(candidate(), java.nio.charset.StandardCharsets.UTF_8)
                        .replace("\n", "\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentStartSchemaVerifier.source(sources(), crlf));
        var bad = new HashMap<>(sources());
        bad.put(TournamentStartSchemaVerifier.SCRIPT, candidate());
        assertThrows(
                IllegalStateException.class,
                () -> TournamentStartSchemaVerifier.source(bad, candidate()));
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentStartSchemaVerifier.verify(
                                q -> List.of(),
                                sources(),
                                candidate(),
                                "sporthub_dev_fixture",
                                "runtime"));
    }

    @Test
    void missingTriggerChangedBodyWeakFkOrChecksCannotCertifyInstalledSchema() throws Exception {
        for (String kind :
                List.of(
                        "COLUMNS",
                        "STATISTICS",
                        "KEY_COLUMN_USAGE",
                        "TABLE_CONSTRAINTS",
                        "TRIGGERS")) {
            var m = new StartMetadata();
            m.facts.get(kind).removeFirst();
            assertThrows(IllegalStateException.class, m::verify, kind);
        }
        var m = new StartMetadata();
        m.facts.get("TRIGGERS").getFirst().put("ACTION_STATEMENT", "BEGIN SELECT 1; END");
        assertThrows(IllegalStateException.class, m::verify);
        m = new StartMetadata();
        m.facts.get("KEY_COLUMN_USAGE").getFirst().put("REFERENCED_TABLE_SCHEMA", "sporthub");
        assertThrows(IllegalStateException.class, m::verify);
    }

    @Test
    void expectedDefinerIsRequiredForEveryV10Trigger() throws Exception {
        var model = new StartMetadata();
        var rows = model.facts.get("TRIGGERS");
        for (byte[] script : sources().values()) {
            var names =
                    java.util.regex.Pattern.compile("(?m)^CREATE TRIGGER (\\w+) ")
                            .matcher(new String(script, java.nio.charset.StandardCharsets.UTF_8))
                            .results()
                            .map(m -> m.group(1))
                            .toList();
            for (String name : names)
                if (rows.stream().noneMatch(r -> name.equals(r.get("TRIGGER_NAME"))))
                    rows.add(row("TRIGGER_NAME", name));
        }
        rows.forEach(r -> r.put("DEFINER", "migrator@localhost"));
        TournamentStartSchemaVerifier.verifyDefiners(
                q -> rows, sources(), candidate(), "migrator@localhost");
        rows.stream()
                .filter(r -> r.get("TRIGGER_NAME").toString().startsWith("tr_start_"))
                .findFirst()
                .orElseThrow()
                .put("DEFINER", "root@%");
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentStartSchemaVerifier.verifyDefiners(
                                q -> rows, sources(), candidate(), "migrator@localhost"));
    }

    @Test
    void missingApprovalCannotTouchDataSource() {
        var ds = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentStartSchemaVerifier.verifyUnit(
                                new org.springframework.mock.env.MockEnvironment(),
                                null,
                                null,
                                ds,
                                Map.of()));
        org.mockito.Mockito.verifyNoInteractions(ds);
    }

    @Test
    void explicitConfigurationRemainsOutsideDefaultScanAndOff() {
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(new org.springframework.mock.env.MockEnvironment());
            context.register(
                    com.sporthubrank.workflowruntime.start.TournamentStartConfiguration.class);
            context.refresh();
            assertTrue(
                    context.getBeansOfType(com.sporthubrank.persistence.TournamentStartWriter.class)
                            .isEmpty());
        }
    }

    @Test
    void extensionHistoryNeverWeakensOriginalNineVersionAccountGuard() throws Exception {
        var prefix = sources();
        var inventory = SeasonRegistrationCandidate.inventory(prefix);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : inventory.entrySet()) {
            i++;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            i,
                            Integer.toString(i),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(e.getKey(), e.getValue()),
                            true,
                            "SQL"));
        }
        facts.add(
                new SeasonRegistrationCandidate.Applied(
                        10,
                        "10",
                        TournamentStartSchemaVerifier.SCRIPT,
                        MembershipMigrationManifest.checksum(
                                TournamentStartSchemaVerifier.SCRIPT,
                                new String(candidate(), java.nio.charset.StandardCharsets.UTF_8)),
                        true,
                        "SQL"));
        TournamentStartSchemaVerifier.history(prefix, candidate(), facts);
        assertThrows(
                IllegalStateException.class,
                () -> SeasonRegistrationCandidate.history(prefix, facts));
        var bad = new ArrayList<>(facts);
        bad.set(
                9,
                new SeasonRegistrationCandidate.Applied(
                        10, "10", TournamentStartSchemaVerifier.SCRIPT, 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentStartSchemaVerifier.history(prefix, candidate(), bad));
    }
}
