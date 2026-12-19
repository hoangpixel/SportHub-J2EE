package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import com.sporthub.domain.tournament.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.parallel.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.testcontainers.containers.MySQLContainer;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
abstract class V12MysqlCases {
    BoundDataSource runtime;
    V12MysqlUnit unit;
    Map<String, byte[]> sources;
    List<SeasonRegistrationCandidate.Applied> before;
    final List<String> secrets = new ArrayList<>();
    final AtomicBoolean failed = new AtomicBoolean();
    final java.util.concurrent.atomic.AtomicInteger completedCases =
            new java.util.concurrent.atomic.AtomicInteger();

    abstract void verifyBoundary();

    @RegisterExtension
    final TestWatcher stop =
            new TestWatcher() {
                @Override
                public void testFailed(ExtensionContext c, Throwable t) {
                    failed.set(true);
                }

                @Override
                public void testSuccessful(ExtensionContext c) {
                    completedCases.incrementAndGet();
                }

                @Override
                public void testAborted(ExtensionContext c, Throwable t) {
                    failed.set(true);
                }
            };

    @RegisterExtension
    final InvocationInterceptor sanitized =
            new InvocationInterceptor() {
                @Override
                public void interceptTestMethod(
                        Invocation<Void> call,
                        ReflectiveInvocationContext<java.lang.reflect.Method> method,
                        ExtensionContext c)
                        throws Throwable {
                    safe(call);
                }

                @Override
                public void interceptTestTemplateMethod(
                        Invocation<Void> call,
                        ReflectiveInvocationContext<java.lang.reflect.Method> method,
                        ExtensionContext c)
                        throws Throwable {
                    safe(call);
                }

                void safe(Invocation<Void> call) throws Throwable {
                    try {
                        call.proceed();
                    } catch (Throwable error) {
                        throw diagnostic("CASE", error, secrets);
                    }
                }
            };

