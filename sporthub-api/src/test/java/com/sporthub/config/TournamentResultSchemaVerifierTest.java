package com.sporthub.config;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.lang.reflect.Modifier;
import java.util.function.Function;
import javax.sql.DataSource;
import jakarta.persistence.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.JpaTransactionManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TournamentResultSchemaVerifierTest {
    static final String SCHEMA = "sporthub_dev_fixture",
            UUID = "00000000-0000-4000-8000-000000000001";

    static Map<String, byte[]> prefix() throws Exception {
        var p = new LinkedHashMap<>(WorkflowSchemaVerifierTest.sources());
        p.put(TournamentStartSchemaVerifier.SCRIPT, TournamentStartSchemaVerifierTest.candidate());
        return p;
    }

    static byte[] candidate() throws Exception {
        return Files.readAllBytes(
                Path.of(
                        "../docs/database/drafts/tournament-results/V11__tournament_match_results.READY-FOR-REVIEW.sql"));
    }

    static Map<String, Object> row(Object... v) {
        return WorkflowSchemaVerifierTest.row(v);
    }

    static TournamentResultSchemaVerifier.Target target() {
        return new TournamentResultSchemaVerifier.Target(
                SCHEMA,
                "runtime",
                UUID,
                "8.0.46",
                3306,
                "jdbc:mysql://localhost:3306/" + SCHEMA,
                "migrator@localhost");
    }

    static List<Map<String, Object>> identity() {
        return new ArrayList<>(
                List.of(
                        row(
                                "db",
                                SCHEMA,
                                "uuid",
                                UUID,
                                "version",
                                "8.0.46",
                                "port",
                                3306,
                                "principal",
                                "runtime@localhost",
                                "roles",
                                "NONE",
                                "mandatory",
                                "",
                                "partial",
                                0,
                                "fk",
                                1,
                                "uk",
                                1,
                                "mode",
                                "STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION",
                                "tz",
                                "+00:00")));
    }

    static final class Fixture {
        final TournamentResultSchemaModel expected;
        final Map<String, List<Map<String, Object>>> facts = new HashMap<>();

        Fixture() throws Exception {
            this(TournamentResultSchemaVerifier.model(prefix(), candidate()));
        }

        Fixture(TournamentResultSchemaModel supplied) {
            expected = supplied;
            for (String category :
                    List.of(
                            "TABLES",
                            "COLUMNS",
                            "STATISTICS",
                            "KEY_COLUMN_USAGE",
                            "TABLE_CONSTRAINTS",
                            "TRIGGERS")) facts.put(category, new ArrayList<>());
            for (var e : expected.model.tables.entrySet()) {
                String table = e.getKey();
                var shape = e.getValue();
                facts.get("TABLES")
                        .add(
                                row(
                                        "TABLE_NAME",
                                        table,
                                        "TABLE_TYPE",
                                        "BASE TABLE",
                                        "ENGINE",
                                        "InnoDB",
                                        "TABLE_COLLATION",
                                        "utf8mb4_0900_ai_ci"));
                int ordinal = 0;
                for (var c : shape.columns.entrySet()) {
                    var v = c.getValue();
                    facts.get("COLUMNS")
                            .add(
                                    row(
                                            "TABLE_NAME",
                                            table,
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
                for (var k : shape.keys.entrySet()) {
                    int seq = 0;
                    for (String col : k.getValue().columns())
                        facts.get("STATISTICS")
                                .add(
                                        row(
                                                "TABLE_NAME",
                                                table,
                                                "INDEX_NAME",
                                                k.getKey(),
                                                "COLUMN_NAME",
                                                col,
                                                "SEQ_IN_INDEX",
                                                ++seq,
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
                for (var fk : shape.fks.entrySet()) {
                    var v = fk.getValue();
                    for (int i = 0; i < v.columns().size(); i++)
                        facts.get("KEY_COLUMN_USAGE")
                                .add(
                                        row(
                                                "TABLE_NAME",
                                                table,
                                                "CONSTRAINT_NAME",
                                                fk.getKey(),
                                                "COLUMN_NAME",
                                                v.columns().get(i),
                                                "ORDINAL_POSITION",
                                                i + 1,
                                                "REFERENCED_TABLE_SCHEMA",
                                                SCHEMA,
                                                "REFERENCED_TABLE_NAME",
                                                v.parent(),
                                                "REFERENCED_COLUMN_NAME",
                                                v.parentColumns().get(i),
                                                "UPDATE_RULE",
                                                expected.defaultForeignKeys.contains(fk.getKey())
                                                        ? "NO ACTION"
                                                        : "RESTRICT",
                                                "DELETE_RULE",
                                                expected.defaultForeignKeys.contains(fk.getKey())
                                                        ? "NO ACTION"
                                                        : "RESTRICT"));
                }
                for (var check : shape.checks.entrySet())
                    facts.get("TABLE_CONSTRAINTS")
                            .add(
                                    row(
                                            "TABLE_NAME",
                                            table,
                                            "CONSTRAINT_NAME",
                                            check.getKey(),
                                            "ENFORCED",
                                            "YES",
                                            "CHECK_CLAUSE",
                                            check.getValue()));
            }
            for (var tr : expected.model.triggers)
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
            for (var e : facts.entrySet())
                if (sql.contains("FROM information_schema." + e.getKey() + " "))
                    return e.getValue();
            throw new AssertionError(sql);
        }

        void verify() {
            TournamentResultSchemaVerifier.verifyObjects(this::query, expected, SCHEMA);
        }
    }

    static List<SeasonRegistrationCandidate.Applied> history() throws Exception {
        var rows = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int rank = 0;
        for (var e : TournamentResultSchemaVerifier.ordered(prefix()).entrySet())
            rows.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++rank,
                            "" + rank,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        rows.add(
                new SeasonRegistrationCandidate.Applied(
                        11,
                        "11",
                        TournamentResultSchemaVerifier.SCRIPT,
                        MembershipMigrationManifest.checksum(
                                TournamentResultSchemaVerifier.SCRIPT,
                                new String(candidate(), StandardCharsets.UTF_8)),
                        true,
                        "SQL"));
        return rows;
    }

    @Test
    void canonicalSourceCompleteModelAndReplacementOrderPass() throws Exception {
        assertEquals(
                TournamentResultSchemaVerifier.SHA, MembershipMigrationManifest.sha(candidate()));
        var f = new Fixture();
        f.verify();
        assertEquals(9, f.expected.model.tables.values().stream().filter(t -> t.exact).count());
        assertEquals(31, f.expected.defaultForeignKeys.size());
        assertEquals(
                17, f.expected.model.tables.values().stream().mapToInt(t -> t.checks.size()).sum());
        assertEquals(31, f.expected.newTriggers.size());
        assertFalse(f.expected.allTriggers.contains("tr_start_match_guard"));
        var replacement =
                f.expected.model.triggers.stream()
                        .filter(t -> t.name().equals("tr_result_match_guard"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(1, replacement.order());
        assertEquals(17, f.expected.simpleTriggers.size());
        assertTrue(
                f.expected.model.triggers.stream()
                        .anyMatch(t -> t.name().equals("tr_start_match_no_delete")));
        assertTrue(
                f.expected.model.triggers.stream()
                        .anyMatch(t -> t.name().equals("tr_start_header_freeze")));
    }

    @Test
    void bytesInventoryUnknownVersionDuplicateAndBodyDriftReject() throws Exception {
        String original = new String(candidate(), StandardCharsets.UTF_8);
        for (String bad :
                List.of(
                        original + "--drift\n",
                        original.replace("\n", "\r\n"),
                        "\uFEFF" + original,
                        original.replace("tr_result_actual_insert", "tr_result_link_insert"),
                        original.replace(
                                "CREATE TABLE tournament_match_states", "CREATE TABLE wrong"),
                        original.replace("BEGIN", "BEGIN SELECT 1;")))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentResultSchemaVerifier.source(
                                    prefix(), bad.getBytes(StandardCharsets.UTF_8)));
        var unknown = prefix();
        unknown.put("V11__old.sql", candidate());
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.source(unknown, candidate()));
        var missing = prefix();
        missing.remove(TournamentStartSchemaVerifier.SCRIPT);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.source(missing, candidate()));
    }

    @Test
    void missingColumnFkCheckUniqueOrTriggerFails() throws Exception {
        for (String category :
                List.of(
                        "COLUMNS",
                        "KEY_COLUMN_USAGE",
                        "TABLE_CONSTRAINTS",
                        "STATISTICS",
                        "TRIGGERS")) {
            var f = new Fixture();
            f.facts.get(category).removeFirst();
            assertThrows(IllegalStateException.class, f::verify, category);
        }
        var f = new Fixture();
        f.facts.get("TABLES").removeFirst();
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void oldGuardUnknownTriggerAndChangedActionOrderReject() throws Exception {
        var f = new Fixture();
        f.facts.get("TRIGGERS").add(row("TRIGGER_NAME", "tr_start_match_guard"));
        assertThrows(IllegalStateException.class, f::verify);
        f = new Fixture();
        f.facts.get("TRIGGERS").getLast().put("ACTION_ORDER", 999);
        assertThrows(IllegalStateException.class, f::verify);
        f = new Fixture();
        f.facts.get("TRIGGERS").getFirst().put("ACTION_STATEMENT", "BEGIN SELECT 1; END");
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void simpleSignalOptionalDelimiterAcceptedButChangedLiteralRejected() throws Exception {
        var f = new Fixture();
        var tr =
                f.facts.get("TRIGGERS").stream()
                        .filter(r -> "tr_result_command_no_update".equals(r.get("TRIGGER_NAME")))
                        .findFirst()
                        .orElseThrow();
        tr.put("ACTION_STATEMENT", tr.get("ACTION_STATEMENT") + ";");
        f.verify();
        tr.put(
                "ACTION_STATEMENT",
                tr.get("ACTION_STATEMENT")
                        .toString()
                        .replace("V11 append-only command evidence", "different"));
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void compositeFkScopeCascadeWeakCheckAndPrefixIndexReject() throws Exception {
        for (String key :
                List.of(
                        "UPDATE_RULE",
                        "DELETE_RULE",
                        "REFERENCED_TABLE_SCHEMA",
                        "REFERENCED_COLUMN_NAME")) {
            var f = new Fixture();
            f.facts
                    .get("KEY_COLUMN_USAGE")
                    .getFirst()
                    .put(key, key.endsWith("RULE") ? "CASCADE" : "other");
            assertThrows(IllegalStateException.class, f::verify);
        }
        var f = new Fixture();
        f.facts.get("TABLE_CONSTRAINTS").getFirst().put("CHECK_CLAUSE", "1=1");
        assertThrows(IllegalStateException.class, f::verify);
        f = new Fixture();
        f.facts.get("STATISTICS").getFirst().put("SUB_PART", 5);
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void unexpectedColumnNullableTypeAndDuplicateMetadataReject() throws Exception {
        var f = new Fixture();
        f.facts.get("COLUMNS").getFirst().put("IS_NULLABLE", "YES");
        assertThrows(IllegalStateException.class, f::verify);
        f = new Fixture();
        f.facts.get("COLUMNS").getFirst().put("COLUMN_TYPE", "int");
        assertThrows(IllegalStateException.class, f::verify);
        f = new Fixture();
        f.facts.get("COLUMNS").add(new HashMap<>(f.facts.get("COLUMNS").getFirst()));
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void completeHistoryPreservesPriorTenAndRejectsAnyCorruption() throws Exception {
        TournamentResultSchemaVerifier.history(prefix(), candidate(), history());
        for (int i = 0; i < 11; i++) {
            var rows = history();
            var old = rows.get(i);
            rows.set(
                    i,
                    new SeasonRegistrationCandidate.Applied(
                            old.rank(),
                            old.version(),
                            old.script(),
                            old.checksum() + 1,
                            true,
                            "SQL"));
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentResultSchemaVerifier.history(prefix(), candidate(), rows));
        }
        for (int n : List.of(0, 7, 10))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentResultSchemaVerifier.history(
                                    prefix(), candidate(), history().subList(0, n)));
        var failed = history();
        var old = failed.getLast();
        failed.set(
                10,
                new SeasonRegistrationCandidate.Applied(
                        11, "11", old.script(), old.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.history(prefix(), candidate(), failed));
        Collections.swap(failed, 9, 10);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.history(prefix(), candidate(), failed));
    }

    @Test
    void exactTargetIdentityAndSchemaScopeRejectWrongMetadata() {
        TournamentResultSchemaVerifier.identity(identity(), target());
        for (String key :
                List.of(
                        "db",
                        "uuid",
                        "version",
                        "port",
                        "principal",
                        "tz",
                        "fk",
                        "uk",
                        "roles",
                        "partial")) {
            var values = identity();
            values.getFirst()
                    .put(key, Set.of("port", "fk", "uk", "partial").contains(key) ? 999 : "wrong");
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentResultSchemaVerifier.identity(values, target()),
                    key);
        }
        assertDoesNotThrow(
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                "sporthub_demo_acceptance_2026",
                                "runtime",
                                UUID,
                                "8.0.46",
                                3306,
                                "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026",
                                "migrator@localhost"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                "mysql",
                                "runtime",
                                UUID,
                                "8.0.46",
                                3306,
                                "jdbc:mysql://localhost:3306/mysql",
                                "migrator@localhost"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                SCHEMA,
                                "runtime",
                                UUID,
                                "8.0.46",
                                3306,
                                "jdbc:mysql://localhost:3306/other_schema",
                                "migrator@localhost"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                SCHEMA,
                                "runtime",
                                UUID,
                                "8.0.46",
                                3306,
                                "jdbc:mysql://remote:3306/" + SCHEMA,
                                "migrator@localhost"));
    }

    static MockEnvironment approved() {
        return new PortableDevelopmentGuardTest()
                .env()
                .withProperty("sporthub.workflow.v2.enabled", "true")
                .withProperty("sporthub.workflow.v2.rollout-approved", "true")
                .withProperty(
                        "sporthub.workflow.v2.approved-v8-sha256",
                        SeasonRegistrationCandidate.V8_SHA)
                .withProperty(
                        "sporthub.workflow.v2.approved-v9-sha256",
                        SeasonRegistrationCandidate.V9_SHA)
                .withProperty("sporthub.tournament.start.rollout-approved", "true")
                .withProperty(
                        "sporthub.tournament.start.approved-v10-sha256",
                        TournamentStartSchemaVerifier.SHA)
                .withProperty("sporthub.tournament.results.schema-verification-approved", "true")
                .withProperty(
                        "sporthub.tournament.results.approved-v11-sha256",
                        TournamentResultSchemaVerifier.SHA)
                .withProperty("sporthub.workflow.migrations.approved-schema", "sporthub_dev_alice")
                .withProperty("sporthub.workflow.migrations.approved-server-uuid", UUID)
                .withProperty("sporthub.workflow.migrations.approved-mysql-version", "8.0.46")
                .withProperty(
                        "sporthub.workflow.migrations.migrator-definer", "migrator@localhost");
    }

    @Test
    void missingApprovalWrongPinAndWrongUnitNeverTouchDatasource() throws Exception {
        var ds = mock(DataSource.class);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentResultSchemaVerifier.verifyUnit(
                                new MockEnvironment(), null, null, ds, prefix()));
        var env =
                approved().withProperty("sporthub.tournament.results.approved-v11-sha256", "wrong");
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.verifyUnit(env, null, null, ds, prefix()));
        var em = mock(EntityManager.class);
        var tx = mock(JpaTransactionManager.class);
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(tx.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(tx.getDataSource()).thenReturn(ds);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.verifyUnit(approved(), em, tx, ds, prefix()));
        verifyNoInteractions(ds);
    }

    @Test
    void pureFixturesCannotMintReadyOrRegisterRuntime() throws Exception {
        assertTrue(
                Arrays.stream(TournamentResultSchemaVerifier.Ready.class.getDeclaredConstructors())
                        .allMatch(c -> Modifier.isPrivate(c.getModifiers())));
        assertEquals(
                void.class,
                TournamentResultSchemaVerifier.class
                        .getMethod(
                                "verify",
                                Function.class,
                                Map.class,
                                byte[].class,
                                TournamentResultSchemaVerifier.Target.class)
                        .getReturnType());
        assertTrue(
                TournamentResultSchemaVerifier.Ready.class.getInterfaces()[0].equals(
                        com.sporthub.service.JpaTournamentResultStore.InstalledSchema.class));
        assertFalse(
                TournamentResultSchemaVerifier.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
        assertFalse(
                TournamentResultSchemaVerifier.class.isAnnotationPresent(
                        org.springframework.context.annotation.Configuration.class));
        assertEquals(11, RuntimeMigrationSelection.sources().size());
        assertArrayEquals(
                candidate(),
                Files.readAllBytes(
                        Path.of(
                                "src/main/resources/db/migration/"
                                        + TournamentResultSchemaVerifier.SCRIPT)));
        assertFalse(
                RuntimeMigrationSelection.acceptedTen(new PortableDevelopmentGuardTest().env()));
    }

    static final class PrefixReached extends RuntimeException {}

    Function<String, List<Map<String, Object>>> fullExtension(
            Fixture f, List<Map<String, Object>> allTables, List<Map<String, Object>> triggers)
            throws Exception {
        var history =
                history().stream()
                        .map(
                                r ->
                                        row(
                                                "installed_rank",
                                                r.rank(),
                                                "version",
                                                r.version(),
                                                "script",
                                                r.script(),
                                                "checksum",
                                                r.checksum(),
                                                "success",
                                                r.success(),
                                                "type",
                                                r.type()))
                        .toList();
        int[] visits = {0};
        return sql -> {
            if (sql.equals(TournamentResultSchemaVerifier.IDENTITY)) return identity();
            if (sql.contains("information_schema.SCHEMATA"))
                return List.of(row("charset", "utf8mb4", "collation", "utf8mb4_0900_ai_ci"));
            if (sql.contains("flyway_schema_history")) {
                if (++visits[0] > 1) throw new PrefixReached();
                return history;
            }
            if (sql.equals(
                    "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"))
                return allTables;
            if (sql.equals(
                    "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()"))
                return triggers;
            return f.query(sql);
        };
    }

    List<Map<String, Object>> allTables() throws Exception {
        Set<String> names = new TreeSet<>();
        var sources = new ArrayList<byte[]>(prefix().values());
        sources.add(candidate());
        for (byte[] b : sources) {
            String plain =
                    new String(b, StandardCharsets.UTF_8).replace(String.valueOf((char) 96), "");
            java.util.regex.Pattern.compile("(?i)CREATE TABLE (?:IF NOT EXISTS )?(\\w+)\\s*\\(")
                    .matcher(plain)
                    .results()
                    .forEach(m -> names.add(m.group(1)));
        }
        names.add("team_membership_schema_triggers");
        names.add("flyway_schema_history");
        return new ArrayList<>(names.stream().map(n -> row("TABLE_NAME", n)).toList());
    }

    List<Map<String, Object>> definers(Fixture f) {
        return new ArrayList<>(
                f.expected.allTriggers.stream()
                        .sorted()
                        .map(n -> row("TRIGGER_NAME", n, "DEFINER", "migrator@localhost"))
                        .toList());
    }

    @Test
    void extensionPassesOnlyToMandatoryHistoricalVerifierNeverMintsCapability() throws Exception {
        var f = new Fixture();
        var query = fullExtension(f, allTables(), definers(f));
        assertThrows(
                PrefixReached.class,
                () ->
                        TournamentResultSchemaVerifier.verify(
                                query, prefix(), candidate(), target()));
    }

    @Test
    void globalUnknownTableOldGuardOrWrongDefinerStopsBeforePrefix() throws Exception {
        var f = new Fixture();
        var tables = allTables();
        tables.add(row("TABLE_NAME", "unknown"));
        var q1 = fullExtension(f, tables, definers(f));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.verify(q1, prefix(), candidate(), target()));
        tables = allTables();
        var tr = definers(f);
        tr.add(row("TRIGGER_NAME", "tr_start_match_guard", "DEFINER", "migrator@localhost"));
        var q2 = fullExtension(f, tables, tr);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.verify(q2, prefix(), candidate(), target()));
        tr = definers(f);
        tr.getFirst().put("DEFINER", "unknown@localhost");
        var q3 = fullExtension(f, allTables(), tr);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.verify(q3, prefix(), candidate(), target()));
    }

    @Test
    void mockSessionWithoutRealConnectionVerificationCannotMintReady() throws Exception {
        var ds = mock(DataSource.class);
        var em = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        var factory = mock(EntityManagerFactory.class);
        var tx = mock(JpaTransactionManager.class);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(factory.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(tx.getEntityManagerFactory()).thenReturn(factory);
        when(tx.getDataSource()).thenReturn(ds);
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        var holder = new org.springframework.orm.jpa.EntityManagerHolder(em);
        holder.setSynchronizedWithTransaction(true);
        org.springframework.jdbc.datasource.ConnectionHandle forbidden =
                () -> {
                    throw new AssertionError("JDBC_FORBIDDEN");
                };
        var jdbc = new org.springframework.jdbc.datasource.ConnectionHolder(forbidden);
        var session = mock(org.hibernate.Session.class);
        when(em.unwrap(org.hibernate.Session.class)).thenReturn(session);
        var env =
                approved()
                        .withProperty(
                                "sporthub.tournament.results.candidate-file",
                                "../docs/database/drafts/tournament-results/V11__tournament_match_results.READY-FOR-REVIEW.sql");
        org.springframework.transaction.support.TransactionSynchronizationManager
                .initSynchronization();
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setCurrentTransactionIsolationLevel(2);
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                factory, holder);
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                ds, jdbc);
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentResultSchemaVerifier.verifyUnit(env, em, tx, ds, prefix()));
            verify(session).doWork(any(org.hibernate.jdbc.Work.class));
            verify(em, never()).createNativeQuery(anyString(), eq(Tuple.class));
            verifyNoInteractions(ds);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .unbindResource(ds);
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .unbindResource(factory);
            org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        }
    }

    @Test
    void factoryDatasourceMismatchRejectsWithoutConnection() {
        var em = mock(EntityManager.class, RETURNS_DEEP_STUBS);
        var factory =
                mock(
                        EntityManagerFactory.class,
                        withSettings()
                                .extraInterfaces(
                                        org.springframework.orm.jpa.EntityManagerFactoryInfo
                                                .class));
        var tx = mock(JpaTransactionManager.class);
        var ds = mock(DataSource.class);
        var other = mock(DataSource.class);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(factory.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(tx.getEntityManagerFactory()).thenReturn(factory);
        when(tx.getDataSource()).thenReturn(ds);
        when(((org.springframework.orm.jpa.EntityManagerFactoryInfo) factory).getDataSource())
                .thenReturn(other);
        assertThrows(
                IllegalStateException.class, () -> TournamentResultSchemaVerifier.unit(em, tx, ds));
        verifyNoInteractions(ds, other);
    }

    @Test
    void promotedRuntimeAndOptionalReviewedSourceResolveToSamePinnedBytes() throws Exception {
        assertArrayEquals(
                candidate(), TournamentResultSchemaVerifier.candidate(new MockEnvironment()));
        assertArrayEquals(
                candidate(),
                TournamentResultSchemaVerifier.candidate(
                        new MockEnvironment()
                                .withProperty(
                                        "sporthub.tournament.results.candidate-file",
                                        "../docs/database/drafts/tournament-results/V11__tournament_match_results.READY-FOR-REVIEW.sql")));
        assertArrayEquals(
                candidate(),
                TournamentResultSchemaVerifier.candidate(
                        new MockEnvironment()
                                .withProperty(
                                        "sporthub.tournament.results.candidate-file",
                                        "src/main/resources/db/migration/"
                                                + TournamentResultSchemaVerifier.SCRIPT)));
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentResultSchemaVerifier.candidate(
                                new MockEnvironment()
                                        .withProperty(
                                                "sporthub.tournament.results.candidate-file",
                                                "src/main/resources/db/migration/"
                                                        + TournamentStartSchemaVerifier.SCRIPT)));
        var all = RuntimeMigrationSelection.sources();
        assertEquals(10, TournamentResultSchemaVerifier.ordered(all).size());
        TournamentResultSchemaVerifier.history(all, candidate(), history());
    }
}
