package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.Receipt;
import com.sporthub.entity.Sport;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class OfficialEntryMaterializerTest {
    EntityManager em;
    EntityManagerFactory emf;
    JpaTransactionManager manager;
    WorkflowTransaction tx;
    OfficialEntryMaterializer writer;
    RegistrationWorkflowV2 registrations;
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    final Instant now = Instant.parse("2026-11-29T01:02:03.123456Z");
    final List<FrozenPlayer> frozen =
            List.of(new FrozenPlayer(7, 70, 2, true, 80L, 90L, -12, "IRON"));
    String requestStatus = "APPROVED";
    Receipt approval;
    Map<String, Object> entry, mapping, saved;
    String failStage;
    int entryInserts, mappingInserts, receiptInserts;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        manager = mock(JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        when(manager.getTransaction(any()))
                .thenAnswer(
                        c -> {
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            TransactionSynchronizationManager.initSynchronization();
                            TransactionSynchronizationManager.bindResource(
                                    emf, new EntityManagerHolder(em));
                            return new SimpleTransactionStatus(true);
                        });
        var sport = new Sport();
        sport.setId(2L);
        when(em.find(Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        TypedQuery<RankSeasonEntity> seasons = mock(TypedQuery.class, RETURNS_SELF);
        when(seasons.getResultList()).thenReturn(List.of());
        when(em.createQuery(
                        startsWith("select s from RankSeasonEntity"), eq(RankSeasonEntity.class)))
                .thenReturn(seasons);
        when(em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(c -> query(c.getArgument(0)));
        when(em.createNativeQuery(anyString())).thenAnswer(c -> query(c.getArgument(0)));
        tx = new WorkflowTransaction(em, manager);
        writer = new OfficialEntryMaterializer(em);
        registrations = mock(RegistrationWorkflowV2.class);
        approval =
                new Receipt(
                        SeasonRegistrationProtocol.VERSION,
                        "00000000-0000-4000-8000-000000000001",
                        "APPROVE",
                        "A".repeat(64),
                        "00000000-0000-4000-8000-000000000001",
                        "17",
                        "4",
                        "3",
                        "5",
                        "PENDING",
                        "APPROVED",
                        1,
                        2,
                        1,
                        now,
                        null,
                        "B".repeat(64),
                        frozen);
        when(registrations.verifiedFrozen(17)).thenReturn(frozen);
    }

    @AfterEach
    void clean() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    <T> T run(Supplier<T> work) {
        try {
            return tx.write(2, scope -> work.get());
        } finally {
            clean();
        }
    }

    OfficialEntryMaterializer.MaterializationReceipt create() {
        return run(() -> writer.materialize(approval, 2, registrations));
    }

    @Test
    void approvedCapturesDistinctGeneratedIdAndDurableReceiptOnlyAfterCommit() {
        var receipt = create();
        assertEquals("901", receipt.tournamentTeamId());
        assertEquals("17", receipt.requestId());
        assertNotEquals(approval.commandId(), receipt.commandId());
        assertEquals(OfficialEntryMaterializer.PROTOCOL, receipt.protocol());
        assertEquals(1, entryInserts);
        assertEquals(1, mappingInserts);
        assertEquals(1, receiptInserts);
        var order = inOrder(em, manager);
        order.verify(em, atLeastOnce()).flush();
        order.verify(manager).commit(any());
        assertEquals(approval.rosterFingerprint(), receipt.rosterFingerprint());
    }

    @Test
    void pendingAndRejectedNeverCreateOfficialEntries() {
        for (String status : List.of("PENDING", "REJECTED")) {
            var invalid =
                    new Receipt(
                            approval.protocol(),
                            approval.commandId(),
                            status.equals("PENDING") ? "SUBMIT" : "REJECT",
                            approval.fingerprint(),
                            approval.auditId(),
                            "17",
                            "4",
                            "3",
                            "5",
                            null,
                            status,
                            0,
                            1,
                            1,
                            now,
                            null,
                            null,
                            List.of());
            assertThrows(
                    RuntimeException.class,
                    () -> run(() -> writer.materialize(invalid, 2, registrations)));
        }
        assertEquals(0, entryInserts);
        verify(manager, times(2)).rollback(any());
    }

    @Test
    void acceptedRetryReturnsOriginalReceiptWithoutAnyInsert() {
        var first = create();
        var second = run(() -> writer.reconcile(approval, registrations));
        assertEquals(first, second);
        assertEquals(1, entryInserts);
        assertEquals(1, mappingInserts);
        assertEquals(1, receiptInserts);
    }

    @Test
    void repeatedMaterializationReconcilesOneToOneAndNeverConsumesCapacityTwice() {
        var first = create();
        assertEquals(first, run(() -> writer.materialize(approval, 2, registrations)));
        assertEquals(1, entryInserts);
        assertEquals(1, mappingInserts);
        assertEquals(1, receiptInserts);
    }

    @Test
    void missingMappingOnRetryIsCorruptionNotPermissionToRecreate() {
        assertThrows(
                RuntimeException.class, () -> run(() -> writer.reconcile(approval, registrations)));
        assertEquals(0, entryInserts);
    }

    @Test
    void legacyPairIsQuarantinedWithoutAdoption() {
        entry =
                map(
                        "id",
                        901L,
                        "tournament_id",
                        4L,
                        "team_id",
                        3L,
                        "registration_status",
                        "APPROVED",
                        "registered_at",
                        now);
        assertThrows(RuntimeException.class, this::create);
        assertNull(mapping);
        assertEquals(0, entryInserts);
    }

    @Test
    void forgedCanonicalIdAndAlteredScopesReject() {
        create();
        assertThrows(RuntimeException.class, () -> run(() -> writer.verify(17, registrations)));
        for (String key : List.of("tournament_id", "team_id", "sport_id", "season_id")) {
            Object original = mapping.get(key);
            mapping.put(key, 999L);
            assertThrows(
                    RuntimeException.class,
                    () -> run(() -> writer.verify(901, registrations)),
                    key);
            mapping.put(key, original);
        }
    }

    @Test
    void fingerprintVersionAndApprovalIdentityMustAllAgree() {
        create();
        for (String key : List.of("roster_fingerprint", "approve_command_id", "approval_version")) {
            Object original = mapping.get(key);
            mapping.put(key, key.equals("approval_version") ? 3L : "C".repeat(64));
            assertThrows(
                    RuntimeException.class,
                    () -> run(() -> writer.verify(901, registrations)),
                    key);
            mapping.put(key, original);
        }
    }

    @Test
    void simulatedConcurrentUniqueViolationRollsBackRatherThanReturningOrRetrying() {
        failStage = "unique";
        assertThrows(EntityExistsException.class, this::create);
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
        assertEquals(1, entryInserts);
        assertEquals(0, receiptInserts);
    }

    @Test
    void pendingOrRejectedRequestCannotCertifyExistingOfficialEntry() {
        create();
        for (String status : List.of("PENDING", "REJECTED")) {
            requestStatus = status;
            assertThrows(
                    RuntimeException.class, () -> run(() -> writer.verify(901, registrations)));
        }
    }

    @Test
    void changedFrozenEvidenceCannotReuseOriginalReceipt() {
        create();
        when(registrations.verifiedFrozen(17))
                .thenReturn(List.of(new FrozenPlayer(7, 70, 3, true, 80L, 90L, 999, "GOLD")));
        assertThrows(RuntimeException.class, () -> run(() -> writer.verify(901, registrations)));
    }

    @Test
    void alteredOrMissingReceiptFailsClosed() {
        create();
        Object original = saved.get("receipt_json");
        saved.put("receipt_json", "{}");
        assertThrows(RuntimeException.class, () -> run(() -> writer.verify(901, registrations)));
        saved.put("receipt_json", original);
        saved.put("command_fingerprint", "C".repeat(64));
        assertThrows(RuntimeException.class, () -> run(() -> writer.verify(901, registrations)));
    }

    @Test
    void gatewayReadsFrozenPlayersWithoutQueryingCurrentMembershipOrRank() {
        create();
        var reader = new WorkflowRosterReader(em, registrations);
        assertEquals(List.of(7L), run(() -> reader.roster(901)));
        verify(registrations, atLeast(2)).verifiedFrozen(17);
        assertEquals(-12, frozen.getFirst().rating());
        assertEquals(2, frozen.getFirst().generation());
    }

    @Test
    void incompleteOfficialInventoryAndUnmappedExtraEntryReject() {
        create();
        run(
                () -> {
                    writer.inventory(4, registrations);
                    return null;
                });
        mapping = null;
        assertThrows(
                RuntimeException.class,
                () ->
                        run(
                                () -> {
                                    writer.inventory(4, registrations);
                                    return null;
                                }));
    }

    @Test
    void failureAtInsertMappingReceiptOrFlushPropagatesRollbackAndNeverCommits() {
        for (String stage : List.of("entry", "mapping", "receipt", "flush")) {
            entry = null;
            mapping = null;
            saved = null;
            failStage = stage;
            clearInvocations(manager);
            if (stage.equals("flush"))
                doThrow(new IllegalStateException("injected flush")).when(em).flush();
            assertThrows(RuntimeException.class, this::create, stage);
            verify(manager).rollback(any());
            verify(manager, never()).commit(any());
        }
    }

    @Test
    void ambiguousCommitNeverReturnsSuccessAndDoesNotAutoRetry() {
        doThrow(new TransactionSystemException("injected uncertain commit"))
                .when(manager)
                .commit(any());
        assertThrows(TransactionSystemException.class, this::create);
        assertEquals(1, entryInserts);
        verify(manager, times(1)).getTransaction(any());
    }

    @Test
    void arbitraryOrUnjoinedTransactionRejectedBeforeAnyWrites() {
        assertThrows(RuntimeException.class, () -> writer.materialize(approval, 2, registrations));
        when(em.isJoinedToTransaction()).thenReturn(false);
        assertThrows(RuntimeException.class, this::create);
        assertEquals(0, entryInserts);
    }

    Query query(String sql) {
        Map<String, Object> p = new HashMap<>();
        Query q = mock(Query.class);
        when(q.setParameter(anyString(), any()))
                .thenAnswer(
                        c -> {
                            p.put(c.getArgument(0), c.getArgument(1));
                            return q;
                        });
        when(q.getResultList()).thenAnswer(c -> select(sql, p).stream().map(this::tuple).toList());
        when(q.getSingleResult())
                .thenAnswer(
                        c -> {
                            assertEquals("SELECT LAST_INSERT_ID()", sql);
                            return 901L;
                        });
        when(q.executeUpdate())
                .thenAnswer(
                        c -> {
                            if (sql.startsWith("INSERT INTO tournament_teams(")) {
                                if ("entry".equals(failStage))
                                    throw new IllegalStateException("injected entry");
                                entryInserts++;
                                entry =
                                        map(
                                                "id",
                                                901L,
                                                "tournament_id",
                                                p.get("t"),
                                                "team_id",
                                                p.get("team"),
                                                "registration_status",
                                                "APPROVED",
                                                "registered_at",
                                                p.get("at"));
                            } else if (sql.startsWith("INSERT INTO tournament_official_entries(")) {
                                if ("unique".equals(failStage))
                                    throw new EntityExistsException(
                                            "simulated competing mapping unique violation");
                                if ("mapping".equals(failStage) || mapping != null)
                                    throw new IllegalStateException("injected/unique mapping");
                                mappingInserts++;
                                mapping =
                                        map(
                                                "request_id",
                                                p.get("r"),
                                                "tournament_team_id",
                                                p.get("e"),
                                                "tournament_id",
                                                p.get("t"),
                                                "team_id",
                                                p.get("team"),
                                                "sport_id",
                                                p.get("sport"),
                                                "season_id",
                                                p.get("s"),
                                                "approve_command_id",
                                                p.get("a"),
                                                "approval_version",
                                                p.get("v"),
                                                "roster_fingerprint",
                                                p.get("f"),
                                                "materialization_command_id",
                                                p.get("c"),
                                                "materialized_at",
                                                p.get("at"));
                            } else if (sql.startsWith(
                                    "INSERT INTO tournament_materialization_receipts(")) {
                                if ("receipt".equals(failStage))
                                    throw new IllegalStateException("injected receipt");
                                receiptInserts++;
                                saved =
                                        map(
                                                "protocol",
                                                p.get("p"),
                                                "command_fingerprint",
                                                p.get("f"),
                                                "receipt_json",
                                                p.get("json"));
                            } else throw new AssertionError("Unexpected write " + sql);
                            return 1;
                        });
        return q;
    }

    List<Map<String, Object>> select(String sql, Map<String, Object> p) throws Exception {
        if (sql.contains("FROM tournament_official_entries")) {
            if (mapping == null) return List.of();
            if (p.containsKey("id")
                    && sql.contains("WHERE tournament_team_id")
                    && !p.get("id").equals(mapping.get("tournament_team_id"))) return List.of();
            return List.of(mapping);
        }
        if (sql.contains("FROM tournament_teams"))
            return entry == null ? List.of() : List.of(entry);
        if (sql.contains("FROM tournament_season_bindings"))
            return List.of(map("season_id", 5L, "sport_id", 2L));
        if (sql.contains("FROM tournaments"))
            return List.of(map("sport_id", 2L, "is_ranked", true, "max_teams", 8L));
        if (sql.contains("FROM teams")) return List.of(map("sport_id", 2L));
        if (sql.contains("FROM tournament_registration_requests"))
            return List.of(
                    map("id", 17L, "status", requestStatus, "version", 2L, "is_ranked", true));
        if (sql.contains("FROM registration_workflow_commands")) {
            if (!approval.commandId().equals(p.get("c")) || !Long.valueOf(2).equals(p.get("v")))
                return List.of();
            return List.of(
                    map(
                            "operation",
                            "APPROVE",
                            "command_fingerprint",
                            approval.fingerprint(),
                            "receipt_json",
                            json.writeValueAsString(approval)));
        }
        if (sql.contains("FROM tournament_materialization_receipts"))
            return saved == null ? List.of() : List.of(saved);
        throw new AssertionError("Unexpected read (current membership/Rank forbidden): " + sql);
    }

    static Map<String, Object> map(Object... v) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < v.length; i += 2) m.put((String) v[i], v[i + 1]);
        return m;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    Tuple tuple(Map<String, Object> values) {
        Tuple t = mock(Tuple.class);
        List<TupleElement<?>> elements = new ArrayList<>();
        for (String key : values.keySet()) {
            TupleElement e = mock(TupleElement.class);
            when(e.getAlias()).thenReturn(key);
            elements.add(e);
            when(t.get(e)).thenReturn(values.get(key));
        }
        when(t.getElements()).thenReturn(elements);
        return t;
    }
}
