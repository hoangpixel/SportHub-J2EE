package com.sporthub.service;

import com.sporthub.domain.tournament.*;
import com.sporthubrank.persistence.WorkflowRosterReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.*;

class JpaTournamentResultStoreTest {
    @Test
    void pristineOriginalCreatedFixtureReadsWithoutAdmittingOrWritingIt() {
        var fixture =
                new TournamentStartPlan.Fixture(
                        1,
                        1,
                        1,
                        1,
                        false,
                        new TournamentPlanner.Slot("Entrant", 901),
                        new TournamentPlanner.Slot("Entrant", 902));
        var plan =
                new TournamentStartPlan.Plan(
                        "COMPETITION_V1",
                        null,
                        List.of(),
                        List.of(),
                        List.of(fixture),
                        List.of(),
                        List.of());
        var receipt =
                new com.sporthubrank.persistence.TournamentStartWriter.Result(
                        "TOURNAMENT_START_V2",
                        START,
                        "4",
                        "2",
                        "B".repeat(64),
                        GEN,
                        java.time.Instant.EPOCH,
                        null,
                        List.of(),
                        List.of(),
                        List.of(
                                new com.sporthubrank.persistence.TournamentStartWriter.RoundRow(
                                        "12", 1)),
                        List.of(
                                new com.sporthubrank.persistence.TournamentStartWriter.FixtureRow(
                                        "9", 1, 1, 1, 1, false)),
                        List.of(),
                        List.of());
        var proof =
                new JpaTournamentResultStore.StartProof(
                        receipt, plan, new JpaTournamentResultStore.Row(Map.of()));
        var values = new HashMap<String, Object>();
        values.putAll(
                Map.of(
                        "status",
                        "CREATED",
                        "tournament_id",
                        4L,
                        "round_id",
                        12L,
                        "match_number",
                        1,
                        "tournament_team1_id",
                        901L,
                        "tournament_team2_id",
                        902L));
        var row = store.readUnadmitted(4, 9, proof, new JpaTournamentResultStore.Row(values));
        assertEquals("CREATED", row.status());
        assertEquals("1", row.version());
        assertEquals("GROUP", row.stage());
        assertNull(row.lastCommandId());
        assertNull(row.attestationCommandId());
        tournamentStatus = "CANCELLED";
        var stopped = store.readUnadmitted(4, 9, proof, new JpaTournamentResultStore.Row(values));
        assertEquals("CANCELLED", stopped.status());
        assertEquals("1", stopped.version());
        assertEquals("CREATED", values.get("status"));
        verify(em, never()).createNativeQuery(anyString());
        verify(em, never()).persist(any());
        values.put("court_id", 22L);
        assertThrows(
                RuntimeException.class,
                () -> store.readUnadmitted(4, 9, proof, new JpaTournamentResultStore.Row(values)));
        values.remove("court_id");
        values.put("tournament_team1_id", 999L);
        assertThrows(
                RuntimeException.class,
                () -> store.readUnadmitted(4, 9, proof, new JpaTournamentResultStore.Row(values)));
        values.put("tournament_team1_id", 901L);
        commands.add(Map.of("command_id", ID));
        assertThrows(
                RuntimeException.class,
                () -> store.readUnadmitted(4, 9, proof, new JpaTournamentResultStore.Row(values)));
    }

    @Test
    void tournamentCompletionRequiresEveryFixtureAndGroup() {
        var pair = new TournamentResultEngine.Pair(1L, 2L);
        var score = new TournamentPlanner.Score(21, 17, 0, 0);
        var done = new TournamentResultEngine.FixtureState(1, 1L, 1, 1, false, pair, score, 1L, 2L);
        var pending =
                new TournamentResultEngine.FixtureState(2, 2L, 2, 1, false, pair, null, null, null);
        assertFalse(
                JpaTournamentResultStore.allFixturesComplete(
                        new TournamentResultEngine.Projection(List.of(), List.of(), Map.of())));
        assertFalse(
                JpaTournamentResultStore.allFixturesComplete(
                        new TournamentResultEngine.Projection(
                                List.of(), List.of(done, pending), Map.of())));
        assertFalse(
                JpaTournamentResultStore.allFixturesComplete(
                        new TournamentResultEngine.Projection(
                                List.of(
                                        new TournamentResultEngine.GroupTable(
                                                1, "A", false, List.of())),
                                List.of(done),
                                Map.of())));
        assertTrue(
                JpaTournamentResultStore.allFixturesComplete(
                        new TournamentResultEngine.Projection(
                                List.of(
                                        new TournamentResultEngine.GroupTable(
                                                1, "A", true, List.of())),
                                List.of(done),
                                Map.of())));
    }

