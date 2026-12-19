package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.TournamentStartSchemaVerifier;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import jakarta.persistence.*;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

public class TournamentStartWriterTest {
    EntityManager em = mock(EntityManager.class);
    EntityManagerFactory emf = mock(EntityManagerFactory.class);
    JpaTransactionManager manager = mock(JpaTransactionManager.class);
    TournamentStartSchemaVerifier.Ready ready = mock(TournamentStartSchemaVerifier.Ready.class);
    RegistrationWorkflowV2 registrations = mock(RegistrationWorkflowV2.class);
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    Instant now = Instant.parse("2026-11-29T10:00:00.123456Z"),
            proof = Instant.parse("2026-11-01T00:00:00Z");
    Tournament t = new Tournament();
    Sport sport = new Sport();
    RankSeasonEntity season = mock(RankSeasonEntity.class);
    Map<String, List<Map<String, Object>>> db = new HashMap<>();
    Map<Long, TournamentRound> rounds = new LinkedHashMap<>();
    Map<Long, Match> matches = new LinkedHashMap<>();
    long sequence = 1000, stateVersion = 1;
    String fail;
    boolean active = true, granted = true, closed = true, provenance = true, pending;
    ReentrantLock serial = new ReentrantLock();
    ThreadLocal<Map<String, List<Map<String, Object>>>> backup = new ThreadLocal<>();
    TournamentStartWriter writer;
    ThreadLocal<Map<Long, Match>> matchBackup = new ThreadLocal<>();
    ThreadLocal<Map<Long, TournamentRound>> roundBackup = new ThreadLocal<>();
    ThreadLocal<Long> versionBackup = new ThreadLocal<>();
    ThreadLocal<String> statusBackup = new ThreadLocal<>();

