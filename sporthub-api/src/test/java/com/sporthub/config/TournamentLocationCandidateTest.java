package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;

class TournamentLocationCandidateTest {
    static Map<String, Object> row(Object... pairs) {
        return TournamentSchemaVerifierTest.row(pairs);
    }

    static Map<String, List<Map<String, Object>>> fixture() {
        var data = new HashMap<String, List<Map<String, Object>>>();
        data.put(
                "history",
                new ArrayList<>(
                        List.of(
                                row(
                                        "script",
                                        TournamentLocationCandidate.SCRIPT,
                                        "checksum",
                                        MembershipMigrationManifest.checksum(
                                                TournamentLocationCandidate.SCRIPT,
                                                TournamentLocationCandidate.source()),
                                        "success",
                                        true))));
        data.put(
                "table",
                new ArrayList<>(
                        List.of(
                                row(
                                        "TABLE_TYPE",
                                        "BASE TABLE",
                                        "ENGINE",
                                        "InnoDB",
                                        "TABLE_COLLATION",
                                        "utf8mb4_0900_ai_ci"))));
        data.put(
                "columns",
                new ArrayList<>(
                        List.of("tournament_id", "venue_id", "sport_id", "court_id").stream()
                                .map(
                                        n ->
                                                row(
                                                        "COLUMN_NAME",
                                                        n,
                                                        "COLUMN_TYPE",
                                                        "bigint",
                                                        "IS_NULLABLE",
                                                        "NO",
                                                        "EXTRA",
                                                        "",
                                                        "COLUMN_DEFAULT",
                                                        null))
                                .toList()));
        var parents = new ArrayList<Map<String, Object>>();
        for (String table : List.of("tournaments", "courts"))
            for (String col : List.of("id", "venue_id", "sport_id"))
                parents.add(
                        row(
                                "TABLE_NAME",
                                table,
                                "COLUMN_NAME",
                                col,
                                "COLUMN_TYPE",
                                "bigint",
                                "IS_NULLABLE",
                                table.equals("tournaments") && col.equals("venue_id")
                                        ? "YES"
                                        : "NO"));
        data.put("parents", parents);
        var keys = new ArrayList<Map<String, Object>>();
        key(
                keys,
                "tournaments",
                "uk_tournament_location_identity",
                List.of("id", "venue_id", "sport_id"),
                0);
        key(keys, "courts", "uk_court_location_identity", List.of("id", "venue_id", "sport_id"), 0);
        key(keys, "tournament_default_courts", "PRIMARY", List.of("tournament_id"), 0);
        key(
                keys,
                "tournament_default_courts",
                "fk_default_court_tournament",
                List.of("tournament_id", "venue_id", "sport_id"),
                1);
        key(
                keys,
                "tournament_default_courts",
                "fk_default_court_identity",
                List.of("court_id", "venue_id", "sport_id"),
                1);
        data.put("keys", keys);
        var fks = new ArrayList<Map<String, Object>>();
        for (boolean court : List.of(false, true)) {
            var fields =
                    court
                            ? List.of("court_id", "venue_id", "sport_id")
                            : List.of("tournament_id", "venue_id", "sport_id");
            for (int i = 0; i < 3; i++)
                fks.add(
                        row(
                                "CONSTRAINT_NAME",
                                court ? "fk_default_court_identity" : "fk_default_court_tournament",
                                "COLUMN_NAME",
                                fields.get(i),
                                "ORDINAL_POSITION",
                                i + 1,
                                "REFERENCED_TABLE_SCHEMA",
                                "sporthub_dev_hoang",
                                "REFERENCED_TABLE_NAME",
                                court ? "courts" : "tournaments",
                                "REFERENCED_COLUMN_NAME",
                                List.of("id", "venue_id", "sport_id").get(i),
                                "UPDATE_RULE",
                                "RESTRICT",
                                "DELETE_RULE",
                                "RESTRICT"));
        }
        data.put("fks", fks);
        data.put("checks", new ArrayList<>());
        data.put("triggers", new ArrayList<>());
        return data;
    }

