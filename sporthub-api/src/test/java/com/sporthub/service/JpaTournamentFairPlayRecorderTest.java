package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.entity.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.digest;

class JpaTournamentFairPlayRecorderTest {
    static final String ID = "00000000-0000-4000-8000-000000000099",
            START = "00000000-0000-4000-8000-000000000001",
            GEN = "A".repeat(64),
            AT = "2026-11-30T01:00:00.123456Z";
    EntityManager em;
    EntityManagerFactory factory;
    JpaTransactionManager manager;
    DataSource ds;
    MatchLifecycleService lifecycle;
    JpaTournamentResultStore ledger;
    JpaTournamentFairPlayRecorder recorder;
    Map<String, Object> physical, state, report, storedReceipt;
    boolean grant = true, active = true, ready = true, corruptReport;
    int writes, authentications;
    List<String> sequence;
    Match match;
    ObjectMapper mapper = new ObjectMapper();

    JpaTournamentResultStore.Row row(Map<String, Object> m) {
        return new JpaTournamentResultStore.Row(m);
    }

    @BeforeEach
    void setup() throws Exception {
        em = mock(EntityManager.class);
        factory = mock(EntityManagerFactory.class);
        ds = mock(DataSource.class);
        manager = new JpaTransactionManager();
        manager.setEntityManagerFactory(factory);
        manager.setDataSource(ds);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(factory.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        var tx = mock(EntityTransaction.class);
        when(tx.isActive()).thenReturn(true);
        when(em.getTransaction()).thenReturn(tx);
        var holder = new EntityManagerHolder(em);
        holder.setSynchronizedWithTransaction(true);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(2);
        TransactionSynchronizationManager.bindResource(factory, holder);
        TransactionSynchronizationManager.bindResource(
                ds,
                new ConnectionHolder(
                        new ConnectionHandle() {
                            public java.sql.Connection getConnection() {
                                throw new AssertionError("JDBC_FORBIDDEN");
                            }
                        }));
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                "manager", "unused", List.of()));
        lifecycle = mock(MatchLifecycleService.class);
        when(lifecycle.seasonPersistenceContext()).thenReturn(em);
        when(lifecycle.seasonTransactionManager()).thenReturn(manager);
        recorder =
                new JpaTournamentFairPlayRecorder(
                        em, lifecycle, mock(WorkflowRosterReader.class), (e, m) -> {});
        ledger = mock(JpaTournamentResultStore.class);
        ReflectionTestUtils.setField(recorder, "ledger", ledger);
        doAnswer(
                        i -> {
                            if (!ready) throw new IllegalStateException("missing schema");
                            return null;
                        })
                .when(ledger)
                .requireSchema();
        match = new Match();
        match.setId(9L);
        sequence = new ArrayList<>();
        physical =
                new HashMap<>(
                        Map.of(
                                "id",
                                9L,
                                "tournament_id",
                                4L,
                                "match_number",
                                1L,
                                "round_id",
                                80L,
                                "tournament_team1_id",
                                901L,
                                "tournament_team2_id",
                                902L,
                                "rank_season_id",
                                5L,
                                "start_version",
                                2L,
                                "policy_id",
                                JpaMatchSeasonCoordinator.POLICY,
                                "status",
                                "IN_PROGRESS"));
        physical.put("actual_start_at", "2026-11-30 00:30:00.000000");
        state =
                new HashMap<>(
                        Map.of(
                                "match_id",
                                9L,
                                "tournament_id",
                                4L,
                                "fixture_number",
                                1L,
                                "sport_id",
                                2L,
                                "season_id",
                                5L,
                                "start_command_id",
                                START,
                                "generation_fingerprint",
                                GEN,
                                "version",
                                3L,
                                "last_command_id",
                                "start-match-command"));
        var original = mock(TournamentStartWriter.Result.class);
        when(original.commandId()).thenReturn(START);
        when(original.generationFingerprint()).thenReturn(GEN);
        when(original.startedAt()).thenReturn(Instant.parse("2026-11-30T00:00:00Z"));
        when(original.fixtures())
                .thenReturn(
                        List.of(new TournamentStartWriter.FixtureRow("9", 1, 1, 1, null, false)));
        when(original.rounds()).thenReturn(List.of(new TournamentStartWriter.RoundRow("80", 1)));
        when(original.entrants())
                .thenReturn(
                        List.of(
                                new TournamentStartWriter.EntrantRow("901", 1, 1, GEN, START),
                                new TournamentStartWriter.EntrantRow("902", 2, 2, GEN, START)));
        when(ledger.startProof(4L))
                .thenReturn(
                        new JpaTournamentResultStore.StartProof(
                                original, null, row(Map.of("sport_id", 2L, "season_id", 5L))));
        when(ledger.policy(4L))
                .thenReturn(com.sporthubrank.persistence.JpaMatchSeasonCoordinator.POLICY);
        when(ledger.verifyChain(any())).thenAnswer(i -> physical.get("status"));
        when(ledger.one(anyString(), any(Object[].class)))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            if (sql.startsWith("SELECT id FROM users"))
                                return row(Map.of("id", 99L));
                            if (sql.startsWith("SELECT * FROM matches")) return row(physical);
                            if (sql.startsWith("SELECT * FROM tournament_match_states"))
                                return row(state);
                            if (sql.startsWith("SELECT * FROM tournament_match_commands"))
                                return row(
                                        Map.of(
                                                "operation",
                                                "START",
                                                "team1_entry_id",
                                                901L,
                                                "team2_entry_id",
                                                902L));
                            if (sql.startsWith("SELECT p.*")) {
                                sequence.add("read-report");
                                if (report == null)
                                    throw new IllegalStateException("missing report");
                                var copy = new HashMap<>(report);
                                if (corruptReport) copy.put("audit_fingerprint", "B".repeat(64));
                                return row(copy);
                            }
                            if (sql.startsWith("SELECT CAST(receipt_json")) {
                                sequence.add("read-receipt");
                                if (storedReceipt == null)
                                    throw new IllegalStateException("missing receipt");
                                return row(storedReceipt);
                            }
                            throw new AssertionError(sql);
                        });
        when(ledger.rows(anyString(), any(Object[].class)))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            if (sql.startsWith("SELECT id FROM users"))
                                return active ? List.of(row(Map.of("id", 99L))) : List.of();
                            if (sql.startsWith("SELECT p.id"))
                                return grant
                                        ? List.of(row(Map.of("permission_id", 45L)))
                                        : List.of();
                            if (sql.contains("FROM tournament_fair_play_reports")) {
                                Object[] args = (Object[]) i.getRawArguments()[1];
                                boolean exists =
                                        report != null
                                                && (!sql.contains("WHERE command_id=:c")
                                                        || report.get("command_id")
                                                                .equals(args[1]));
                                return exists
                                        ? List.of(
                                                row(Map.of("command_id", report.get("command_id"))))
                                        : List.of();
                            }
                            throw new AssertionError(sql);
                        });
        doAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            Object[] params = (Object[]) i.getRawArguments()[1];
                            var a = new HashMap<String, Object>();
                            for (int n = 0; n < params.length; n += 2)
                                a.put((String) params[n], params[n + 1]);
                            writes++;
                            if (sql.startsWith("INSERT INTO tournament_fair_play_reports")) {
                                sequence.add("insert-report");
                                report = new HashMap<>();
                                String[] aliases = {
                                    "c",
                                    "command_id",
                                    "m",
                                    "match_id",
                                    "t",
                                    "tournament_id",
                                    "f",
                                    "fixture_number",
                                    "sport",
                                    "sport_id",
                                    "season",
                                    "season_id",
                                    "start",
                                    "start_command_id",
                                    "generation",
                                    "generation_fingerprint",
                                    "version",
                                    "expected_match_version",
                                    "a",
                                    "team1_entry_id",
                                    "b",
                                    "team2_entry_id",
                                    "home",
                                    "home_fair_play",
                                    "away",
                                    "away_fair_play",
                                    "actor",
                                    "actor_user_id",
                                    "permission",
                                    "attesting_permission_id",
                                    "policy",
                                    "policy_version"
                                };
                                for (int n = 0; n < aliases.length; n += 2)
                                    report.put(aliases[n + 1], a.get(aliases[n]));
                                report.put("finalized_utc", AT);
                                seal();
                            } else if (sql.startsWith(
                                    "INSERT INTO tournament_fair_play_receipts")) {
                                sequence.add("insert-receipt");
                                storedReceipt =
                                        Map.of(
                                                "receipt_json",
                                                a.get("receipt"),
                                                "receipt_fingerprint",
                                                a.get("hash"));
                            } else throw new AssertionError(sql);
                            return null;
                        })
                .when(ledger)
                .update(anyString(), any(Object[].class));
        doAnswer(
                        i -> {
                            sequence.add("flush");
                            return null;
                        })
                .when(em)
                .flush();
        doAnswer(
                        i -> {
                            MatchLifecycleService.AttestationHooks<?> hooks = i.getArgument(2);
                            var retry = hooks.reconcile(() -> authentications++);
                            return retry.isPresent()
                                    ? retry.get()
                                    : hooks.write(match, Instant.parse(AT));
                        })
                .when(lifecycle)
                .attestationCommand(eq(9L), eq("manager"), any());
        clearInvocations(lifecycle);
    }

    void seal() {
        report.put("request_fingerprint", JpaTournamentFairPlayRecorder.requestHash(row(report)));
        report.put(
                "audit_fingerprint",
                digest(
                        "FAIR_PLAY_AUDIT_V1|"
                                + ID
                                + "|"
                                + report.get("request_fingerprint")
                                + "|"
                                + AT));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.unbindResourceIfPossible(factory);
        TransactionSynchronizationManager.unbindResourceIfPossible(ds);
        TransactionSynchronizationManager.clear();
    }

    JpaTournamentFairPlayRecorder.Command input() {
        return new JpaTournamentFairPlayRecorder.Command(ID, 3, 0, -2);
    }

    JpaTournamentFairPlayRecorder.Receipt record() {
        return recorder.record(9, input());
    }

    @Test
    void explicitZeroNegativeServerSealsAndPersistedReceiptInOrder() {
        var receipt = record();
        assertEquals(0, report.get("home_fair_play"));
        assertEquals(-2, report.get("away_fair_play"));
        assertEquals(AT, receipt.finalizedAt());
        assertEquals(
                sequence,
                List.of(
                        "insert-report",
                        "flush",
                        "read-report",
                        "insert-receipt",
                        "flush",
                        "read-report",
                        "read-receipt"));
        assertEquals(2, writes);
        verify(em, never()).persist(any());
    }

    @Test
    void nullPositiveBadUuidAndVersionRejectBeforeAnyWrite() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentFairPlayRecorder.Command(ID, 3, null, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentFairPlayRecorder.Command(ID, 3, 1, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentFairPlayRecorder.Command("bad", 3, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentFairPlayRecorder.Command(ID, 0, 0, 0));
        assertEquals(0, writes);
    }

    @Test
    void missingSchemaOrAuthenticationCannotRouteOrWrite() {
        ready = false;
        assertThrows(IllegalStateException.class, this::record);
        ready = true;
        SecurityContextHolder.clearContext();
        assertThrows(SecurityException.class, this::record);
        verifyNoInteractions(lifecycle);
    }

    @Test
    void inactiveOrRevokedActorRejected() {
        grant = false;
        assertThrows(SecurityException.class, this::record);
        grant = true;
        active = false;
        assertThrows(RuntimeException.class, this::record);
        assertEquals(0, writes);
    }

    @Test
    void wrongOfficialSideAndStaleVersionRejectBeforeInsert() {
        physical.put("tournament_team1_id", 999L);
        assertThrows(RuntimeException.class, this::record);
        physical.put("tournament_team1_id", 901L);
        state.put("version", 4L);
        assertThrows(RuntimeException.class, this::record);
        assertEquals(0, writes);
    }

    @Test
    void invalidStateAndCorruptStartScopeReject() {
        physical.put("status", "SCHEDULED");
        assertThrows(RuntimeException.class, this::record);
        physical.put("status", "IN_PROGRESS");
        state.put("sport_id", 999L);
        assertThrows(RuntimeException.class, this::record);
        assertEquals(0, writes);
    }

    @Test
    void exactRetryReturnsOriginalStoredResponseWithoutNewWrite() {
        var first = record();
        assertEquals(first, record());
        assertEquals(2, writes);
        assertEquals(1, authentications);
    }

    @Test
    void changedPayloadOrOtherActorOrMatchCannotReuseCommand() {
        record();
        assertThrows(
                RuntimeException.class,
                () -> recorder.record(9, new JpaTournamentFairPlayRecorder.Command(ID, 3, -1, -2)));
        report.put("actor_user_id", 98L);
        seal();
        assertThrows(RuntimeException.class, this::record);
        report.put("actor_user_id", 99L);
        report.put("match_id", 10L);
        seal();
        assertThrows(RuntimeException.class, this::record);
        assertEquals(2, writes);
    }

    @Test
    void missingOrCorruptOriginalReceiptRejectsRetry() {
        record();
        var original = storedReceipt;
        storedReceipt = null;
        assertThrows(RuntimeException.class, this::record);
        storedReceipt =
                Map.of(
                        "receipt_json",
                        original.get("receipt_json"),
                        "receipt_fingerprint",
                        "B".repeat(64));
        assertThrows(RuntimeException.class, this::record);
        assertEquals(2, writes);
    }

    @Test
    void serverSealReadbackFailureRollsBackWithoutReceipt() {
        corruptReport = true;
        assertThrows(RuntimeException.class, this::record);
        assertNull(storedReceipt);
        verify(em.getTransaction()).setRollbackOnly();
    }

    @Test
    void flushFailurePropagatesWithoutReceiptOrReplay() {
        doThrow(new PersistenceException("flush")).when(em).flush();
        assertThrows(PersistenceException.class, this::record);
        assertEquals(1, writes);
        assertNull(storedReceipt);
    }

    @Test
    void noAutomaticRegistrationAndWrongUnitRejects() {
        assertFalse(
                JpaTournamentFairPlayRecorder.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
        when(lifecycle.seasonPersistenceContext()).thenReturn(mock(EntityManager.class));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new JpaTournamentFairPlayRecorder(
                                em, lifecycle, mock(WorkflowRosterReader.class), null));
    }

    @Test
    void newCommandCannotCreateSecondFinalReportAndRetryTakesNoLedgerLocks() {
        record();
        assertThrows(
                RuntimeException.class,
                () ->
                        recorder.record(
                                9,
                                new JpaTournamentFairPlayRecorder.Command(
                                        "00000000-0000-4000-8000-000000000098", 3, 0, -2)));
        clearInvocations(ledger);
        assertNotNull(record());
        verify(ledger, never()).one(contains("FOR UPDATE"), any(Object[].class));
        assertEquals(2, writes);
    }

    @Test
    void originalReceiptSurvivesLaterCompletedVersionWithoutSettlement() {
        var original = record();
        state.put("version", 4L);
        physical.put("status", "COMPLETED");
        physical.put("result_sequence", 1L);
        assertEquals(original, record());
        assertEquals(2, writes);
    }

    @Test
    void wrongAttestingPermissionAndImpossibleServerTimeAreRejected() {
        record();
        report.put("attesting_permission_id", 46L);
        seal();
        assertThrows(RuntimeException.class, this::record);
        report.put("attesting_permission_id", 45L);
        report.put("finalized_utc", "2026-11-29T23:00:00.000000Z");
        assertThrows(RuntimeException.class, this::record);
    }

    @Test
    void recorderCanonicalSealsMatchIndependentApprovedSchemaVector() {
        var receipt = record();
        assertEquals(
                "EEDC9846E49AC9193E3104FAD8BCB52AB74A5386A46D0A13E529B12FD7462837",
                receipt.fingerprint());
        assertEquals(
                "509F0EF841AFF90D07C46A3AC62C7C8FE1A0E03990BDF3E8B088D00DA3FA75CF",
                receipt.auditFingerprint());
        assertEquals(
                "65C86E456610E0C4CEC4B8EE0A1D4756D541531B5B586F6D86C4923074D938E9",
                JpaTournamentFairPlayRecorder.receiptHash(receipt));
    }
}