    static Map<String, Object> row(Object... v) {
        return OfficialEntryMaterializerTest.map(v);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.isOpen()).thenReturn(true);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        when(manager.getTransaction(any()))
                .thenAnswer(
                        c -> {
                            serial.lock();
                            var copy = new HashMap<String, List<Map<String, Object>>>();
                            db.forEach(
                                    (k, v) ->
                                            copy.put(
                                                    k,
                                                    v.stream()
                                                            .map(HashMap::new)
                                                            .map(x -> (Map<String, Object>) x)
                                                            .collect(
                                                                    java.util.stream.Collectors
                                                                            .toCollection(
                                                                                    ArrayList
                                                                                            ::new))));
                            backup.set(copy);
                            matchBackup.set(new LinkedHashMap<>(matches));
                            roundBackup.set(new LinkedHashMap<>(rounds));
                            versionBackup.set(stateVersion);
                            statusBackup.set(t.getStatus());
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            TransactionSynchronizationManager.initSynchronization();
                            TransactionSynchronizationManager.bindResource(
                                    emf, new EntityManagerHolder(em));
                            return new SimpleTransactionStatus(true);
                        });
        doAnswer(
                        c -> {
                            end();
                            if ("commit".equals(fail))
                                throw new TransactionSystemException("simulated uncertain commit");
                            return null;
                        })
                .when(manager)
                .commit(any());
        doAnswer(
                        c -> {
                            db.clear();
                            db.putAll(backup.get());
                            rounds.clear();
                            rounds.putAll(roundBackup.get());
                            matches.clear();
                            matches.putAll(matchBackup.get());
                            stateVersion = versionBackup.get();
                            t.setStatus(statusBackup.get());
                            end();
                            return null;
                        })
                .when(manager)
                .rollback(any());
        sport.setId(2L);
        sport.setStatus(SportStatus.ACTIVE);
        when(em.find(Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        when(em.find(eq(User.class), anyLong(), eq(LockModeType.PESSIMISTIC_WRITE)))
                .thenAnswer(
                        c -> {
                            var u = new User();
                            u.setId(c.getArgument(1));
                            u.setStatus(UserStatus.ACTIVE);
                            return u;
                        });
        when(season.getId()).thenReturn(5L);
        when(season.snapshot())
                .thenAnswer(
                        c ->
                                new RankCreationPolicy.Season(
                                        5,
                                        2,
                                        RankCreationPolicy.SeasonStatus.ACTIVE,
                                        2,
                                        proof,
                                        Instant.parse("2027-01-01T00:00:00Z"),
                                        proof));
        TypedQuery<RankSeasonEntity> seasons = mock(TypedQuery.class, RETURNS_SELF);
        when(seasons.getResultList()).thenReturn(List.of(season));
        when(em.createQuery(
                        startsWith("select s from RankSeasonEntity"), eq(RankSeasonEntity.class)))
                .thenReturn(seasons);
        TypedQuery<UserSportRank> ranks = mock(TypedQuery.class, RETURNS_SELF);
        when(ranks.getResultList()).thenReturn(List.of());
        when(em.createQuery(startsWith("select r from UserSportRank"), eq(UserSportRank.class)))
                .thenReturn(ranks);
        User creator = new User();
        creator.setId(1L);
        t.setId(4L);
        t.setSport(sport);
        t.setCreatedBy(creator);
        t.setStatus("UPCOMING");
        t.setBracketType("SINGLE_ELIMINATION");
        t.setStartDate(java.time.LocalDate.of(2026, 12, 1));
        t.setEndDate(java.time.LocalDate.of(2026, 12, 2));
        t.setMaxTeams(8);
        t.setMatchDurationMinutes(30);
        when(em.find(Tournament.class, 4L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(t);
        when(em.find(eq(Team.class), anyLong(), eq(LockModeType.PESSIMISTIC_WRITE)))
                .thenAnswer(
                        c -> {
                            var team = new Team();
                            team.setId(c.getArgument(1));
                            team.setSport(sport);
                            return team;
                        });
        when(em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(c -> query(c.getArgument(0), true));
        when(em.createNativeQuery(anyString())).thenAnswer(c -> query(c.getArgument(0), false));
        when(em.getReference(eq(TournamentTeam.class), any()))
                .thenAnswer(
                        c -> {
                            var e = new TournamentTeam();
                            e.setId(c.getArgument(1));
                            e.setTournament(t);
                            return e;
                        });
        doAnswer(
                        c -> {
                            Object value = c.getArgument(0);
                            if (value instanceof TournamentRound r) {
                                r.setId(++sequence);
                                rounds.put(r.getId(), r);
                            } else if (value instanceof Match m) {
                                m.setId(++sequence);
                                matches.put(m.getId(), m);
                            } else fail("Unexpected JPA write");
                            return null;
                        })
                .when(em)
                .persist(any());
        writer =
                new TournamentStartWriter(
                        em, manager, registrations, ready, Clock.fixed(now, ZoneOffset.UTC));
    }

    void end() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
        serial.unlock();
    }

    @AfterEach
    void clean() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) end();
    }

    TournamentStartWriter.Command command() {
        return new TournamentStartWriter.Command("00000000-0000-4000-8000-000000000001", 1);
    }

    <T> T evidence(Supplier<T> work) {
        try (var official = mockConstruction(OfficialEntryMaterializer.class);
                var reader =
                        mockConstruction(
                                WorkflowRosterReader.class,
                                (m, context) ->
                                        when(m.entry(anyLong()))
                                                .thenAnswer(
                                                        c -> {
                                                            long id = c.getArgument(0);
                                                            var receipt =
                                                                    new OfficialEntryMaterializer
                                                                            .MaterializationReceipt(
                                                                            OfficialEntryMaterializer
                                                                                    .PROTOCOL,
                                                                            String.format(
                                                                                    "00000000-0000-4000-8000-%012d",
                                                                                    id),
                                                                            "00000000-0000-4000-8000-999999999999",
                                                                            "A".repeat(64),
                                                                            Long.toString(id - 100),
                                                                            Long.toString(id),
                                                                            "4",
                                                                            Long.toString(id - 90),
                                                                            "2",
                                                                            "5",
                                                                            2,
                                                                            "B".repeat(64),
                                                                            now.minusSeconds(60),
                                                                            "A".repeat(64));
                                                            return new OfficialEntryMaterializer
                                                                    .Verified(
                                                                    receipt,
                                                                    List.of(
                                                                            new SeasonRegistrationPolicy
                                                                                    .FrozenPlayer(
                                                                                    id - 94,
                                                                                    70 + id, 1,
                                                                                    true, 80L + id,
                                                                                    90L + id, 0,
                                                                                    "IRON")));
                                                        }))) {
            return work.get();
        }
    }

    TournamentStartWriter.Result start() {
        return evidence(() -> writer.start(1, 4, command()));
    }

    @Test
    void progressedStructureRequiresTheConfiguredResultReplayVerifier() {
        var original = start();
        matches.values().iterator().next().setStatus("COMPLETED");
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> evidence(() -> writer.read(1, 4)));
        var replay = new java.util.concurrent.atomic.AtomicInteger();
        writer.configureCurrentStructureVerifier(
                id -> {
                    assertEquals(4, id);
                    replay.incrementAndGet();
                    return new com.sporthub.service.TournamentResultWorkflow.View(
                            "TOURNAMENT_RESULT_V1",
                            "4",
                            original.commandId(),
                            original.generationFingerprint(),
                            List.of(),
                            List.of());
                });
        var result = evidence(() -> writer.read(1, 4));
        assertEquals(3, result.fixtures().size());
        assertEquals(1, replay.get());
    }