    @BeforeEach
    void stopAfterFailure() {
        Assumptions.assumeFalse(failed.get(), "V12_STOP_AFTER_FIRST_LIVE_FAILURE");
        verifyBoundary();
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    V12MysqlFixture fixture(boolean ranked, int teams) throws Exception {
        return new V12MysqlFixture(runtime, unit, ranked, teams);
    }

    List<Map<String, Object>> rankState() {
        return rows(runtime, "SELECT * FROM user_sport_ranks ORDER BY id");
    }

    List<Map<String, Object>> enrollmentState() {
        return rows(runtime, "SELECT * FROM user_season_enrollments ORDER BY id");
    }

    void noUnrankedRating(
            V12MysqlFixture f,
            List<Map<String, Object>> ranks,
            List<Map<String, Object>> enrollments)
            throws Exception {
        assertEquals(ranks, rankState());
        assertEquals(enrollments, enrollmentState());
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM match_participants p JOIN matches m ON m.id=p.match_id WHERE m.tournament_id=?",
                        f.tournament));
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM matches WHERE tournament_id=? AND (rating_processed_at IS NOT NULL OR result_sequence IS NOT NULL)",
                        f.tournament));
    }

    @Test
    void exactHistoryCheckReplacementTriggerBodiesAndActionOrders() throws Exception {
        assertEquals(before, history(runtime).subList(0, 11));
        verifyInstalled(runtime, sources, 12);
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND TRIGGER_NAME='tr_start_match_guard'"));
        assertEquals(
                3,
                number(
                        runtime,
                        "SELECT ACTION_ORDER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND TRIGGER_NAME='tr_unranked_mode_guard'"));
    }

    @Test
    void installedV12DoesNotBypassProductionCourtArbitration() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        var at = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var adapter =
                new JpaTournamentMatchLifecycle(unit.em, unit.lifecycle, unit.rosters, unit.ready);
        assertThrows(
                ConflictException.class,
                () ->
                        adapter.execute(
                                f.actor,
                                f.tournament,
                                m,
                                new JpaTournamentMatchLifecycle.Command(
                                        V12MysqlFixture.uuid(),
                                        1,
                                        f.court,
                                        at,
                                        at.plusSeconds(1800))));
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=?",
                        m));
        assertEquals(
                1,
                number(runtime, "SELECT COUNT(*) FROM matches WHERE id=? AND status='CREATED'", m));
    }

    @Test
    void unrankedNullRankWinExactRetryConflictAndReadback() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        assertEquals(
                3,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_approved_players WHERE tournament_id=? AND rank_id IS NULL AND enrollment_id IS NULL AND rating_points IS NULL",
                        f.tournament));
        f.startedSqlFixture(m);
        f.attest(m);
        var ranks = rankState();
        var enrollments = enrollmentState();
        var command = f.result(m, 11, 5);
        var receipt = unit.results.record(f.actor, f.tournament, m, command);
        assertEquals(receipt, unit.results.record(f.actor, f.tournament, m, command));
        assertEquals(
                "COMPLETED",
                unit.results.readActualMatch(f.username(f.actor), f.tournament, m).status());
        assertThrows(
                RuntimeException.class,
                () ->
                        unit.results.record(
                                f.actor,
                                f.tournament,
                                m,
                                new TournamentMatchResultCommand(
                                        command.commandId(),
                                        command.expectedVersion(),
                                        12,
                                        5,
                                        command.team1Players(),
                                        command.team2Players())));
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=? AND operation='RESULT'",
                        m));
        noUnrankedRating(f, ranks, enrollments);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void groupDrawAndCompleteRoundRobinUseNullWinnerAndPersistAllReceipts(boolean ranked)
            throws Exception {
        var f = fixture(ranked, 3);
        var ranks = rankState();
        var enrollments = enrollmentState();
        for (var fixture : f.start.fixtures()) {
            long m = Long.parseLong(fixture.id());
            f.startedSqlFixture(m);
            f.attest(m);
            var command = f.result(m, 9, 9);
            unit.results.record(f.actor, f.tournament, m, command);
            assertEquals(
                    1,
                    number(
                            runtime,
                            "SELECT COUNT(*) FROM matches WHERE id=? AND status='COMPLETED' AND winner_tournament_team_id IS NULL",
                            m));
            assertEquals(
                    "COMPLETED",
                    unit.results.readActualMatch(f.username(f.actor), f.tournament, m).status());
        }
        assertEquals(
                3,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE tournament_id=? AND operation='RESULT'",
                        f.tournament));
        if (!ranked) noUnrankedRating(f, ranks, enrollments);
        else
            assertEquals(
                    6,
                    number(
                            runtime,
                            "SELECT COUNT(*) FROM match_participants p JOIN matches m ON m.id=p.match_id WHERE m.tournament_id=? AND p.result='DRAW'",
                            f.tournament));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void winnerLoserBronzeProgressionKeepsUniqueOriginalDestination(boolean ranked)
            throws Exception {
        var f = fixture(ranked, 4);
        var beforeRanks = rankState();
        var beforeEnrollments = enrollmentState();
        var semis = f.start.fixtures().stream().filter(x -> x.round() == 1).toList();
        assertEquals(2, semis.size());
        for (var fixture : semis) {
            long m = Long.parseLong(fixture.id());
            f.startedSqlFixture(m);
            f.attest(m);
            unit.results.record(f.actor, f.tournament, m, f.result(m, 11, 3));
        }
        assertEquals(
                4,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_progressions WHERE tournament_id=?",
                        f.tournament));
        assertEquals(
                2,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM matches m JOIN tournament_start_fixtures f ON f.match_id=m.id WHERE f.tournament_id=? AND f.round_number>1 AND m.tournament_team1_id IS NOT NULL AND m.tournament_team2_id IS NOT NULL",
                        f.tournament));
        try (var c = runtime.getConnection()) {
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "UPDATE matches SET tournament_team1_id=tournament_team2_id WHERE tournament_id=? AND status='CREATED'",
                                    f.tournament));
        }
        if (!ranked) noUnrankedRating(f, beforeRanks, beforeEnrollments);
    }

    @Test
    void rankedStillRequiresEnrollmentAndGenuineRatingHistory() throws Exception {
        var f = fixture(true, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.attest(m);
        unit.results.record(f.actor, f.tournament, m, f.result(m, 11, 2));
        assertEquals(
                2,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM match_participants WHERE match_id=? AND rating_before=0 AND rating_after=rating_before+rating_change AND rank_tier_before IS NOT NULL",
                        m));
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM matches WHERE id=? AND result_sequence>0 AND rating_processed_at IS NOT NULL",
                        m));
        try (var c = runtime.getConnection()) {
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "UPDATE tournament_approved_players SET rank_id=NULL,enrollment_id=NULL WHERE tournament_id=?",
                                    f.tournament));
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "DELETE FROM user_season_enrollments WHERE season_id=?",
                                    f.season));
        }
    }

    @Test
    void completedGroupsCreateOnlyOriginalQualificationReferencesAndReceipts() throws Exception {
        var f = fixture(false, 6);
        var ranks = rankState();
        var enrollments = enrollmentState();
        assertFalse(f.start.qualifiers().isEmpty());
        for (var fixture : f.start.fixtures().stream().filter(x -> x.group() != null).toList()) {
            long m = Long.parseLong(fixture.id());
            f.startedSqlFixture(m);
            f.attest(m);
            unit.results.record(f.actor, f.tournament, m, f.result(m, 11, 5));
        }
        assertEquals(
                f.start.qualifiers().size(),
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_qualifications WHERE tournament_id=?",
                        f.tournament));
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_qualifications q LEFT JOIN tournament_match_receipts r ON r.command_id=q.result_command_id WHERE q.tournament_id=? AND r.command_id IS NULL",
                        f.tournament));
        assertTrue(
                number(
                                runtime,
                                "SELECT COUNT(*) FROM tournament_match_progressions p JOIN tournament_start_sources s ON s.tournament_id=p.tournament_id AND s.fixture_number=p.destination_fixture AND s.slot=p.slot WHERE p.tournament_id=? AND s.kind='Qualification'",
                                f.tournament)
                        > 0);
        noUnrankedRating(f, ranks, enrollments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTOR", "GRANT", "ROSTER", "TOURNAMENT"})
    void persistedActorScopeAndRosterRejectForgedResult(String mode) throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.attest(m);
        var command = f.result(m, 11, 5);
        long actor = f.actor, tournament = f.tournament;
        try (var c = runtime.getConnection()) {
            if (mode.equals("ACTOR")) actor = V12MysqlFixture.user(c);
            if (mode.equals("GRANT")) sql(c, "DELETE FROM user_roles WHERE user_id=?", f.actor);
        }
        if (mode.equals("TOURNAMENT")) tournament++;
        if (mode.equals("ROSTER"))
            command =
                    new TournamentMatchResultCommand(
                            command.commandId(),
                            3,
                            11,
                            5,
                            command.team2Players(),
                            command.team1Players());
        long who = actor, scope = tournament;
        var submitted = command;
        assertThrows(RuntimeException.class, () -> unit.results.record(who, scope, m, submitted));
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=? AND operation='RESULT'",
                        m));
    }

    @ParameterizedTest
    @ValueSource(strings = {"season_id", "generation_fingerprint", "start_command_id"})
    void originalSeasonGenerationAndStartIdentityAreImmutable(String column) throws Exception {
        var f = fixture(false, 3);
        try (var c = runtime.getConnection()) {
            String value =
                    column.equals("season_id")
                            ? "season_id+1"
                            : column.equals("generation_fingerprint")
                                    ? "REPEAT('F',64)"
                                    : "'00000000-0000-4000-8000-000000000000'";
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "UPDATE tournament_match_states SET "
                                            + column
                                            + "="
                                            + value
                                            + " WHERE match_id=?",
                                    f.first()));
        }
    }

    @Test
    void fairPlaySealsAndReceiptsAreImmutableAndExactRetriesAuthenticated() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.login();
        var command = new JpaTournamentFairPlayRecorder.Command(V12MysqlFixture.uuid(), 3, 0, -2);
        var receipt = unit.fairPlay.recordForTournament(f.tournament, m, command);
        assertEquals(receipt, unit.fairPlay.recordForTournament(f.tournament, m, command));
        assertThrows(
                RuntimeException.class,
                () ->
                        unit.fairPlay.recordForTournament(
                                f.tournament,
                                m,
                                new JpaTournamentFairPlayRecorder.Command(
                                        command.commandId(), 3, -1, -2)));
        try (var c = runtime.getConnection()) {
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "UPDATE tournament_fair_play_reports SET home_fair_play=-99 WHERE match_id=?",
                                    m));
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "DELETE FROM tournament_fair_play_receipts WHERE command_id=?",
                                    receipt.commandId()));
        }
    }

    @Test
    void unrankedRejectsFabricatedRatingHistoryAndRankedPolicyRewrite() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        var command = f.result(m, 11, 3);
        try (var c = runtime.getConnection()) {
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "INSERT INTO match_participants(match_id,user_id,tournament_team_id,result,rating_before,rating_change,rating_after,rank_tier_before,rank_tier_after) SELECT ?,?,tournament_team1_id,'WIN',0,0,0,'IRON','IRON' FROM matches WHERE id=?",
                                    m,
                                    command.team1Players().getFirst(),
                                    m));
            assertThrows(
                    SQLException.class,
                    () ->
                            sql(
                                    c,
                                    "UPDATE matches SET rating_processed_at=UTC_TIMESTAMP(6),policy_id='RANK_SEASON_MATCH_V1' WHERE id=?",
                                    m));
        }
        assertEquals(
                0, number(runtime, "SELECT COUNT(*) FROM match_participants WHERE match_id=?", m));
    }

    @Test
    void triggerFailureRollsBackPreparedScheduleAndReceiptPhysically() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        try (var c = runtime.getConnection()) {
            c.setAutoCommit(false);
            try {
                f.lockSport(c);
                f.operation(c, m, true);
                var failure =
                        assertThrows(
                                SQLException.class,
                                () ->
                                        sql(
                                                c,
                                                "UPDATE tournament_match_states SET version=999 WHERE match_id=?",
                                                m));
                assertEquals("45000", failure.getSQLState());
            } finally {
                c.rollback();
            }
        }
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=?",
                        m));
        assertEquals(
                1,
                number(runtime, "SELECT version FROM tournament_match_states WHERE match_id=?", m));
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM matches WHERE id=? AND status='CREATED' AND court_id IS NULL",
                        m));
    }

    @Test
    void resultCommitFailureLeavesNoPartialRowsAndExplicitRetryCanCommit() throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.attest(m);
        var ranks = rankState();
        var enrollments = enrollmentState();
        var command = f.result(m, 11, 5);
        unit.manager.failBeforeCommit.set(true);
        assertThrows(
                RuntimeException.class,
                () -> unit.results.record(f.actor, f.tournament, m, command));
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE command_id=?",
                        command.commandId()));
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM matches WHERE id=? AND status='IN_PROGRESS' AND result_recorded_at IS NULL",
                        m));
        noUnrankedRating(f, ranks, enrollments);
        assertNotNull(unit.results.record(f.actor, f.tournament, m, command));
    }

    @Test
    void lostAcknowledgmentReconcilesOriginalCommittedReceiptWithoutSecondSettlement()
            throws Exception {
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.attest(m);
        var command = f.result(m, 11, 5);
        unit.manager.loseAcknowledgment.set(true);
        assertThrows(
                RuntimeException.class,
                () -> unit.results.record(f.actor, f.tournament, m, command));
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_receipts WHERE command_id=?",
                        command.commandId()));
        var original = unit.results.record(f.actor, f.tournament, m, command);
        assertEquals(command.commandId(), original.commandId());
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=? AND operation='RESULT'",
                        m));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SAME", "CONFLICT", "ROLLBACK"})
    void concurrentSameOrConflictingCommandsUseIndependentTransactions(String mode)
            throws Exception {
        boolean same = mode.equals("SAME"), rollback = mode.equals("ROLLBACK");
        var f = fixture(false, 3);
        long m = f.first();
        f.startedSqlFixture(m);
        f.attest(m);
        var a = f.result(m, 11, 5);
        var b = same ? a : f.result(m, 11, 4);
        var ranks = rankState();
        var enrollments = enrollmentState();
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(2);
        var threads = new java.util.concurrent.ConcurrentHashMap<Integer, Long>();
        if (rollback) unit.manager.failBeforeCommit.set(true);
        try (var blocker = runtime.getConnection()) {
            blocker.setAutoCommit(false);
            f.lockSport(blocker);
            var futures = new ArrayList<Future<Object>>();
            for (int i = 0; i < 2; i++) {
                final int index = i;
                var command = i == 0 ? a : b;
                futures.add(
                        pool.submit(
                                () -> {
                                    threads.put(index, Thread.currentThread().threadId());
                                    f.login();
                                    gate.countDown();
                                    try {
                                        return unit.results.record(
                                                f.actor, f.tournament, m, command);
                                    } catch (RuntimeException e) {
                                        return e;
                                    } finally {
                                        SecurityContextHolder.clearContext();
                                    }
                                }));
            }
            assertTrue(gate.await(15, TimeUnit.SECONDS));
            blocker.rollback();
            Object x = futures.get(0).get(90, TimeUnit.SECONDS),
                    y = futures.get(1).get(90, TimeUnit.SECONDS);
            if (same) {
                assertFalse(x instanceof Throwable);
                assertEquals(x, y);
            } else {
                assertTrue((x instanceof Throwable) ^ (y instanceof Throwable));
                Throwable loser = (Throwable) (x instanceof Throwable ? x : y);
                boolean expected = false;
                for (Throwable e = loser; e != null; e = e.getCause())
                    if (rollback
                            ? Objects.toString(e.getMessage(), "")
                                    .contains("V12_INJECTED_BEFORE_COMMIT")
                            : e instanceof ConflictException) expected = true;
                assertTrue(
                        expected,
                        "Loser must be the expected conflict/injected rollback, not infrastructure failure");
            }
            var firstSessions = runtime.sessions.get(threads.get(0));
            var secondSessions = runtime.sessions.get(threads.get(1));
            assertNotNull(firstSessions);
            assertNotNull(secondSessions);
            assertFalse(firstSessions.isEmpty());
            assertFalse(secondSessions.isEmpty());
            assertTrue(Collections.disjoint(firstSessions, secondSessions));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        }
        assertEquals(
                1,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM tournament_match_commands WHERE match_id=? AND operation='RESULT'",
                        m));
        noUnrankedRating(f, ranks, enrollments);
    }
}
