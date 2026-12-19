package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class TournamentUnrankedSchemaVerifierTest {
    static byte[] bytes() throws Exception {
        return Files.readAllBytes(
                Path.of(
                        "../docs/database/drafts/unranked-match/V12__unranked_match_workflow.READY-FOR-REVIEW.sql"));
    }

    static Map<String, byte[]> sources() {
        return RuntimeMigrationSelection.sources();
    }

    TournamentResultSchemaVerifierTest.Fixture fixture() throws Exception {
        return new TournamentResultSchemaVerifierTest.Fixture(
                TournamentUnrankedSchemaVerifier.model(sources(), bytes()));
    }

    @Test
    void canonicalInventoryHasForwardCheckEightReplacementsAndModeGuard() throws Exception {
        String sql = TournamentUnrankedSchemaVerifier.source(sources(), bytes());
        assertEquals(
                TournamentUnrankedSchemaVerifier.SHA, MembershipMigrationManifest.sha(bytes()));
        assertEquals(8, TournamentUnrankedSchemaVerifier.REPLACED.size());
        assertFalse(sql.contains("CREATE TABLE"));
        var f = fixture();
        f.verify();
        assertTrue(
                f.expected
                        .model
                        .tables
                        .get("matches")
                        .checks
                        .get("ck_match_season_provenance")
                        .contains("UNRANKED_SEASON_MATCH_V1"));
        for (String name : TournamentUnrankedSchemaVerifier.REPLACED)
            assertEquals(
                    1,
                    f.expected.model.triggers.stream().filter(t -> t.name().equals(name)).count());
        var mode =
                f.expected.model.triggers.stream()
                        .filter(t -> t.name().equals("tr_unranked_mode_guard"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(3, mode.order());
        assertTrue(sql.contains("p.rank_id IS NULL AND p.enrollment_id IS NULL"));
        assertTrue(sql.contains("rating_processed_at IS NULL"));
        assertTrue(sql.contains("ranked_mode=1 AND ("));
    }

    @Test
    void corruptBytesDuplicatesMissingAndUnknownObjectsCannotAuthenticate() throws Exception {
        String good = new String(bytes(), StandardCharsets.UTF_8);
        for (String bad :
                List.of(
                        good + "-- drift\n",
                        good.replace("\n", "\r\n"),
                        "\uFEFF" + good,
                        good.replace("tr_result_actual_insert", "tr_result_participant_insert"),
                        good.replace("ranked_mode=1", "ranked_mode=0")))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentUnrankedSchemaVerifier.source(
                                    sources(), bad.getBytes(StandardCharsets.UTF_8)));
        var missing = new HashMap<>(sources());
        missing.remove(TournamentResultSchemaVerifier.SCRIPT);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentUnrankedSchemaVerifier.source(missing, bytes()));
        var extra = new HashMap<>(sources());
        extra.put("V12__unknown.sql", bytes());
        assertThrows(
                IllegalStateException.class,
                () -> TournamentUnrankedSchemaVerifier.source(extra, bytes()));
    }

    @Test
    void oldGuardBodyOrCheckOrderMissingHistoryObjectsFailClosed() throws Exception {
        var old =
                TournamentResultSchemaVerifier.model(
                        sources(), sources().get(TournamentResultSchemaVerifier.SCRIPT));
        for (String category :
                List.of(
                        "COLUMNS",
                        "STATISTICS",
                        "KEY_COLUMN_USAGE",
                        "TABLE_CONSTRAINTS",
                        "TRIGGERS")) {
            var f = fixture();
            f.facts.get(category).removeFirst();
            assertThrows(IllegalStateException.class, f::verify, category);
        }
        var f = fixture();
        var guard =
                f.facts.get("TRIGGERS").stream()
                        .filter(r -> "tr_result_actual_insert".equals(r.get("TRIGGER_NAME")))
                        .findFirst()
                        .orElseThrow();
        guard.put(
                "ACTION_STATEMENT",
                old.model.triggers.stream()
                        .filter(t -> t.name().equals("tr_result_actual_insert"))
                        .findFirst()
                        .orElseThrow()
                        .body());
        assertThrows(IllegalStateException.class, f::verify);
        f = fixture();
        f.facts.get("TRIGGERS").getLast().put("ACTION_ORDER", 999);
        assertThrows(IllegalStateException.class, f::verify);
        f = fixture();
        f.facts.get("TABLE_CONSTRAINTS").stream()
                .filter(r -> "ck_match_season_provenance".equals(r.get("CONSTRAINT_NAME")))
                .findFirst()
                .orElseThrow()
                .put("CHECK_CLAUSE", "1=1");
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void fullTwelveHistoryRequiredAndAllOlderPinsRemainAuthoritative() throws Exception {
        var h = new ArrayList<>(TournamentResultSchemaVerifierTest.history());
        h.add(
                new SeasonRegistrationCandidate.Applied(
                        12,
                        "12",
                        TournamentUnrankedSchemaVerifier.SCRIPT,
                        MembershipMigrationManifest.checksum(
                                TournamentUnrankedSchemaVerifier.SCRIPT,
                                new String(bytes(), StandardCharsets.UTF_8)),
                        true,
                        "SQL"));
        TournamentUnrankedSchemaVerifier.history(sources(), bytes(), h);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.history(
                                sources(), bytes(), h.subList(0, 11)));
        var bad = new ArrayList<>(h);
        bad.set(
                11,
                new SeasonRegistrationCandidate.Applied(
                        12, "12", TournamentUnrankedSchemaVerifier.SCRIPT, 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentUnrankedSchemaVerifier.history(sources(), bytes(), bad));
        Collections.swap(bad, 10, 11);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentUnrankedSchemaVerifier.history(sources(), bytes(), bad));
    }

    @Test
    void historicalPrefixIsElevenAndPromotedV12StillRequiresApproval() throws Exception {
        assertEquals(11, sources().size());
        assertFalse(sources().containsKey(TournamentUnrankedSchemaVerifier.SCRIPT));
        assertArrayEquals(
                Files.readAllBytes(
                        Path.of(
                                "src/main/resources/db/migration/"
                                        + TournamentUnrankedSchemaVerifier.SCRIPT)),
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT));
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verifyUnit(
                                new MockEnvironment(), null, null, null));
        assertEquals(
                0,
                Arrays.stream(TournamentUnrankedSchemaVerifier.Ready.class.getConstructors())
                        .count());
        TournamentResultSchemaVerifier.source(
                sources(), sources().get(TournamentResultSchemaVerifier.SCRIPT));
    }

    @Test
    void sqlStatementDelimitersParenthesesAndImmutableReceiptAreRetained() throws Exception {
        String sql = new String(bytes(), StandardCharsets.UTF_8);
        assertEquals(1, sql.split("DELIMITER \\$\\$", -1).length - 1);
        assertEquals(9, sql.split("END\\$\\$", -1).length - 1);
        boolean quoted = false;
        int depth = 0;
        for (char c : sql.replaceAll("(?m)--.*$", "").toCharArray()) {
            if (c == '\'') quoted = !quoted;
            else if (!quoted && c == '(') depth++;
            else if (!quoted && c == ')') {
                depth--;
                assertTrue(depth >= 0);
            }
        }
        assertFalse(quoted);
        assertEquals(0, depth);
        assertTrue(sql.contains("V11 receipt identity mismatch"));
        assertTrue(sql.contains("V11 immutable START topology"));
        assertTrue(sql.contains("FOLLOWS tr_start_tournament_status"));
    }

    @Test
    void flywayMysqlParserReadsAllEighteenStatementsWithoutExecution() throws Exception {
        String sql = TournamentUnrankedSchemaVerifier.source(sources(), bytes());
        var config = new org.flywaydb.core.api.configuration.ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        var statements = new ArrayList<String>();
        try (var parsed =
                new org.flywaydb.database.mysql.MySQLParser(
                                config, new org.flywaydb.core.internal.parser.ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        TournamentUnrankedSchemaVerifier.SCRIPT, sql))) {
            while (parsed.hasNext()) {
                var statement = parsed.next().getSql();
                assertFalse(statement.contains("DELIMITER"));
                statements.add(statement);
            }
        }
        assertEquals(18, statements.size());
        assertEquals(8, statements.stream().filter(s -> s.startsWith("DROP TRIGGER")).count());
        assertEquals(9, statements.stream().filter(s -> s.startsWith("CREATE TRIGGER")).count());
    }

    @Test
    void mockedMetadataOrSessionCannotMintProductionReadiness() throws Exception {
        var env =
                TournamentResultSchemaVerifierTest.approved()
                        .withProperty(
                                "sporthub.tournament.unranked.schema-verification-approved", "true")
                        .withProperty(
                                "sporthub.tournament.unranked.approved-v12-sha256",
                                TournamentUnrankedSchemaVerifier.SHA)
                        .withProperty(
                                "sporthub.tournament.unranked.candidate-file",
                                "../docs/database/drafts/unranked-match/V12__unranked_match_workflow.READY-FOR-REVIEW.sql");
        var em =
                org.mockito.Mockito.mock(
                        jakarta.persistence.EntityManager.class,
                        org.mockito.Mockito.RETURNS_DEEP_STUBS);
        var factory = org.mockito.Mockito.mock(jakarta.persistence.EntityManagerFactory.class);
        var ds = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        var tx = org.mockito.Mockito.mock(org.springframework.orm.jpa.JpaTransactionManager.class);
        var session = org.mockito.Mockito.mock(org.hibernate.Session.class);
        org.mockito.Mockito.when(em.getEntityManagerFactory()).thenReturn(factory);
        org.mockito.Mockito.when(factory.getProperties())
                .thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        org.mockito.Mockito.when(tx.getEntityManagerFactory()).thenReturn(factory);
        org.mockito.Mockito.when(tx.getDataSource()).thenReturn(ds);
        org.mockito.Mockito.when(em.isOpen()).thenReturn(true);
        org.mockito.Mockito.when(em.isJoinedToTransaction()).thenReturn(true);
        org.mockito.Mockito.when(em.unwrap(org.hibernate.Session.class)).thenReturn(session);
        var holder = new org.springframework.orm.jpa.EntityManagerHolder(em);
        holder.setSynchronizedWithTransaction(true);
        org.springframework.jdbc.datasource.ConnectionHandle forbidden =
                () -> {
                    throw new AssertionError("CONNECTION_FORBIDDEN");
                };
        var jdbc = new org.springframework.jdbc.datasource.ConnectionHolder(forbidden);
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
                    () -> TournamentUnrankedSchemaVerifier.verifyUnit(env, em, tx, ds));
            org.mockito.Mockito.verify(session)
                    .doWork(org.mockito.ArgumentMatchers.any(org.hibernate.jdbc.Work.class));
            org.mockito.Mockito.verify(em, org.mockito.Mockito.never())
                    .createNativeQuery(
                            org.mockito.ArgumentMatchers.anyString(),
                            org.mockito.ArgumentMatchers.eq(jakarta.persistence.Tuple.class));
            org.mockito.Mockito.verifyNoInteractions(ds);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .unbindResource(ds);
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .unbindResource(factory);
            org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        }
    }

    static final class BaseReached extends RuntimeException {}

    java.util.function.Function<String, List<Map<String, Object>>> complete(
            TournamentResultSchemaVerifierTest.Fixture f,
            List<Map<String, Object>> tables,
            List<Map<String, Object>> triggers,
            boolean wrongServer)
            throws Exception {
        var history = new ArrayList<Map<String, Object>>();
        for (var h : TournamentResultSchemaVerifierTest.history())
            history.add(
                    TournamentResultSchemaVerifierTest.row(
                            "installed_rank",
                            h.rank(),
                            "version",
                            h.version(),
                            "script",
                            h.script(),
                            "checksum",
                            h.checksum(),
                            "success",
                            1,
                            "type",
                            "SQL"));
        history.add(
                TournamentResultSchemaVerifierTest.row(
                        "installed_rank",
                        12,
                        "version",
                        "12",
                        "script",
                        TournamentUnrankedSchemaVerifier.SCRIPT,
                        "checksum",
                        MembershipMigrationManifest.checksum(
                                TournamentUnrankedSchemaVerifier.SCRIPT,
                                new String(bytes(), StandardCharsets.UTF_8)),
                        "success",
                        1,
                        "type",
                        "SQL"));
        return sql -> {
            if (sql.equals(TournamentResultSchemaVerifier.IDENTITY)) {
                var rows = TournamentResultSchemaVerifierTest.identity();
                if (wrongServer) rows.getFirst().put("uuid", "wrong");
                return rows;
            }
            if (sql.startsWith("SELECT DEFAULT_CHARACTER_SET_NAME"))
                return List.of(
                        TournamentResultSchemaVerifierTest.row(
                                "charset", "utf8mb4", "collation", "utf8mb4_0900_ai_ci"));
            if (sql.equals(
                    "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank"))
                return history;
            if (sql.equals(
                    "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"))
                return tables;
            if (sql.equals(
                    "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()"))
                return triggers;
            if (sql.equals("SELECT CURRENT_USER() AS principal,CURRENT_ROLE() AS roles"))
                throw new BaseReached();
            return f.query(sql);
        };
    }

    List<Map<String, Object>> definers(TournamentResultSchemaVerifierTest.Fixture f) {
        var names = new TreeSet<>(f.expected.allTriggers);
        names.add("tr_unranked_mode_guard");
        return new ArrayList<>(
                names.stream()
                        .map(
                                n ->
                                        TournamentResultSchemaVerifierTest.row(
                                                "TRIGGER_NAME", n, "DEFINER", "migrator@localhost"))
                        .toList());
    }

    @Test
    void completeForwardMetadataMustReachUnchangedMembershipAndGrantVerification()
            throws Exception {
        var f = fixture();
        var q =
                complete(
                        f,
                        new TournamentResultSchemaVerifierTest().allTables(),
                        definers(f),
                        false);
        assertThrows(
                BaseReached.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verify(
                                q,
                                sources(),
                                bytes(),
                                TournamentResultSchemaVerifierTest.target()));
    }

    @Test
    void globalDriftOldTriggerOrWrongDefinerRejectsBeforeBase() throws Exception {
        var f = fixture();
        var tables = new TournamentResultSchemaVerifierTest().allTables();
        tables.add(TournamentResultSchemaVerifierTest.row("TABLE_NAME", "unknown"));
        var q = complete(f, tables, definers(f), false);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verify(
                                q,
                                sources(),
                                bytes(),
                                TournamentResultSchemaVerifierTest.target()));
        var triggers = definers(f);
        triggers.add(
                TournamentResultSchemaVerifierTest.row(
                        "TRIGGER_NAME", "tr_start_match_guard", "DEFINER", "migrator@localhost"));
        var q2 = complete(f, new TournamentResultSchemaVerifierTest().allTables(), triggers, false);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verify(
                                q2,
                                sources(),
                                bytes(),
                                TournamentResultSchemaVerifierTest.target()));
        triggers = definers(f);
        triggers.getFirst().put("DEFINER", "other@localhost");
        var q3 = complete(f, new TournamentResultSchemaVerifierTest().allTables(), triggers, false);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verify(
                                q3,
                                sources(),
                                bytes(),
                                TournamentResultSchemaVerifierTest.target()));
    }

    @Test
    void wrongServerCannotEstablishForwardIdentity() throws Exception {
        var f = fixture();
        var q =
                complete(
                        f, new TournamentResultSchemaVerifierTest().allTables(), definers(f), true);
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentUnrankedSchemaVerifier.verify(
                                q,
                                sources(),
                                bytes(),
                                TournamentResultSchemaVerifierTest.target()));
    }
}