    static void key(
            List<Map<String, Object>> rows,
            String table,
            String name,
            List<String> cols,
            int nonUnique) {
        for (int i = 0; i < cols.size(); i++)
            rows.add(
                    row(
                            "TABLE_NAME",
                            table,
                            "INDEX_NAME",
                            name,
                            "COLUMN_NAME",
                            cols.get(i),
                            "SEQ_IN_INDEX",
                            i + 1,
                            "NON_UNIQUE",
                            nonUnique,
                            "SUB_PART",
                            null,
                            "EXPRESSION",
                            null,
                            "INDEX_TYPE",
                            "BTREE",
                            "IS_VISIBLE",
                            "YES"));
    }

    static List<Map<String, Object>> query(
            String sql, Map<String, List<Map<String, Object>>> data) {
        if (sql.equals("SELECT DATABASE() AS db")) return List.of(row("db", "sporthub_dev_hoang"));
        return data.get(
                sql.contains("version='7'")
                        ? "history"
                        : sql.contains("information_schema.TABLES")
                                ? "table"
                                : sql.contains("information_schema.COLUMNS")
                                        ? (sql.contains("IN ('tournaments'")
                                                ? "parents"
                                                : "columns")
                                        : sql.contains("STATISTICS")
                                                ? "keys"
                                                : sql.contains("KEY_COLUMN_USAGE")
                                                        ? "fks"
                                                        : sql.contains("TABLE_CONSTRAINTS")
                                                                ? "checks"
                                                                : "triggers");
    }

