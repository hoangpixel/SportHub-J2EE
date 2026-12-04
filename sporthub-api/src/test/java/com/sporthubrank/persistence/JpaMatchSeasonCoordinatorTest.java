package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthub.dto.request.MatchResultRequest;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;

class JpaMatchSeasonCoordinatorTest {
    final Instant now = Instant.parse("2026-11-27T08:30:00Z");
    EntityManager em;
    PlatformTransactionManager manager;
    TransactionStatus tx;
    RankSeasonEntity season;
    Match match;
    Query routing, update, enrollment;
    UserRepository users;
    UserSportRankRepository ranks;
    JpaMatchSeasonCoordinator coordinator;
    JpaSportTransactionRunner runner;
    MatchParticipantRepository participants;
    Object[] provenance;

    @BeforeEach
    void setup() {
        em = mock(EntityManager.class);
        manager = mock(PlatformTransactionManager.class);
        tx = new SimpleTransactionStatus(true);
        when(manager.getTransaction(any())).thenReturn(tx);
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.unwrap(org.hibernate.Session.class)).thenReturn(mock(org.hibernate.Session.class));
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                em.getEntityManagerFactory(),
                new org.springframework.orm.jpa.EntityManagerHolder(em));
        var sports = mock(SportRepository.class);
        var seasons = mock(RankSeasonJpaRepository.class);
        users = mock(UserRepository.class);
        ranks = mock(UserSportRankRepository.class);
        Sport sport = new Sport();
        sport.setId(2L);
        when(sports.findLockedById(2L)).thenReturn(Optional.of(sport));
        season = new RankSeasonEntity();
        ReflectionTestUtils.setField(season, "id", 5L);
        ReflectionTestUtils.setField(season, "sportId", 2L);
        ReflectionTestUtils.setField(season, "status", SeasonStatus.ACTIVE);
        ReflectionTestUtils.setField(season, "version", 2);
        ReflectionTestUtils.setField(season, "startAt", now.minusSeconds(1800));
        ReflectionTestUtils.setField(season, "endAt", now.plusSeconds(1800));
        ReflectionTestUtils.setField(season, "enrollmentActivatedAt", now.minusSeconds(1800));
        when(seasons.lockLive(eq(2L), any())).thenReturn(List.of(season));
        when(seasons.lockRequestedAndLive(eq(2L), eq(5L), any())).thenReturn(List.of(season));
        when(seasons.findBySportIdOrderByIdAsc(2)).thenReturn(List.of(season));
        routing = mock(Query.class);
        update = mock(Query.class);
        enrollment = mock(Query.class);
        when(em.createNativeQuery(startsWith("SELECT t.sport_id"))).thenReturn(routing);
        when(em.createNativeQuery(startsWith("UPDATE matches"))).thenReturn(update);
        when(em.createNativeQuery(startsWith("SELECT COUNT(*) FROM user_season_enrollments")))
                .thenReturn(enrollment);
        when(em.createNativeQuery(startsWith("SELECT COUNT(*) FROM rank_season_lifecycle_audits")))
                .thenReturn(enrollment);
        for (var q : List.of(routing, update, enrollment))
            when(q.setParameter(anyString(), any())).thenReturn(q);
        when(enrollment.getSingleResult()).thenReturn(1L);
        when(update.executeUpdate()).thenReturn(1);
        provenance = new Object[] {2L, true, null, null, null, null, null};
        when(routing.getResultList()).thenAnswer(call -> Collections.singletonList(provenance));
        match = new Match();
        match.setId(9L);
        var tournament = new Tournament();
        tournament.setSport(sport);
        tournament.setRanked(true);
        match.setTournament(tournament);
        when(em.find(Match.class, 9L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(match);
        runner = new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks);
        coordinator = new JpaMatchSeasonCoordinator(runner, em, Clock.fixed(now, ZoneOffset.UTC));
    }

    @AfterEach
    void releaseOwningUnitFixture() {
        org.springframework.transaction.support.TransactionSynchronizationManager
                .unbindResourceIfPossible(em.getEntityManagerFactory());
    }

    @Test
    void startCapturesActiveSeasonAfterMatchWriteAndBeforeCommit() {
        assertEquals(
                "started",
                coordinator.execute(
                        9,
                        List.of(),
                        false,
                        (r, time) -> {
                            match.setStatus("IN_PROGRESS");
                            return () -> "started";
                        }));
        verify(update).setParameter("season", 5L);
        verify(update).setParameter("version", 2);
        verify(update).setParameter("policy", JpaMatchSeasonCoordinator.POLICY);
        var ordered = inOrder(em, manager);
        ordered.verify(em).find(Match.class, 9L, LockModeType.PESSIMISTIC_WRITE);
        ordered.verify(manager).commit(tx);
    }

    @Test
    void inactiveSeasonRejectsStartBeforeCallback() {
        ReflectionTestUtils.setField(season, "status", SeasonStatus.CLOSING);
        assertThrows(
                ConflictException.class,
                () ->
                        coordinator.execute(
                                9, List.of(), false, (r, time) -> fail("must not write")));
        verify(manager).rollback(tx);
        verify(update, never()).executeUpdate();
    }

    void bound() {
        provenance =
                new Object[] {
                    2L,
                    true,
                    5L,
                    null,
                    2,
                    JpaMatchSeasonCoordinator.POLICY,
                    "2026-11-27 08:30:00.000000"
                };
    }

    void playerBaselines() {
        for (long id : List.of(7L, 8L)) {
            var user = new User();
            user.setId(id);
            var rank = new UserSportRank();
            rank.setId(id + 10);
            when(users.findLockedById(id)).thenReturn(Optional.of(user));
            when(ranks.findLockedByUserAndSport(id, 2L)).thenReturn(Optional.of(rank));
            when(users.findById(id)).thenReturn(Optional.of(user));
        }
        @SuppressWarnings("unchecked")
        var baseline = (TypedQuery<UserSeasonEnrollmentEntity>) mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(UserSeasonEnrollmentEntity.class)))
                .thenReturn(baseline);
        when(baseline.setParameter(anyString(), any())).thenReturn(baseline);
        final long[] currentUser = {0};
        when(baseline.setParameter(eq("user"), any()))
                .thenAnswer(
                        call -> {
                            currentUser[0] = ((Number) call.getArgument(1)).longValue();
                            return baseline;
                        });
        when(baseline.getResultList())
                .thenAnswer(
                        call ->
                                List.of(
                                        UserSeasonEnrollmentEntity.from(
                                                new com.sporthub.domain.ranking.RankCreationPolicy
                                                        .Enrollment(
                                                        5,
                                                        2,
                                                        currentUser[0],
                                                        currentUser[0] + 10,
                                                        2,
                                                        0,
                                                        "IRON",
                                                        0,
                                                        0,
                                                        0,
                                                        0,
                                                        com.sporthub.domain.ranking
                                                                .RankCreationPolicy.EnrollmentSource
                                                                .FRESH_START,
                                                        now.minusSeconds(1800),
                                                        now.minusSeconds(1800)))));
    }

    @Test
    void completeLocksRanksAscendingAndRecordsSequenceInSameCommit() {
        bound();
        playerBaselines();
        coordinator.execute(
                9,
                List.of(8L, 7L),
                true,
                (r, time) -> {
                    assertEquals(List.of(7L, 8L), new ArrayList<>(r.keySet()));
                    match.setStatus("COMPLETED");
                    match.setResultEnteredAt(LocalDateTime.ofInstant(time, ZoneOffset.UTC));
                    match.setRatingProcessedAt(match.getResultEnteredAt());
                    return () -> 1;
                });
        assertEquals(1, season.getResultSequence());
        verify(update).setParameter("sequence", 1L);
        var order = inOrder(users, em, manager);
        order.verify(users).findLockedById(7L);
        order.verify(users).findLockedById(8L);
        order.verify(em).find(Match.class, 9L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(manager).commit(tx);
    }

    @Test
    void duplicateAndStaleResultsNeverInvokeElo() {
        bound();
        provenance[3] = 1L;
        assertThrows(
                ConflictException.class,
                () -> coordinator.execute(9, List.of(), true, (r, time) -> fail("Elo")));
        bound();
        provenance[4] = 1;
        assertThrows(
                ConflictException.class,
                () -> coordinator.execute(9, List.of(), true, (r, time) -> fail("Elo")));
        verify(manager, never()).commit(any());
    }

    @Test
    void resultFailureRollsBackAndNeverReturnsReceipt() {
        bound();
        assertThrows(
                IllegalStateException.class,
                () ->
                        coordinator.execute(
                                9,
                                List.of(),
                                true,
                                (r, time) -> {
                                    throw new IllegalStateException("history failed");
                                }));
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
        verify(update, never()).executeUpdate();
    }

    @Test
    void legacyCompletionBeforeActivationDoesNotInventSeasonBinding() {
        ReflectionTestUtils.setField(season, "status", SeasonStatus.UPCOMING);
        ReflectionTestUtils.setField(season, "version", 1);
        ReflectionTestUtils.setField(season, "enrollmentActivatedAt", null);
        assertEquals(
                "legacy", coordinator.execute(9, List.of(), true, (ranks, time) -> () -> "legacy"));
        verify(update, never()).executeUpdate();
        verify(manager).commit(tx);
        assertEquals(0, season.getResultSequence());
    }

    @Test
    void evidenceRequiresAuditsAndRejectsUnboundOrCorruptResults() {
        var state = new SeasonLifecyclePolicy.State(season.snapshot(), 1, "Season", 0);
        var context =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
        assertEquals(
                SeasonEvidencePort.Status.VERIFIED,
                JpaSeasonMatchEvidence.inventory(context, state, List.of()));
        Object[] row = {
            9L,
            2L,
            null,
            null,
            null,
            null,
            "IN_PROGRESS",
            null,
            null,
            null,
            null,
            null,
            null,
            0L,
            0L,
            0L,
            0L
        };
        assertEquals(
                SeasonEvidencePort.Status.BLOCKED,
                JpaSeasonMatchEvidence.inventory(context, state, Collections.singletonList(row)));
        row[6] = "COMPLETED";
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                JpaSeasonMatchEvidence.inventory(context, state, Collections.singletonList(row)));
        var missing =
                new SeasonLifecycleStore.Context(
                        2, true, true, List.of(state), List.of(), List.of(), Set.of());
        assertEquals(
                SeasonEvidencePort.Status.MISSING,
                JpaSeasonMatchEvidence.inventory(missing, state, List.of()));
        row =
                new Object[] {
                    9L,
                    2L,
                    5L,
                    2,
                    1L,
                    JpaMatchSeasonCoordinator.POLICY,
                    "COMPLETED",
                    now,
                    now,
                    now,
                    11,
                    7,
                    3L,
                    2L,
                    0L,
                    1L,
                    1L
                };
        state = new SeasonLifecyclePolicy.State(season.snapshot(), 1, "Season", 1);
        assertEquals(
                SeasonEvidencePort.Status.VERIFIED,
                JpaSeasonMatchEvidence.inventory(context, state, Collections.singletonList(row)));
        row[3] = 1;
        assertEquals(
                SeasonEvidencePort.Status.BLOCKED,
                JpaSeasonMatchEvidence.inventory(context, state, Collections.singletonList(row)));
        var locked =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
        var blocked =
                new SeasonEvidencePort.Evidence(
                        JpaSeasonMatchEvidence.inventory(
                                locked, state, Collections.singletonList(row)),
                        2,
                        5,
                        2);
        assertInstanceOf(
                SeasonLifecyclePolicy.NotReady.class,
                SeasonLifecyclePolicy.close(locked, state, 2, 9, now.plusSeconds(1800), blocked));
    }

    @Test
    void evidenceReadsPersistedInventoryOnlyWhenWriterInstalledAndTransactionOwned() {
        Query metadata = mock(Query.class), inventory = mock(Query.class);
        when(em.createNativeQuery(startsWith("SELECT COUNT(*) FROM information_schema.columns")))
                .thenReturn(metadata);
        when(metadata.getSingleResult()).thenReturn(4L);
        when(em.createNativeQuery(startsWith("SELECT m.id,t.sport_id"))).thenReturn(inventory);
        when(inventory.setParameter(anyString(), any())).thenReturn(inventory);
        when(inventory.getResultList()).thenReturn(List.of());
        var state = new SeasonLifecyclePolicy.State(season.snapshot(), 1, "Season", 0);
        var context =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
        var evidence = new JpaSeasonMatchEvidence(em, coordinator);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                evidence.unboundMatches(context, state).status());
        var writer = writer();
        coordinator.bindWriter(writer);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                evidence.unboundMatches(context, state).status());
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            assertEquals(
                    SeasonEvidencePort.Status.UNKNOWN,
                    evidence.unboundMatches(context, state).status());
            writer.configureSeasonCoordinator(coordinator);
            assertEquals(
                    SeasonEvidencePort.Status.VERIFIED,
                    evidence.unboundMatches(context, state).status());
            verify(inventory).getResultList();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(false);
        }
    }

    MatchLifecycleService writer() {
        var matches = mock(MatchRepository.class);
        when(matches.findLockedById(9L)).thenReturn(Optional.of(match));
        participants = mock(MatchParticipantRepository.class);
        var roster = mock(TournamentRosterGateway.class);
        when(roster.rosterUserIds(20L)).thenReturn(List.of(7L));
        when(roster.rosterUserIds(21L)).thenReturn(List.of(8L));
        var tournament = match.getTournament();
        tournament.setId(10L);
        tournament.setName("Cup");
        tournament.setBracketType("SINGLE_ELIMINATION");
        tournament.setMinPlayersPerTeam(1);
        tournament.setMaxPlayersPerTeam(1);
        var round = new TournamentRound();
        round.setId(12L);
        round.setName("Final");
        round.setTournament(tournament);
        match.setRound(round);
        match.setMatchNumber(1);
        for (long id : List.of(20L, 21L)) {
            var team = new Team();
            team.setName("Team " + id);
            var entry = new TournamentTeam();
            entry.setId(id);
            entry.setTournament(tournament);
            entry.setRegistrationStatus("APPROVED");
            entry.setTeam(team);
            if (id == 20) match.setTeam1TournamentTeam(entry);
            else match.setTeam2TournamentTeam(entry);
        }
        var court = new Court();
        court.setId(22L);
        match.setCourt(court);
        match.setScheduledStartAt(LocalDateTime.ofInstant(now.minusSeconds(60), ZoneOffset.UTC));
        match.setScheduledEndAt(LocalDateTime.ofInstant(now.plusSeconds(60), ZoneOffset.UTC));
        match.setStatus("SCHEDULED");
        var recorder = new User();
        recorder.setId(99L);
        when(users.findByUsername("recorder")).thenReturn(Optional.of(recorder));
        @SuppressWarnings("unchecked")
        var scheduling =
                (org.springframework.beans.factory.ObjectProvider<MatchSchedulePolicy>)
                        mock(org.springframework.beans.factory.ObjectProvider.class);
        var writer =
                new MatchLifecycleService(
                        matches,
                        users,
                        mock(RankService.class),
                        new EloService(),
                        new MatchHistoryService(participants, users),
                        roster,
                        em,
                        scheduling);
        ReflectionTestUtils.setField(
                writer,
                "legacyClock",
                Clock.fixed(
                        Instant.parse("2000-01-01T00:00:00Z"), ZoneId.of("America/Los_Angeles")));
        return writer;
    }

    @Test
    void coverageRequiresActualInstallationIdentityAndSameUnit() {
        var writer = writer();
        coordinator.bindWriter(writer);
        assertFalse(coordinator.covers(em));
        writer.configureSeasonCoordinator(coordinator);
        assertTrue(coordinator.covers(em));
        assertFalse(coordinator.covers(mock(EntityManager.class)));
        var different = new JpaMatchSeasonCoordinator(runner, em, Clock.systemUTC());
        different.bindWriter(writer);
        assertFalse(different.covers(em));
        assertThrows(
                IllegalStateException.class, () -> writer.configureSeasonCoordinator(different));
        var mocked = new JpaMatchSeasonCoordinator(runner, em, Clock.systemUTC());
        var mockWriter = mock(MatchLifecycleService.class);
        mocked.bindWriter(mockWriter);
        mockWriter.configureSeasonCoordinator(mocked);
        assertFalse(mocked.covers(em));
    }

    @Test
    void advancingClockCannotChangeTheValidatedStartInstant() {
        var clock = mock(Clock.class);
        Instant end = season.getEndAt(), lastMicro = end.minusNanos(1000);
        when(clock.instant()).thenReturn(lastMicro, end);
        coordinator = new JpaMatchSeasonCoordinator(runner, em, clock);
        var writer = writer();
        writer.configureSeasonCoordinator(coordinator);
        var dto = writer.start(9L);
        verify(clock, times(1)).instant();
        verify(update).setParameter("occurred", java.sql.Timestamp.from(lastMicro));
        assertEquals(LocalDateTime.ofInstant(lastMicro, ZoneOffset.UTC), dto.actualStartAt());
        assertEquals(dto.actualStartAt(), match.getActualStartAt());
        assertEquals(end, clock.instant());
    }

    @Test
    void realServiceUsesCoordinatorTimeForManagedEntityDtoAndPersistence() {
        var writer = writer();
        writer.configureSeasonCoordinator(coordinator);

        doAnswer(
                        call -> {
                            match.setActualStartAt(
                                    LocalDateTime.ofInstant(
                                            now.plusSeconds(7 * 3600), ZoneOffset.UTC));
                            return null;
                        })
                .when(em)
                .refresh(match, LockModeType.PESSIMISTIC_WRITE);
        var start = writer.start(9L);
        assertEquals(LocalDateTime.ofInstant(now, ZoneOffset.UTC), start.actualStartAt());
        bound();
        playerBaselines();
        clearInvocations(update, manager);
        var done =
                writer.complete(
                        9L, new MatchResultRequest(11, 7, List.of(7L), List.of(8L)), "recorder");
        assertEquals(start.actualStartAt(), done.actualStartAt());
        assertEquals(LocalDateTime.ofInstant(now, ZoneOffset.UTC), done.actualEndAt());
        assertEquals(done.actualEndAt(), done.resultEnteredAt());
        assertEquals(done.actualEndAt(), done.ratingProcessedAt());
        assertEquals(done.actualStartAt(), match.getActualStartAt());
        assertEquals(done.actualEndAt(), match.getActualEndAt());
        assertEquals(done.resultEnteredAt(), match.getResultEnteredAt());
        assertEquals(done.ratingProcessedAt(), match.getRatingProcessedAt());
        verify(update).setParameter("occurred", java.sql.Timestamp.from(now));
        verify(update).setParameter("started", java.sql.Timestamp.from(now));
        verify(participants, times(2)).save(any(MatchParticipant.class));
        verify(manager).commit(tx);
    }

    @Test
    void provenanceFailureAfterRankAndHistoryWritesRequestsRollbackWithoutReceipt() {
        var writer = writer();
        writer.configureSeasonCoordinator(coordinator);
        bound();
        playerBaselines();
        match.setStatus("IN_PROGRESS");
        when(update.executeUpdate())
                .thenThrow(new IllegalStateException("provenance write failed"));
        var failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                writer.complete(
                                        9L,
                                        new MatchResultRequest(11, 7, List.of(7L), List.of(8L)),
                                        "recorder"));
        assertEquals("provenance write failed", failure.getMessage());
        assertEquals(16, ranks.findLockedByUserAndSport(7L, 2L).orElseThrow().getRatingPoints());
        assertEquals(-16, ranks.findLockedByUserAndSport(8L, 2L).orElseThrow().getRatingPoints());
        var order = inOrder(participants, em, update, manager);
        order.verify(participants, times(2)).save(any(MatchParticipant.class));
        order.verify(em).flush();
        order.verify(update).executeUpdate();
        order.verify(em).clear();
        order.verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
    }

    enum InventoryCase {
        MISSING_RESULT_TIME,
        VALID_RESULT,
        EMPTY,
        IN_PROGRESS,
        OUT_OF_SEASON
    }

    private static String h2InventorySql(String sql) {
        var predicates = new LinkedHashMap<String, String>();
        predicates.put(
                "BINARY p.result<>'DRAW'",
                "CAST(p.result AS VARBINARY)<>CAST('DRAW' AS VARBINARY)");
        predicates.put(
                "BINARY p.result NOT IN ('WIN','LOSS')",
                "CAST(p.result AS VARBINARY) NOT IN (CAST('WIN' AS VARBINARY),CAST('LOSS' AS VARBINARY))");
        predicates.put(
                "BINARY p.result<>CASE WHEN p.tournament_team_id=m.winner_tournament_team_id THEN 'WIN' ELSE 'LOSS' END",
                "CAST(p.result AS VARBINARY)<>CAST(CASE WHEN p.tournament_team_id=m.winner_tournament_team_id THEN 'WIN' ELSE 'LOSS' END AS VARBINARY)");
        for (var predicate : predicates.entrySet()) {
            assertEquals(
                    1,
                    sql.split(java.util.regex.Pattern.quote(predicate.getKey()), -1).length - 1,
                    "Review H2 compatibility when the production binary predicate changes");
            sql = sql.replace(predicate.getKey(), predicate.getValue());
        }
        assertFalse(sql.contains("BINARY p.result"));
        return sql;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InventoryCase.class)
    void evidenceRunsItsActualInventoryQueryAgainstOfflineH2Fixtures(InventoryCase scenario)
            throws Exception {

        try (var connection =
                java.sql.DriverManager.getConnection(
                        "jdbc:h2:mem:j7f_inventory_" + UUID.randomUUID(), "sa", "")) {
            var dataSource =
                    new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                            connection, true);
            var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE tournaments(id BIGINT,sport_id BIGINT,is_ranked INT)");
            jdbc.execute(
                    "CREATE TABLE matches(id BIGINT,tournament_id BIGINT,rank_season_id BIGINT,start_version INT,result_sequence BIGINT,"
                            + "policy_id VARCHAR(50),status VARCHAR(30),result_recorded_at TIMESTAMP,rating_processed_at TIMESTAMP,actual_start_at TIMESTAMP,"
                            + "team1_score INT,team2_score INT,winner_tournament_team_id BIGINT,tournament_team1_id BIGINT,tournament_team2_id BIGINT)");
            jdbc.execute(
                    "CREATE TABLE match_participants(match_id BIGINT,user_id BIGINT,tournament_team_id BIGINT,"
                            + "rating_before INT,rating_after INT,rating_change INT,result VARCHAR(10))");
            jdbc.update("INSERT INTO tournaments VALUES(10,2,1)");
            boolean valid = scenario == InventoryCase.VALID_RESULT;
            if (scenario != InventoryCase.EMPTY) {
                Instant started =
                        scenario == InventoryCase.OUT_OF_SEASON ? now.minusSeconds(86400) : now;
                jdbc.update(
                        "INSERT INTO matches VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        9L,
                        10L,
                        valid ? 5L : null,
                        valid ? 2 : null,
                        valid ? 1L : null,
                        valid ? JpaMatchSeasonCoordinator.POLICY : null,
                        scenario == InventoryCase.IN_PROGRESS ? "IN_PROGRESS" : "COMPLETED",
                        scenario == InventoryCase.MISSING_RESULT_TIME
                                        || scenario == InventoryCase.IN_PROGRESS
                                ? null
                                : java.sql.Timestamp.from(started),
                        java.sql.Timestamp.from(started),
                        java.sql.Timestamp.from(started),
                        11,
                        7,
                        20L,
                        20L,
                        21L);
                if (valid) {
                    jdbc.update("INSERT INTO match_participants VALUES(9,7,20,0,16,16,'WIN')");
                    jdbc.update("INSERT INTO match_participants VALUES(9,8,21,0,-16,-16,'LOSS')");
                }
            }
            Query metadata = mock(Query.class), query = mock(Query.class);
            when(em.createNativeQuery(
                            startsWith("SELECT COUNT(*) FROM information_schema.columns")))
                    .thenReturn(metadata);
            when(metadata.getSingleResult()).thenReturn(4L);
            var parameters = new HashMap<String, Object>();
            when(query.setParameter(anyString(), any()))
                    .thenAnswer(
                            call -> {
                                parameters.put(call.getArgument(0), call.getArgument(1));
                                return query;
                            });
            var selected = new ArrayList<Object[]>();
            when(em.createNativeQuery(startsWith("SELECT m.id,t.sport_id")))
                    .thenAnswer(
                            call -> {
                                String sql = h2InventorySql(call.getArgument(0));
                                when(query.getResultList())
                                        .thenAnswer(
                                                read -> {
                                                    selected.clear();
                                                    selected.addAll(
                                                            new org.springframework.jdbc.core
                                                                            .namedparam
                                                                            .NamedParameterJdbcTemplate(
                                                                            dataSource)
                                                                    .query(
                                                                            sql,
                                                                            parameters,
                                                                            (rs, index) -> {
                                                                                Object[] row =
                                                                                        new Object
                                                                                                [17];
                                                                                for (int i = 0;
                                                                                        i
                                                                                                < row.length;
                                                                                        i++)
                                                                                    row[i] =
                                                                                            rs
                                                                                                    .getObject(
                                                                                                            i
                                                                                                                    + 1);
                                                                                return row;
                                                                            }));
                                                    return selected;
                                                });
                                return query;
                            });
            var writer = writer();
            writer.configureSeasonCoordinator(coordinator);
            var state =
                    new SeasonLifecyclePolicy.State(season.snapshot(), 1, "Season", valid ? 1 : 0);
            var context =
                    new SeasonLifecycleStore.Context(
                            2,
                            true,
                            true,
                            List.of(state),
                            List.of(),
                            List.of(),
                            Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
            var previous =
                    org.springframework.transaction.support.TransactionSynchronizationManager
                            .isActualTransactionActive();
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(true);
            try {
                var status =
                        new JpaSeasonMatchEvidence(em, coordinator)
                                .unboundMatches(context, state)
                                .status();
                assertEquals(
                        switch (scenario) {
                            case MISSING_RESULT_TIME -> SeasonEvidencePort.Status.UNKNOWN;
                            case IN_PROGRESS -> SeasonEvidencePort.Status.BLOCKED;
                            default -> SeasonEvidencePort.Status.VERIFIED;
                        },
                        status);
                assertEquals(
                        scenario == InventoryCase.EMPTY || scenario == InventoryCase.OUT_OF_SEASON
                                ? 0
                                : 1,
                        selected.size());
                if (valid) {

                    var evidence = new JpaSeasonMatchEvidence(em, coordinator);
                    assertEquals(0, ((Number) selected.getFirst()[14]).intValue());
                    for (String invalid :
                            Arrays.asList("win", "Win", "WIN ", "LOSS", "DRAW", null)) {
                        jdbc.update(
                                "UPDATE match_participants SET result=? WHERE user_id=7", invalid);
                        assertEquals(
                                SeasonEvidencePort.Status.BLOCKED,
                                evidence.unboundMatches(context, state).status());
                        assertEquals(
                                1,
                                ((Number) selected.getFirst()[14]).intValue(),
                                "Invalid participant outcome: " + invalid);
                    }
                    jdbc.update("UPDATE match_participants SET result='WIN' WHERE user_id=7");
                    assertEquals(
                            SeasonEvidencePort.Status.VERIFIED,
                            evidence.unboundMatches(context, state).status());

                    jdbc.update(
                            "UPDATE matches SET team1_score=7,winner_tournament_team_id=NULL WHERE id=9");
                    jdbc.update("UPDATE match_participants SET result='DRAW'");
                    assertEquals(
                            SeasonEvidencePort.Status.BLOCKED,
                            evidence.unboundMatches(context, state).status());
                    assertEquals(0, ((Number) selected.getFirst()[14]).intValue());
                    jdbc.update("UPDATE match_participants SET result='draw' WHERE user_id=7");
                    assertEquals(
                            SeasonEvidencePort.Status.BLOCKED,
                            evidence.unboundMatches(context, state).status());
                    assertEquals(1, ((Number) selected.getFirst()[14]).intValue());
                }
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .setActualTransactionActive(previous);
            }
        }
    }
}