    @Test
    void failedResultReplayAndChangedImmutableTopologyStillRejectStructureReads() {
        start();
        matches.values().iterator().next().setStatus("IN_PROGRESS");
        writer.configureCurrentStructureVerifier(
                id -> {
                    throw new com.sporthub.exception.ConflictException("CORRUPT_RESULT_LEDGER");
                });
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> evidence(() -> writer.read(1, 4)));
        matches.values().iterator().next().setMatchNumber(999);
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> evidence(() -> writer.read(1, 4)));
    }

    @Test
    void readinessRunsTheRealLockedPreflightWithoutGeneratingAnything() {
        var result = evidence(() -> writer.readiness(1, 4));
        assertTrue(result.available());
        assertTrue(result.ready());
        assertEquals("1", result.expectedVersion());
        assertEquals(3, result.officialTeams());
        assertEquals(3, result.initialMatches());
        assertTrue(result.blockers().isEmpty());
        assertNotNull(result.options());
        assertTrue(matches.isEmpty());
        assertTrue(rounds.isEmpty());
        assertTrue(table("tournament_starts").isEmpty());
        assertEquals("UPCOMING", t.getStatus());
        assertEquals(1, stateVersion);
        verify(em, never()).persist(any());
        var generated = start();
        assertEquals(3, generated.fixtures().size());
        assertEquals(result.options(), generated.options());
    }

    @Test
    void readinessReturnsSafeSpecificBlockersAndNeverFabricatesGlobalAvailabilityAsReady() {
        closed = false;
        assertEquals(
                List.of("REGISTRATION_CLOSURE_REQUIRED"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        closed = true;
        pending = true;
        assertEquals(
                List.of("PENDING_REGISTRATIONS_REMAIN"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        pending = false;
        provenance = false;
        assertEquals(
                List.of("SEASON_PROVENANCE_REQUIRED"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        provenance = true;
        t.setMaxTeams(2);
        assertEquals(
                List.of("UNSUPPORTED_OFFICIAL_COUNT"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        t.setMaxTeams(8);
        t.setStatus("CANCELLED");
        assertEquals(
                List.of("TOURNAMENT_NOT_ELIGIBLE"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        t.setStatus("UPCOMING");
        t.setMatchDurationMinutes(0);
        assertEquals(
                List.of("START_CLOCK_OR_DURATION_INVALID"),
                evidence(() -> writer.readiness(1, 4)).blockers());
        assertTrue(matches.isEmpty());
        verify(em, never()).persist(any());
    }

    @Test
    void readinessRequiresPersistedPermissionAndReturnsNoScopedDataToUnauthorizedActors() {
        granted = false;
        assertThrows(SecurityException.class, () -> writer.readiness(1, 4));
        granted = true;
        active = false;
        assertThrows(SecurityException.class, () -> writer.readiness(1, 4));
        verify(em, never()).persist(any());
    }

    @Test
    void readinessRejectsMissingFrozenProofWithoutInferringPlayersOrCreatingRanks() {
        try (var materializer = mockConstruction(OfficialEntryMaterializer.class);
                var roster =
                        mockConstruction(
                                WorkflowRosterReader.class,
                                (m, c) ->
                                        when(m.entry(anyLong()))
                                                .thenThrow(
                                                        new com.sporthub.exception
                                                                .ConflictException(
                                                                "corrupt roster details")))) {
            assertEquals(
                    List.of("OFFICIAL_ROSTER_EVIDENCE_REQUIRED"),
                    writer.readiness(1, 4).blockers());
            assertTrue(matches.isEmpty());
            verify(em, never()).persist(any());
        }
    }

    @Test
    void alreadyStartedReadinessReconcilesTheOriginalStructureAndCannotStartAgain() {
        var original = start();
        var result = evidence(() -> writer.readiness(1, 4));
        assertFalse(result.ready());
        assertTrue(result.alreadyStarted());
        assertEquals(List.of("ALREADY_STARTED"), result.blockers());
        assertEquals(original.version(), result.expectedVersion());
        assertEquals(3, matches.size());
    }

    @Test
    void readinessObservesVersionButDoesNotAuthorizeAStaleCommand() {
        stateVersion = 5;
        assertEquals("5", evidence(() -> writer.readiness(1, 4)).expectedVersion());
        assertThrows(com.sporthub.exception.ConflictException.class, this::start);
        assertTrue(matches.isEmpty());
    }

    @Test
    void v11InitialTopologyIsBuiltBeforeFreezeAndDoesNotPretendToStartMatches() throws Exception {
        String sql =
                java.nio.file.Files.readString(
                        java.nio.file.Path.of(
                                "src/main/resources/db/migration/V11__tournament_match_results.sql"));
        String guard =
                sql.substring(
                        sql.indexOf("CREATE TRIGGER tr_result_match_guard"),
                        sql.indexOf("CREATE TRIGGER tr_result_state_update"));
        assertTrue(guard.contains("s.capture_state='FROZEN'"));
        assertTrue(guard.contains("V11 prepared versioned command required"));
        assertTrue(guard.contains("V11 immutable START topology"));
        var phases = new ArrayList<String>();
        doAnswer(
                        i -> {
                            phases.add(
                                    table("tournament_starts").isEmpty()
                                            ? "EMPTY"
                                            : String.valueOf(
                                                    table("tournament_starts")
                                                            .getFirst()
                                                            .get("capture_state")));
                            return null;
                        })
                .when(em)
                .flush();
        start();
        assertTrue(phases.contains("BUILDING"));
        assertEquals("FROZEN", phases.getLast());
        assertTrue(
                matches.values().stream()
                        .allMatch(
                                m ->
                                        "CREATED".equals(m.getStatus())
                                                && m.getActualStartAt() == null
                                                && m.getTeam1Score() == null
                                                && m.getTeam2Score() == null));
    }

    @Test
    void actualWriterPersistsRoundsMatchesSnapshotsReceiptAndReadsAgainAfterCommit() {
        var result = start();
        assertEquals("2", result.version());
        assertEquals(3, matches.size());
        assertEquals(3, rounds.size());
        assertEquals("ONGOING", t.getStatus());
        assertTrue(
                matches.values().stream()
                        .allMatch(
                                m ->
                                        m.getStatus().equals("CREATED")
                                                && m.getWinnerTournamentTeam() == null
                                                && m.getTeam1Score() == null));
        var read = evidence(() -> writer.read(1, 4));
        assertEquals(result, read);
        assertEquals(1, table("tournament_starts").size());
        verify(manager, times(2)).commit(any());
    }

    @Test
    void exactRetryReturnsOriginalDurableResultAndConflictDoesNotRecapture() {
        var first = start();
        assertEquals(first, start());
        assertThrows(
                RuntimeException.class,
                () ->
                        evidence(
                                () ->
                                        writer.start(
                                                1,
                                                4,
                                                new TournamentStartWriter.Command(
                                                        "00000000-0000-4000-8000-000000000002",
                                                        1))));
        assertEquals(3, matches.size());
    }

    @Test
    void actorClosurePendingAndSeasonEvidenceRejectBeforeGeneration() {
        for (String kind : List.of("grant", "inactive", "closure", "pending", "provenance")) {
            granted = !kind.equals("grant");
            active = !kind.equals("inactive");
            closed = !kind.equals("closure");
            pending = kind.equals("pending");
            provenance = !kind.equals("provenance");
            assertThrows(RuntimeException.class, this::start, kind);
            assertTrue(table("tournament_starts").isEmpty());
            assertTrue(matches.isEmpty());
        }
    }

    @Test
    void injectedWriteFailureCallsRollbackAndNeverReturnsReceipt() {
        fail = "tournament_start_fixtures";
        assertThrows(RuntimeException.class, this::start);
        assertTrue(table("tournament_starts").isEmpty());
        assertTrue(matches.isEmpty());
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    @Test
    void commitFailureNeverReturnsSuccessOrAutomaticallyRetries() {
        fail = "commit";
        assertThrows(TransactionSystemException.class, this::start);
        verify(manager, times(1)).getTransaction(any());
    }

    @Test
    void wrongPersistenceUnitIsRejected() {
        var other = mock(JpaTransactionManager.class);
        when(other.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(other.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentStartWriter(
                                em, other, registrations, ready, Clock.systemUTC()));
    }

    @Test
    void missingVerificationFailsBeforeTransaction() {
        doThrow(new IllegalStateException("not verified")).when(ready).recheck();
        assertThrows(IllegalStateException.class, this::start);
        verify(manager, never()).getTransaction(any());
    }

    @Test
    void concurrentDifferentCommandsHaveOneSimulatedOwningWinner() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a =
                    pool.submit(
                            () -> {
                                try {
                                    evidence(() -> writer.start(1, 4, command()));
                                    return true;
                                } catch (RuntimeException e) {
                                    return false;
                                }
                            });
            var b =
                    pool.submit(
                            () -> {
                                try {
                                    evidence(
                                            () ->
                                                    writer.start(
                                                            1,
                                                            4,
                                                            new TournamentStartWriter.Command(
                                                                    "00000000-0000-4000-8000-000000000002",
                                                                    1)));
                                    return true;
                                } catch (RuntimeException e) {
                                    return false;
                                }
                            });
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(1, table("tournament_starts").size());
        } finally {
            pool.shutdownNow();
        }
    }

    List<Map<String, Object>> table(String name) {
        return db.computeIfAbsent(name, k -> new ArrayList<>());
    }

    Query query(String sql, boolean tuples) {
        var params = new HashMap<String, Object>();
        Query q = mock(Query.class);
        when(q.setParameter(anyString(), any()))
                .thenAnswer(
                        c -> {
                            params.put(c.getArgument(0), c.getArgument(1));
                            return q;
                        });
        when(q.getResultList())
                .thenAnswer(
                        c -> {
                            if (!tuples) {
                                if (sql.contains("FROM users"))
                                    return active ? List.of(1L) : List.of();
                                if (sql.contains("FROM permissions"))
                                    return granted ? List.of(1L) : List.of();
                                return List.of();
                            }
                            return select(sql, params).stream().map(this::tuple).toList();
                        });
        when(q.executeUpdate())
                .thenAnswer(
                        c -> {
                            if (sql.startsWith("INSERT INTO ")) {
                                String name = sql.substring(12, sql.indexOf('('));
                                if (name.equals(fail))
                                    throw new IllegalStateException("injected write failure");
                                String[]
                                        cols =
                                                sql.substring(
                                                                sql.indexOf('(') + 1,
                                                                sql.indexOf(')'))
                                                        .split(","),
                                        values =
                                                sql.substring(
                                                                sql.indexOf("VALUES(") + 7,
                                                                sql.length() - 1)
                                                        .split(",");
                                var row = new LinkedHashMap<String, Object>();
                                for (int i = 0; i < cols.length; i++) {
                                    String v = values[i];
                                    row.put(
                                            cols[i],
                                            v.startsWith(":")
                                                    ? params.get(v.substring(1))
                                                    : v.startsWith("'")
                                                            ? v.substring(1, v.length() - 1)
                                                            : Long.parseLong(v));
                                }
                                table(name).add(row);
                            } else if (sql.startsWith("UPDATE tournament_starts"))
                                table("tournament_starts")
                                        .getFirst()
                                        .put("capture_state", "FROZEN");
                            else if (sql.startsWith("UPDATE tournament_management_state"))
                                stateVersion++;
                            else throw new AssertionError(sql);
                            return 1;
                        });
        return q;
    }

    List<Map<String, Object>> select(String sql, Map<String, Object> p) throws Exception {
        if (sql.contains("FROM tournaments")) return List.of(row("sport_id", 2L));
        if (sql.contains("FROM tournament_approved_players"))
            return List.of(row("user_id", 7L), row("user_id", 8L), row("user_id", 9L));
        if (sql.contains("FROM tournament_season_bindings"))
            return List.of(
                    row(
                            "season_id",
                            5L,
                            "sport_id",
                            2L,
                            "close_version",
                            2L,
                            "registration_closed_at",
                            closed ? Timestamp.from(now.minusSeconds(60)) : null));
        if (sql.contains("FROM tournament_registration_closures")) {
            String cmd = "00000000-0000-4000-8000-000000000003";
            var c =
                    new SeasonRegistrationProtocol.Command(
                            cmd, "CLOSE_REGISTRATION", 4, 0, 1, List.of(), null);
            String hash = c.fingerprint(1, 4, 2, 5);
            var receipt =
                    new RegistrationWorkflowV2.CloseReceipt(
                            SeasonRegistrationProtocol.VERSION,
                            cmd,
                            hash,
                            "4",
                            "5",
                            "2",
                            now.minusSeconds(60));
            return List.of(
                    row(
                            "command_id",
                            cmd,
                            "command_fingerprint",
                            hash,
                            "actor_user_id",
                            1L,
                            "expected_version",
                            1L,
                            "resulting_version",
                            2L,
                            "receipt_json",
                            json.writeValueAsString(receipt),
                            "occurred_at",
                            Timestamp.from(now.minusSeconds(60))));
        }
        if (sql.contains("FROM tournament_registration_requests"))
            return List.of(row("count", pending ? 1L : 0L));
        if (sql.contains("FROM rank_season_lifecycle_audits"))
            return List.of(
                    row(
                            "id",
                            1L,
                            "sport_id",
                            2L,
                            "previous_version",
                            0L,
                            "new_version",
                            1L,
                            "previous_status",
                            null,
                            "new_status",
                            "UPCOMING",
                            "occurred_at",
                            Timestamp.from(proof.minusSeconds(60))),
                    row(
                            "id",
                            2L,
                            "sport_id",
                            2L,
                            "previous_version",
                            1L,
                            "new_version",
                            2L,
                            "previous_status",
                            "UPCOMING",
                            "new_status",
                            "ACTIVE",
                            "source",
                            "MANUAL",
                            "actor_user_id",
                            1L,
                            "occurred_at",
                            Timestamp.from(proof)));
        if (sql.contains("FROM season_workflow_commands")) {
            if (!provenance) return List.of();
            String cmd = "00000000-0000-4000-8000-000000000004",
                    hash =
                            SeasonRegistrationProtocol.digest(
                                    List.of("SEASON_LIFECYCLE_V2", "ACTIVATE", 1, 2, 5, 1));
            return List.of(
                    row(
                            "command_id",
                            cmd,
                            "command_fingerprint",
                            hash,
                            "actor_user_id",
                            1L,
                            "operation",
                            "ACTIVATE",
                            "receipt_json",
                            json.writeValueAsString(
                                    new SeasonWorkflowV2.Receipt(
                                            "SEASON_LIFECYCLE_V2",
                                            cmd,
                                            "ACTIVATE",
                                            hash,
                                            "2",
                                            "5",
                                            "2",
                                            "ACTIVE",
                                            2,
                                            proof))));
        }
        if (sql.contains("COUNT(*) FROM tournament_rounds"))
            return List.of(row("count", rounds.size()));
        if (sql.contains("COUNT(*) FROM matches")) return List.of(row("count", matches.size()));
        if (sql.contains("FROM tournament_teams"))
            return List.of(
                    row("id", 101L, "team_id", 11L, "seed_number", 0),
                    row("id", 102L, "team_id", 12L, "seed_number", 0),
                    row("id", 103L, "team_id", 13L, "seed_number", 0));
        if (sql.contains("FROM tournament_management_state"))
            return List.of(
                    row(
                            "version",
                            stateVersion,
                            "four_team_mode",
                            "Knockout",
                            "twelve_team_mode",
                            "ThreeGroups",
                            "has_final",
                            false,
                            "has_third_place",
                            false,
                            "tie_breaker",
                            "H2hFirst"));
        if (sql.contains("FROM tournament_start_fixtures f JOIN matches")) {
            var all = new ArrayList<Map<String, Object>>();
            for (var f : table("tournament_start_fixtures")) {
                var m = matches.get(((Number) f.get("match_id")).longValue());
                var r = new HashMap<>(f);
                r.putAll(
                        row(
                                "actual_tournament",
                                4L,
                                "actual_round",
                                m.getRound().getId(),
                                "actual_number",
                                m.getMatchNumber(),
                                "tournament_team1_id",
                                m.getTeam1TournamentTeam() == null
                                        ? null
                                        : m.getTeam1TournamentTeam().getId(),
                                "tournament_team2_id",
                                m.getTeam2TournamentTeam() == null
                                        ? null
                                        : m.getTeam2TournamentTeam().getId(),
                                "match_status",
                                m.getStatus(),
                                "next_match_id",
                                m.getNextMatch() == null ? null : m.getNextMatch().getId(),
                                "next_match_slot",
                                m.getNextMatchSlot()));
                all.add(r);
            }
            return all;
        }
        var m =
                java.util.regex.Pattern.compile("FROM (tournament_start_\\w+|tournament_starts)")
                        .matcher(sql);
        if (m.find()) {
            String name = m.group(1);
            var data = new ArrayList<>(table(name));
            if (sql.contains("WHERE command_id"))
                data.removeIf(r -> !Objects.equals(r.get("command_id"), p.get("c")));
            if (name.equals("tournament_start_group_members"))
                data.removeIf(
                        r ->
                                ((Number) r.get("group_number")).longValue()
                                        != ((Number) p.get("g")).longValue());
            return data;
        }
        throw new AssertionError("Unexpected read " + sql);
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