    @Test
    void publishedSourceIsUnchangedParsesAndInventoryIncludesSevenWhileDefaultRemainsSix()
            throws Exception {
        String sql = TournamentLocationCandidate.source();
        assertEquals(
                sql,
                Files.readString(
                        Path.of(
                                "../docs/database/drafts/tournament-management/V7__tournament_default_courts.READY-FOR-REVIEW.sql")));
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        int count = 0;
        try (var statements =
                new MySQLParser(config, new ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        TournamentLocationCandidate.SCRIPT, sql))) {
            while (statements.hasNext()) {
                assertFalse(statements.next().getSql().contains("DROP "));
                count++;
            }
        }
        assertEquals(3, count);
        assertEquals(7, RuntimeMigrationManifest.all(new MockEnvironment()).size());
        assertEquals(6, RuntimeMigrationManifest.load(new MockEnvironment()).size());
        var env = new PortableDevelopmentGuardTest().env();
        var fluent = new org.flywaydb.core.api.configuration.FluentConfiguration();
        new SafeFlywayConfiguration().membershipMigrationTarget(env).customize(fluent);
        assertEquals("6", fluent.getTarget().getVersion());
        env.setProperty("spring.flyway.target", "7");
        new SafeFlywayConfiguration().membershipMigrationTarget(env).customize(fluent);
        assertEquals("7", fluent.getTarget().getVersion());
    }

    @Test
    void completeSchemaPassesAndEachMissingCategoryFails() {
        var data = fixture();
        assertDoesNotThrow(
                () -> TournamentLocationCandidate.verifyMetadata(sql -> query(sql, data)));
        for (String category : List.of("history", "table", "columns", "parents", "keys", "fks")) {
            var old = data.put(category, List.of());
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentLocationCandidate.verifyMetadata(sql -> query(sql, data)),
                    category);
            data.put(category, old);
        }
    }

    @Test
    void alteredSchemaAndUnexpectedObjectsReject() {
        for (String category : List.of("keys", "fks", "columns", "history")) {
            var data = fixture();
            var r = data.get(category).getFirst();
            r.put(
                    category.equals("keys")
                            ? "SUB_PART"
                            : category.equals("fks")
                                    ? "DELETE_RULE"
                                    : category.equals("columns") ? "EXTRA" : "checksum",
                    category.equals("keys")
                            ? 3
                            : category.equals("fks")
                                    ? "CASCADE"
                                    : category.equals("columns") ? "STORED GENERATED" : 0);
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentLocationCandidate.verifyMetadata(sql -> query(sql, data)));
        }
        for (String category : List.of("checks", "triggers")) {
            var data = fixture();
            data.get(category).add(row("unexpected", true));
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentLocationCandidate.verifyMetadata(sql -> query(sql, data)));
        }
    }

    @Test
    void fullHistoryAndV6AndV7SchemaMustAgree() {
        var sources = RuntimeMigrationManifest.all(new MockEnvironment());
        var six = TournamentSchemaVerifierTest.fixture(sources, "sporthub_dev_hoang");
        var seven = fixture();
        java.util.function.Function<String, List<Map<String, Object>>> query =
                sql ->
                        sql.contains("tournament_default_courts")
                                        || sql.contains("version='7'")
                                        || sql.contains("IN ('tournaments','courts')")
                                        || sql.equals("SELECT DATABASE() AS db")
                                ? query(sql, seven)
                                : TournamentSchemaVerifierTest.query(sql, six);
        assertDoesNotThrow(
                () -> TournamentSchemaVerifier.verify(query, sources, "sporthub_dev_hoang"));
        six.get("history").removeLast();
        assertThrows(
                IllegalStateException.class,
                () -> TournamentSchemaVerifier.verify(query, sources, "sporthub_dev_hoang"));
        six.get("history").add(row("version", "7", "checksum", 0));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentSchemaVerifier.verify(query, sources, "sporthub_dev_hoang"));
        var drift = new TreeMap<>(sources);
        drift.put("V8__unexpected.sql", "SELECT 1");
        assertThrows(
                IllegalStateException.class, () -> RuntimeMigrationManifest.requireSources(drift));
    }

    @Test
    void v6UpgradeRequiresExplicitApprovalAndValidatesExactlyOnce() {
        var env = new PortableDevelopmentGuardTest().env();
        var sources = RuntimeMigrationManifest.all(env);
        var history = new ArrayList<PortableDevelopmentGuard.Applied>();
        int i = 0;
        for (var e : sources.entrySet())
            history.add(
                    new PortableDevelopmentGuard.Applied(
                            "" + (++i),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(e.getKey(), e.getValue()),
                            true,
                            "SQL"));
        assertEquals(
                PortableDevelopmentGuard.Plan.VALIDATE,
                PortableDevelopmentGuard.plan(history, 1, sources, false));
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(history.subList(0, 6), 0, sources, false));
        assertEquals(
                PortableDevelopmentGuard.Plan.UPGRADE_V6,
                PortableDevelopmentGuard.plan(history.subList(0, 6), 0, sources, true));
        var flyway = mock(org.flywaydb.core.Flyway.class);
        var result = new org.flywaydb.core.api.output.MigrateResult("9.22.3", "fixture", null);
        result.migrationsExecuted = 1;
        when(flyway.migrate()).thenReturn(result);
        PortableDevelopmentGuard.executePlan(PortableDevelopmentGuard.Plan.UPGRADE_V6, flyway, 1);
        verify(flyway, times(1)).migrate();
        verify(flyway).validate();
    }

    @Test
    void realFlywayValidatesSevenHistoryAndRejectsChangedV7ChecksumWithoutMigrating()
            throws Exception {
        var sources = RuntimeMigrationManifest.all(new MockEnvironment());
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:v7_manifest_" + UUID.randomUUID());
        try (var connection = ds.getConnection()) {
            MembershipIndependentRuntimeTest.createManifestHistory(connection, sources);
            assertDoesNotThrow(() -> MembershipMigrationManifest.validate(ds, sources));
            assertDoesNotThrow(
                    () ->
                            org.flywaydb.core.Flyway.configure()
                                    .dataSource(ds)
                                    .locations("classpath:db/migration")
                                    .target("6")
                                    .cleanDisabled(true)
                                    .baselineOnMigrate(false)
                                    .createSchemas(false)
                                    .outOfOrder(false)
                                    .load()
                                    .validate());
            try (var st = connection.createStatement()) {
                st.executeUpdate(
                        "UPDATE \"flyway_schema_history\" SET \"checksum\"=0 WHERE \"version\"='7'");
            }
            assertThrows(
                    org.flywaydb.core.api.exception.FlywayValidateException.class,
                    () -> MembershipMigrationManifest.validate(ds, sources));
        }
    }
}