    @Test
    void untouchedStartFixtureIsNotASettledOrAdmittedMatch() {
        var values = new HashMap<String, Object>();
        values.put("status", "CREATED");
        assertDoesNotThrow(
                () ->
                        JpaTournamentResultStore.requirePristineUnadmitted(
                                new JpaTournamentResultStore.Row(values)));
        for (String key :
                List.of(
                        "court_id",
                        "actual_start_at",
                        "rank_season_id",
                        "policy_id",
                        "team1_score",
                        "result_sequence",
                        "rating_processed_at")) {
            values.put(key, 1L);
            assertThrows(
                    RuntimeException.class,
                    () ->
                            JpaTournamentResultStore.requirePristineUnadmitted(
                                    new JpaTournamentResultStore.Row(values)));
            values.remove(key);
        }
        values.put("status", "IN_PROGRESS");
        assertThrows(
                RuntimeException.class,
                () ->
                        JpaTournamentResultStore.requirePristineUnadmitted(
                                new JpaTournamentResultStore.Row(values)));
    }

    @Test
    void nativeTimestampUsesVerifiedUtcJdbcInstantNotJvmWallClock() {
        var previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
            var instant = java.time.Instant.parse("2026-12-01T07:35:45.180295Z");
            var row =
                    new JpaTournamentResultStore.Row(
                            Map.of("started_at", java.sql.Timestamp.from(instant)));
            assertEquals(
                    instant, ReflectionTestUtils.invokeMethod(store, "time", row, "started_at"));
            assertEquals(
                    "2026-12-01T07:35:45.180295Z",
                    ReflectionTestUtils.invokeMethod(store, "utc", row, "started_at"));
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    void stoppedCompetitionProjectsOnlyPendingStatusAndRetainsAuthoritativeScore() {
        tournamentStatus = "CANCELLED";
        var pending =
                new TournamentResultWorkflow.MatchRow(
                        "9",
                        1,
                        1,
                        null,
                        false,
                        "901",
                        "902",
                        null,
                        null,
                        null,
                        null,
                        "SCHEDULED",
                        "2",
                        ID,
                        false);
        var completed =
                new TournamentResultWorkflow.MatchRow(
                        "10",
                        2,
                        1,
                        null,
                        false,
                        "903",
                        "904",
                        5,
                        2,
                        "903",
                        "904",
                        "COMPLETED",
                        "4",
                        ID,
                        false);
        var original =
                new TournamentResultWorkflow.View(
                        "TOURNAMENT_MATCH_V2",
                        "4",
                        START,
                        GEN,
                        List.of(),
                        List.of(pending, completed));
        TournamentResultWorkflow.View projected =
                ReflectionTestUtils.invokeMethod(store, "competitionProjection", 4L, original);
        assertEquals("CANCELLED", projected.matches().getFirst().matchStatus());
        assertFalse(projected.matches().getFirst().canRecord());
        assertEquals(completed, projected.matches().get(1));
        assertEquals("SCHEDULED", original.matches().getFirst().matchStatus());
        verify(em, never()).flush();
    }

    static final String ID = "00000000-0000-4000-8000-000000000001",
            START = "00000000-0000-4000-8000-000000000002",
            GEN = "A".repeat(64);
    EntityManager em;
    EntityManagerFactory emf;
    MatchLifecycleService lifecycle;
    JpaTransactionManager manager;
    WorkflowRosterReader rosters;
    JpaTournamentResultStore store;
    final List<Map<String, Object>> commands = new ArrayList<>();
    final Map<String, Map<String, Object>> receipts = new HashMap<>();
    String tournamentStatus = "ONGOING";
    final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        manager = mock(JpaTransactionManager.class);
        lifecycle = mock(MatchLifecycleService.class);
        rosters = mock(WorkflowRosterReader.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(DataSource.class));
        when(lifecycle.seasonPersistenceContext()).thenReturn(em);
        when(lifecycle.seasonTransactionManager()).thenReturn(manager);
        store = new JpaTournamentResultStore(em, lifecycle, rosters, null, null);
        when(em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Map<String, Object> params = new HashMap<>();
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
                                                List<Map<String, Object>> rows;
                                                if (sql.equals(
                                                        "SELECT status FROM tournaments WHERE id=:t"))
                                                    rows =
                                                            List.of(
                                                                    Map.of(
                                                                            "status",
                                                                            tournamentStatus));
                                                else if (sql.contains(
                                                        "FROM tournament_match_commands"))
                                                    rows =
                                                            commands.stream()
                                                                    .filter(
                                                                            x ->
                                                                                    params
                                                                                                    .containsKey(
                                                                                                            "c")
                                                                                            ? Objects
                                                                                                    .equals(
                                                                                                            params
                                                                                                                    .get(
                                                                                                                            "c"),
                                                                                                            x
                                                                                                                    .get(
                                                                                                                            "command_id"))
                                                                                            : params
                                                                                                            .containsKey(
                                                                                                                    "id")
                                                                                                    ? Objects
                                                                                                            .equals(
                                                                                                                    params
                                                                                                                            .get(
                                                                                                                                    "id"),
                                                                                                                    x
                                                                                                                            .get(
                                                                                                                                    "command_id"))
                                                                                                    : true)
                                                                    .toList();
                                                else if (sql.contains(
                                                        "FROM tournament_match_receipts"))
                                                    rows =
                                                            receipts.containsKey(params.get("c"))
                                                                    ? List.of(
                                                                            receipts.get(
                                                                                    params.get(
                                                                                            "c")))
                                                                    : List.of();
                                                else if (sql.contains(
                                                        "FROM tournament_match_states"))
                                                    rows = List.of(state(1, null));
                                                else if (sql.contains(
                                                        "FROM tournament_match_actual_players"))
                                                    rows =
                                                            List.of(
                                                                    Map.of(
                                                                            "user_id",
                                                                            params.get("s")
                                                                                            .equals(
                                                                                                    "TEAM1")
                                                                                    ? 7L
                                                                                    : 8L));
                                                else if (sql.startsWith(
                                                                "SELECT id FROM match_participants")
                                                        || sql.startsWith(
                                                                "SELECT command_id FROM tournament_fair_play_reports"))
                                                    rows = List.of();
                                                else
                                                    throw new AssertionError(
                                                            "Unexpected source query: " + sql);
                                                return rows.stream().map(this::tuple).toList();
                                            });
                            return q;
                        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    Tuple tuple(Map<String, Object> values) {
        Tuple t = mock(Tuple.class);
        List<TupleElement<?>> keys = new ArrayList<>();
        values.forEach(
                (key, value) -> {
                    TupleElement e = mock(TupleElement.class);
                    when(e.getAlias()).thenReturn(key);
                    when(t.get(e)).thenReturn(value);
                    keys.add(e);
                });
        when(t.getElements()).thenReturn(keys);
        return t;
    }

    Object row(Map<String, Object> values) throws Exception {
        Class<?> type = Class.forName("com.sporthub.service.JpaTournamentResultStore$Row");
        var constructor = type.getDeclaredConstructor(Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(values);
    }

    Map<String, Object> state(long version, String command) {
        var v = new HashMap<String, Object>();
        v.put("match_id", 9L);
        v.put("tournament_id", 4L);
        v.put("sport_id", 2L);
        v.put("season_id", 5L);
        v.put("start_command_id", START);
        v.put("generation_fingerprint", GEN);
        v.put("version", version);
        v.put("last_command_id", command);
        return v;
    }

    Map<String, Object> command(String operation, long expected, String previous) throws Exception {
        String id = String.format("00000000-0000-4000-8000-%012d", expected + 10);
        var c = new HashMap<String, Object>(state(1, null));
        c.remove("version");
        c.remove("last_command_id");
        c.put("command_id", id);
        c.put("operation", operation);
        c.put("actor_user_id", 99L);
        c.put("fixture_number", 1L);
        c.put("team1_entry_id", 901L);
        c.put("team2_entry_id", 902L);
        c.put("expected_version", expected);
        c.put("resulting_version", expected + 1);
        c.put("previous_command_id", previous);
        c.put("evidence_json", json(List.of("proof")));
        c.put("evidence_fingerprint", digest(json(List.of("proof"))));
        if (operation.equals("RESULT")) {
            c.put("home_score", 2L);
            c.put("away_score", 1L);
            c.put("home_fair_play", -1L);
            c.put("away_fair_play", -2L);
        }
        if (operation.equals("SCHEDULE")) {
            c.put("court_id", 22L);
            c.put("scheduled_start_at", "2026-11-30 01:00:00.000000");
            c.put("scheduled_end_at", "2026-11-30 02:00:00.000000");
        }
        String hash = ReflectionTestUtils.invokeMethod(store, "commandFingerprint", row(c));
        c.put("request_fingerprint", hash);
        var receipt =
                new TournamentResultWorkflow.Receipt(
                        PROTOCOL, id, hash, "4", "9", START, GEN, Long.toString(expected + 1));
        receipts.put(
                id,
                Map.of(
                        "receipt_json",
                        mapper.writeValueAsString(receipt),
                        "receipt_fingerprint",
                        digest(
                                json(
                                        List.of(
                                                PROTOCOL,
                                                id,
                                                hash,
                                                "4",
                                                "9",
                                                START,
                                                GEN,
                                                Long.toString(expected + 1))))));
        commands.add(c);
        return c;
    }

    TournamentMatchResultCommand input() {
        return new TournamentMatchResultCommand(ID, 3, 2, 1, List.of(7L), List.of(8L));
    }

    List<String> assignment(
            com.sporthub.domain.tournament.TournamentResultEngine.Pair old,
            com.sporthub.domain.tournament.TournamentResultEngine.Pair wanted,
            boolean bronze)
            throws Exception {
        List<String> writes = new ArrayList<>();
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Map<String, Object> params = new HashMap<>();
                            Query q = mock(Query.class);
                            when(q.setParameter(anyString(), any()))
                                    .thenAnswer(
                                            c -> {
                                                params.put(c.getArgument(0), c.getArgument(1));
                                                return q;
                                            });
                            when(q.executeUpdate())
                                    .thenAnswer(
                                            c -> {
                                                writes.add(sql);
                                                if (sql.startsWith(
                                                        "INSERT INTO tournament_match_commands")) {
                                                    Map<String, Object> row = new HashMap<>();
                                                    Map<String, String> names =
                                                            Map.ofEntries(
                                                                    Map.entry("id", "command_id"),
                                                                    Map.entry(
                                                                            "protocol", "protocol"),
                                                                    Map.entry("m", "match_id"),
                                                                    Map.entry("t", "tournament_id"),
                                                                    Map.entry(
                                                                            "f", "fixture_number"),
                                                                    Map.entry("sport", "sport_id"),
                                                                    Map.entry(
                                                                            "season", "season_id"),
                                                                    Map.entry(
                                                                            "start",
                                                                            "start_command_id"),
                                                                    Map.entry(
                                                                            "gen",
                                                                            "generation_fingerprint"),
                                                                    Map.entry(
                                                                            "actor",
                                                                            "actor_user_id"),
                                                                    Map.entry(
                                                                            "v",
                                                                            "expected_version"),
                                                                    Map.entry(
                                                                            "next",
                                                                            "resulting_version"),
                                                                    Map.entry(
                                                                            "previous",
                                                                            "previous_command_id"),
                                                                    Map.entry(
                                                                            "parent",
                                                                            "parent_result_command_id"),
                                                                    Map.entry(
                                                                            "hash",
                                                                            "request_fingerprint"),
                                                                    Map.entry(
                                                                            "proofHash",
                                                                            "evidence_fingerprint"),
                                                                    Map.entry(
                                                                            "a", "team1_entry_id"),
                                                                    Map.entry(
                                                                            "b", "team2_entry_id"),
                                                                    Map.entry(
                                                                            "proof",
                                                                            "evidence_json"));
                                                    names.forEach(
                                                            (key, value) ->
                                                                    row.put(
                                                                            value,
                                                                            params.get(key)));
                                                    row.put("operation", "ASSIGN");
                                                    commands.add(row);
                                                } else if (sql.startsWith(
                                                        "INSERT INTO tournament_match_receipts"))
                                                    receipts.put(
                                                            (String) params.get("c"),
                                                            Map.of(
                                                                    "receipt_json",
                                                                    params.get("json"),
                                                                    "receipt_fingerprint",
                                                                    params.get("hash")));
                                                return 1;
                                            });
                            return q;
                        });
        var source = new Scope(99, 4, 9, 1, 2, 5, START, GEN, null, 901, 902);
        var command = input();
        var target =
                new com.sporthub.domain.tournament.TournamentResultEngine.FixtureState(
                        2, 50, 2, null, bronze, wanted, null, null, null);
        Class<?> type = Class.forName("com.sporthub.service.JpaTournamentResultStore$Prepared");
        var constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object prepared =
                constructor.newInstance(
                        source,
                        command,
                        "A".repeat(64),
                        new com.sporthub.domain.tournament.TournamentResultEngine.Projection(
                                List.of(), List.of(target), Map.of()),
                        java.time.Instant.parse("2026-11-30T01:00:00Z"),
                        null);
        var match = new com.sporthub.entity.Match();
        match.setId(50L);
        when(em.find(com.sporthub.entity.Match.class, 50L)).thenReturn(match);
        ReflectionTestUtils.invokeMethod(store, "assign", prepared, target, old);
        return writes;
    }

    @Test
    void winnerEffectPrecedesVacantAssignmentAndOriginalReceipt() throws Exception {
        var writes =
                assignment(
                        new com.sporthub.domain.tournament.TournamentResultEngine.Pair(null, null),
                        new com.sporthub.domain.tournament.TournamentResultEngine.Pair(901L, null),
                        false);
        assertEquals(5, writes.size());
        assertTrue(writes.get(0).startsWith("INSERT INTO tournament_match_commands"));
        assertTrue(writes.get(1).startsWith("INSERT INTO tournament_match_progressions"));
        assertTrue(writes.get(2).startsWith("UPDATE matches"));
        assertTrue(writes.get(3).startsWith("UPDATE tournament_match_states"));
        assertTrue(writes.get(4).startsWith("INSERT INTO tournament_match_receipts"));
        assertNull(commands.getFirst().get("team2_entry_id"));
    }

    @Test
    void bronzeTwoSlotEffectsNeverSetAnyFabricatedWinner() throws Exception {
        var writes =
                assignment(
                        new com.sporthub.domain.tournament.TournamentResultEngine.Pair(null, null),
                        new com.sporthub.domain.tournament.TournamentResultEngine.Pair(901L, 902L),
                        true);
        assertEquals(
                2,
                writes.stream()
                        .filter(q -> q.startsWith("INSERT INTO tournament_match_progressions"))
                        .count());
        assertTrue(
                writes.stream()
                        .filter(q -> q.startsWith("UPDATE matches"))
                        .noneMatch(q -> q.contains("winner") || q.contains("score")));
    }

    @Test
    void occupiedAssignmentCannotWriteTargetOrReceipt() throws Exception {
        assertThrows(
                RuntimeException.class,
                () ->
                        assignment(
                                new com.sporthub.domain.tournament.TournamentResultEngine.Pair(
                                        777L, null),
                                new com.sporthub.domain.tournament.TournamentResultEngine.Pair(
                                        901L, null),
                                false));
        assertTrue(receipts.isEmpty());
    }

    private List<String> admitOriginalProgression(
            Map<String, Object> physical, Map<Integer, Long> fixtures) throws Exception {
        var writes = new ArrayList<String>();
        var admitted = new java.util.concurrent.atomic.AtomicBoolean();
        when(em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Query query = mock(Query.class);
                            when(query.setParameter(anyString(), any())).thenReturn(query);
                            when(query.getResultList())
                                    .thenAnswer(
                                            ignored -> {
                                                List<Map<String, Object>> rows;
                                                if (sql.contains("FROM tournament_match_states")) {
                                                    var state = state(1, null);
                                                    state.put("match_id", 50L);
                                                    rows =
                                                            admitted.get()
                                                                    ? List.of(state)
                                                                    : List.of();
                                                } else if (sql.contains("FROM matches"))
                                                    rows = List.of(physical);
                                                else rows = List.of();
                                                return rows.stream().map(this::tuple).toList();
                                            });
                            return query;
                        });
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Query query = mock(Query.class);
                            when(query.setParameter(anyString(), any())).thenReturn(query);
                            when(query.executeUpdate())
                                    .thenAnswer(
                                            ignored -> {
                                                writes.add(sql);
                                                admitted.set(true);
                                                return 1;
                                            });
                            return query;
                        });
        var scope = new Scope(99, 4, 9, 1, 2, 5, START, GEN, null, 901, 902);
        var before =
                new TournamentResultWorkflow.Frame(
                        4, START, GEN, null, fixtures, List.of(), Map.of(), Map.of(), Map.of(),
                        Map.of(), Set.of());
        var target =
                new TournamentResultEngine.FixtureState(
                        2,
                        50,
                        2,
                        null,
                        false,
                        new TournamentResultEngine.Pair(901L, null),
                        null,
                        null,
                        null);
        var type = Class.forName("com.sporthub.service.JpaTournamentResultStore$Prepared");
        var constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object prepared =
                constructor.newInstance(
                        scope, input(), "A".repeat(64), null, java.time.Instant.EPOCH, before);
        var result = ReflectionTestUtils.invokeMethod(store, "assignmentState", prepared, target);
        assertNotNull(result);
        return writes;
    }

    @Test
    void firstProgressionAdmitsPristineOriginalFixtureWithoutInventingACommand() throws Exception {
        var writes =
                admitOriginalProgression(
                        Map.of("id", 50L, "tournament_id", 4L, "status", "CREATED"),
                        Map.of(2, 50L));
        assertEquals(1, writes.size());
        assertTrue(writes.getFirst().startsWith("INSERT INTO tournament_match_states"));
        assertTrue(writes.getFirst().contains("1,NULL"));
    }

    @Test
    void progressionAdmissionRejectsForeignFixture() {
        assertThrows(
                RuntimeException.class,
                () ->
                        admitOriginalProgression(
                                Map.of("id", 50L, "tournament_id", 4L, "status", "CREATED"),
                                Map.of(2, 51L)));
        verify(em, never()).createNativeQuery(startsWith("INSERT INTO"));
    }

    @Test
    void progressionAdmissionRejectsStartedLegacyTarget() {
        assertThrows(
                RuntimeException.class,
                () ->
                        admitOriginalProgression(
                                Map.of("id", 50L, "tournament_id", 4L, "status", "IN_PROGRESS"),
                                Map.of(2, 50L)));
        verify(em, never()).createNativeQuery(startsWith("INSERT INTO"));
    }

    @Test
    void actualV2WorkflowDispatchDoesNotFallBackToV1() {
        var v2 = mock(TournamentResultWorkflow.V2Store.class);
        var receipt =
                new TournamentResultWorkflow.Receipt(
                        PROTOCOL, ID, "A".repeat(64), "4", "9", START, GEN, "4");
        when(v2.record(99, 4, 9, input())).thenReturn(receipt);
        assertSame(receipt, new TournamentResultWorkflow(v2).recordActual(99, 4, 9, input()));
        verify(v2).requireVerifiedStorage();
        verify(v2, never()).write(anyLong(), anyLong(), any());
    }

    @Test
    void noInstalledVerifierCannotTouchRowsOrClaimAvailability() {
        clearInvocations(em);
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> store.record(99, 4, 9, input()));
        verifyNoInteractions(em);
        verify(lifecycle, never()).completeResultCoordinated(any(), any(), anyString(), any());
    }

    @Test
    void missingFairPlayOrRejectedSchemaNeverRunsLifecycle() {
        var s = new JpaTournamentResultStore(em, lifecycle, rosters, (e, m) -> {}, null);
        assertThrows(com.sporthub.exception.ConflictException.class, s::requireVerifiedStorage);
        var rejected =
                new JpaTournamentResultStore(
                        em,
                        lifecycle,
                        rosters,
                        (e, m) -> {
                            throw new IllegalStateException("missing schema");
                        },
                        (t, id) ->
                                new JpaTournamentResultStore.FairPlay(
                                        -1, -1, json(List.of("fact"))));
        assertThrows(IllegalStateException.class, rejected::requireVerifiedStorage);
        verify(lifecycle, never()).completeResultCoordinated(any(), any(), anyString(), any());
    }

    @Test
    void wrongPersistenceUnitRejected() {
        when(lifecycle.seasonPersistenceContext()).thenReturn(mock(EntityManager.class));
        assertThrows(
                IllegalStateException.class,
                () -> new JpaTournamentResultStore(em, lifecycle, rosters, null, null));
    }

    @Test
    void scoreOnlyV1AndUncomposedReadRemainUnavailable() {
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> store.write(99, 4, l -> null));
        assertThrows(
                com.sporthub.exception.ConflictException.class, () -> store.read(99, 4, l -> null));
    }

    @Test
    void exactHistoricalReceiptAndOrderedChainAreVerified() throws Exception {
        var a = command("SCHEDULE", 1, null);
        var b = command("START", 2, (String) a.get("command_id"));
        var c = command("RESULT", 3, (String) b.get("command_id"));
        assertEquals(
                "COMPLETED",
                ReflectionTestUtils.invokeMethod(
                        store, "verifyChain", row(state(4, (String) c.get("command_id")))));
        var one = ReflectionTestUtils.invokeMethod(store, "receipt", row(c));
        var two = ReflectionTestUtils.invokeMethod(store, "receipt", row(c));
        assertEquals(one, two);
        verify(em, never()).createNativeQuery(anyString());
    }

    @Test
    void missingReceiptAndOrphanVersionFailClosed() throws Exception {
        var a = command("SCHEDULE", 1, null);
        receipts.clear();
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyChain", row(state(2, (String) a.get("command_id")))));
    }

    @Test
    void staleFingerprintAndModifiedEvidenceAreRejected() throws Exception {
        var a = command("SCHEDULE", 1, null);
        a.put("court_id", 23L);
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyChain", row(state(2, (String) a.get("command_id")))));
        a.put("court_id", 22L);
        a.put("evidence_json", json(List.of("changed")));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyChain", row(state(2, (String) a.get("command_id")))));
    }

    @Test
    void corruptedReceiptOrDuplicateVersionCannotReturnOriginal() throws Exception {
        var a = command("SCHEDULE", 1, null);
        receipts.get(a.get("command_id"));
        var saved = receipts.get(a.get("command_id"));
        receipts.put(
                (String) a.get("command_id"),
                Map.of(
                        "receipt_json",
                        saved.get("receipt_json"),
                        "receipt_fingerprint",
                        "B".repeat(64)));
        assertThrows(
                RuntimeException.class,
                () -> ReflectionTestUtils.invokeMethod(store, "receipt", row(a)));
        receipts.put((String) a.get("command_id"), saved);
        commands.add(a);
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyChain", row(state(3, (String) a.get("command_id")))));
    }

    @Test
    void duplicateOrForeignActualPlayerInputRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new TournamentMatchResultCommand(ID, 1, 1, 0, List.of(7L, 7L), List.of(8L)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TournamentMatchResultCommand(ID, 1, 1, 0, List.of(7L), List.of(7L)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TournamentMatchResultCommand(ID, 1, 1, 0, List.of(), List.of(8L)));
    }

    @Test
    void fingerprintBindsBothSelectionsServerActorAndOriginalGeneration() {
        var s = new Scope(99, 4, 9, 1, 2, 5, START, GEN, null, 901, 902);
        assertEquals(
                "13839D265B64218DB3DB825561CEFF61F64B17F808D6C62944F1A0D3CCAC9587",
                input().fingerprint(s, -1, -2));
        var a = new TournamentMatchResultCommand(ID, 3, 2, 1, List.of(10L, 7L), List.of(8L));
        var reordered =
                new TournamentMatchResultCommand(ID, 3, 2, 1, List.of(7L, 10L), List.of(8L));
        assertEquals(a.fingerprint(s, -1, -2), reordered.fingerprint(s, -1, -2));
        assertNotEquals(a.fingerprint(s, -1, -2), input().fingerprint(s, -1, -2));
        assertNotEquals(
                a.fingerprint(s, -1, -2),
                a.fingerprint(new Scope(98, 4, 9, 1, 2, 5, START, GEN, null, 901, 902), -1, -2));
        assertNotEquals(
                a.fingerprint(s, -1, -2),
                a.fingerprint(
                        new Scope(99, 4, 9, 1, 2, 5, START, "B".repeat(64), null, 901, 902),
                        -1,
                        -2));
    }

    @Test
    void bigintAndNullEncodingAreStableAndJsonObjectOrderIsCanonical() {
        var scope = new Scope(9007199254740993L, 4, 9, 1, 2, 5, START, GEN, null, 901, 902);
        String canonical = input().canonical(scope, -1, -2);
        assertTrue(canonical.contains(json("9007199254740993")));
        assertTrue(canonical.contains(",null,null,"));
        assertEquals(
                json(Map.of("z", 1, "a", 2)), json(new LinkedHashMap<>(Map.of("a", 2, "z", 1))));
        assertEquals(
                digest(json(Map.of("a", 2, "z", 1))),
                digest(json(mapper.convertValue(Map.of("z", 1, "a", 2), Object.class))));
    }
}
