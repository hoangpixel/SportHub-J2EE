package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.Receipt;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ProductionMatchCoordinatorIntegrationTest {
    final Instant now = Instant.parse("2026-11-29T08:00:00.123456Z");
    EntityManager target, em;
    EntityManagerFactory emf;
    EntityTransaction jpaTx;
    JpaTransactionManager manager;
    DataSource ds;
    MatchLifecycleService service;
    JpaMatchSeasonCoordinator coordinator;
    JpaSeasonMatchEvidence evidence;
    WorkflowTransaction workflows;
    JpaSportTransactionRunner runner;
    WorkflowRosterReader reader;
    RegistrationWorkflowV2 registrations;
    Match match;
    Tournament tournament;
    RankSeasonEntity season;
    final Map<Long, User> people = new HashMap<>();
    final Map<Long, UserSportRank> currentRanks = new HashMap<>();
    final Map<Long, TournamentTeam> entries = new HashMap<>();
    final List<MatchParticipant> persistedParticipants = new ArrayList<>();
    final Map<Long, Receipt> approvals = new HashMap<>();
    final Map<Long, OfficialEntryMaterializer.MaterializationReceipt> receipts = new HashMap<>();
    final IdentityHashMap<Object, Object> resources = new IdentityHashMap<>();
    final Set<String> phases = new HashSet<>();
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    Object[] provenance;
    boolean unmapped, wrongSeason, failProvenance, corruptParticipants;
    int forbiddenConnections;
    final AtomicBoolean active = new AtomicBoolean();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        target = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        jpaTx = mock(EntityTransaction.class);
        ds = mock(DataSource.class);
        when(target.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(emf.createEntityManager()).thenReturn(target);
        when(emf.createEntityManager(anyMap())).thenReturn(target);
        when(target.isOpen()).thenReturn(true);
        when(target.getTransaction()).thenReturn(jpaTx);
        when(target.isJoinedToTransaction()).thenAnswer(c -> active.get());
        when(jpaTx.isActive()).thenAnswer(c -> active.get());
        doAnswer(
                        c -> {
                            active.set(true);
                            return null;
                        })
                .when(jpaTx)
                .begin();
        doAnswer(
                        c -> {
                            active.set(false);
                            return null;
                        })
                .when(jpaTx)
                .commit();
        doAnswer(
                        c -> {
                            active.set(false);
                            return null;
                        })
                .when(jpaTx)
                .rollback();
        when(target.unwrap(org.hibernate.Session.class))
                .thenReturn(mock(org.hibernate.Session.class));
        doAnswer(
                        c -> {
                            forbiddenConnections++;
                            throw new AssertionError("JDBC_FORBIDDEN");
                        })
                .when(ds)
                .getConnection();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        manager = new JpaTransactionManager(emf);
        manager.setDataSource(ds);
        manager.setJpaDialect(
                new DefaultJpaDialect() {
                    @Override
                    public Object beginTransaction(
                            EntityManager actual, TransactionDefinition definition) {
                        assertSame(target, actual);
                        assertEquals(
                                TransactionDefinition.ISOLATION_READ_COMMITTED,
                                definition.getIsolationLevel());
                        actual.getTransaction().begin();
                        return null;
                    }

                    @Override
                    public ConnectionHandle getJdbcConnection(
                            EntityManager actual, boolean readOnly) {
                        assertSame(target, actual);
                        return () -> {
                            forbiddenConnections++;
                            throw new AssertionError("CONNECTION_ACCESS_FORBIDDEN");
                        };
                    }
                });
        var sports = mock(SportRepository.class);
        var seasons = mock(RankSeasonJpaRepository.class);
        var users = mock(UserRepository.class);
        var ranks = mock(UserSportRankRepository.class);
        var matches = mock(MatchRepository.class);
        var participants = mock(MatchParticipantRepository.class);
        Sport sport = new Sport();
        sport.setId(2L);
        sport.setStatus(SportStatus.ACTIVE);
        when(sports.findLockedById(2L))
                .thenAnswer(
                        c -> {
                            owned("sport");
                            return Optional.of(sport);
                        });
        season = new RankSeasonEntity();
        set(season, "id", 5L);
        set(season, "sportId", 2L);
        set(season, "status", SeasonStatus.ACTIVE);
        set(season, "version", 2);
        set(season, "startAt", now.minusSeconds(1800));
        set(season, "endAt", now.plusSeconds(1800));
        set(season, "enrollmentActivatedAt", now.minusSeconds(1800));
        when(seasons.lockLive(eq(2L), any())).thenReturn(List.of(season));
        when(seasons.lockRequestedAndLive(eq(2L), eq(5L), any())).thenReturn(List.of(season));
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenReturn(List.of(season));
        tournament = new Tournament();
        tournament.setId(4L);
        tournament.setName("Offline cup");
        tournament.setSport(sport);
        tournament.setRanked(true);
        tournament.setBracketType("SINGLE_ELIMINATION");
        tournament.setMinPlayersPerTeam(1);
        tournament.setMaxPlayersPerTeam(1);
        tournament.setMaxTeams(8);
        tournament.setStartDate(now.atOffset(ZoneOffset.UTC).toLocalDate());
        tournament.setEndDate(tournament.getStartDate());
        for (long user : List.of(7L, 8L)) {
            User account = new User();
            account.setId(user);
            account.setStatus(UserStatus.ACTIVE);
            people.put(user, account);
            UserSportRank rank = new UserSportRank();
            rank.setId(user + 10);
            rank.setUser(account);
            rank.setSport(sport);
            currentRanks.put(user, rank);
            when(users.findLockedById(user))
                    .thenAnswer(
                            c -> {
                                owned("user-rank");
                                return Optional.of(account);
                            });
            when(ranks.findLockedByUserAndSport(user, 2L)).thenReturn(Optional.of(rank));
            when(users.findById(user)).thenReturn(Optional.of(account));
            Team team = new Team();
            team.setId(user == 7 ? 3L : 6L);
            team.setName("Team " + user);
            team.setSport(sport);
            team.setOwnerUser(account);
            TournamentTeam entry = new TournamentTeam();
            entry.setId(user == 7 ? 901L : 902L);
            entry.setTeam(team);
            entry.setTournament(tournament);
            entry.setRegistrationStatus("APPROVED");
            entries.put(entry.getId(), entry);
            when(target.find(Team.class, team.getId(), LockModeType.PESSIMISTIC_WRITE))
                    .thenReturn(team);
            when(target.find(TournamentTeam.class, entry.getId(), LockModeType.PESSIMISTIC_WRITE))
                    .thenReturn(entry);
            long request = user + 10;
            String command =
                    "00000000-0000-4000-8000-" + (user == 7 ? "000000000001" : "000000000002");
            String material =
                    "00000000-0000-4000-8000-" + (user == 7 ? "000000000003" : "000000000004");
            List<FrozenPlayer> frozen =
                    List.of(
                            new FrozenPlayer(
                                    user, user + 60, 2, true, user + 10, user + 20, 0, "IRON"));
            Receipt approval =
                    new Receipt(
                            SeasonRegistrationProtocol.VERSION,
                            command,
                            "APPROVE",
                            "A".repeat(64),
                            command,
                            Long.toString(request),
                            "4",
                            Long.toString(team.getId()),
                            "5",
                            "PENDING",
                            "APPROVED",
                            1,
                            2,
                            1,
                            now.minusSeconds(60),
                            null,
                            "B".repeat(64),
                            frozen);
            approvals.put(entry.getId(), approval);
            String digest =
                    SeasonRegistrationProtocol.digest(
                            List.of(
                                    OfficialEntryMaterializer.PROTOCOL,
                                    material,
                                    command,
                                    approval.fingerprint(),
                                    approval.registrationId(),
                                    entry.getId(),
                                    "4",
                                    approval.teamId(),
                                    2L,
                                    "5",
                                    2L,
                                    approval.rosterFingerprint(),
                                    approval.occurredAt()));
            receipts.put(
                    entry.getId(),
                    new OfficialEntryMaterializer.MaterializationReceipt(
                            OfficialEntryMaterializer.PROTOCOL,
                            material,
                            command,
                            approval.fingerprint(),
                            approval.registrationId(),
                            Long.toString(entry.getId()),
                            "4",
                            approval.teamId(),
                            "2",
                            "5",
                            2,
                            approval.rosterFingerprint(),
                            approval.occurredAt(),
                            digest));
        }
        User recorder = new User();
        recorder.setId(99L);
        when(users.findByUsername("recorder")).thenReturn(Optional.of(recorder));
        match = new Match();
        match.setId(9L);
        match.setTournament(tournament);
        match.setTeam1TournamentTeam(entries.get(901L));
        match.setTeam2TournamentTeam(entries.get(902L));
        match.setStatus("SCHEDULED");
        match.setMatchNumber(1);
        var round = new TournamentRound();
        round.setId(12L);
        round.setName("Final");
        match.setRound(round);
        var court = new Court();
        court.setId(22L);
        match.setCourt(court);
        match.setScheduledStartAt(LocalDateTime.ofInstant(now.minusSeconds(60), ZoneOffset.UTC));
        match.setScheduledEndAt(LocalDateTime.ofInstant(now.plusSeconds(60), ZoneOffset.UTC));
        when(matches.findLockedById(9L))
                .thenAnswer(
                        c -> {
                            owned("match");
                            return Optional.of(match);
                        });
        when(target.find(Match.class, 9L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(match);
        when(target.find(Tournament.class, 4L, LockModeType.PESSIMISTIC_WRITE))
                .thenReturn(tournament);
        when(target.find(Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        when(target.createNativeQuery(anyString())).thenAnswer(c -> query(c.getArgument(0)));
        when(target.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(c -> query(c.getArgument(0)));
        when(target.createQuery(anyString(), eq(UserSeasonEnrollmentEntity.class)))
                .thenAnswer(
                        c -> {
                            Map<String, Object> p = new HashMap<>();
                            TypedQuery<UserSeasonEnrollmentEntity> q = mock(TypedQuery.class);
                            when(q.setParameter(anyString(), any()))
                                    .thenAnswer(
                                            call -> {
                                                p.put(call.getArgument(0), call.getArgument(1));
                                                return q;
                                            });
                            when(q.getResultList())
                                    .thenAnswer(
                                            call -> {
                                                long user = ((Number) p.get("user")).longValue();
                                                return List.of(
                                                        UserSeasonEnrollmentEntity.from(
                                                                new Enrollment(
                                                                        5,
                                                                        2,
                                                                        user,
                                                                        user + 10,
                                                                        2,
                                                                        0,
                                                                        "IRON",
                                                                        0,
                                                                        0,
                                                                        0,
                                                                        0,
                                                                        EnrollmentSource
                                                                                .FRESH_START,
                                                                        now.minusSeconds(1800),
                                                                        now.minusSeconds(1800))));
                                            });
                            return q;
                        });
        TypedQuery<RankSeasonEntity> sq = mock(TypedQuery.class, RETURNS_SELF);
        when(sq.getResultList()).thenReturn(List.of(season));
        when(target.createQuery(
                        startsWith("select s from RankSeasonEntity"), eq(RankSeasonEntity.class)))
                .thenReturn(sq);
        registrations = mock(RegistrationWorkflowV2.class);
        for (var a : approvals.values())
            when(registrations.verifiedFrozen(Long.parseLong(a.registrationId())))
                    .thenAnswer(
                            c -> {
                                owned("frozen-history");
                                return a.frozenPlayers();
                            });
        reader = new WorkflowRosterReader(em, registrations);
        var gateway =
                new JdbcTournamentRosterGateway(
                        mock(org.springframework.jdbc.core.JdbcTemplate.class));
        ObjectProvider<WorkflowRosterReader> readers = mock(ObjectProvider.class);
        when(readers.getIfAvailable()).thenReturn(reader);
        set(gateway, "verifiedReaders", readers);
        when(participants.existsByMatchIdAndUser_Id(anyLong(), anyLong()))
                .thenAnswer(
                        c ->
                                persistedParticipants.stream()
                                        .anyMatch(
                                                p ->
                                                        p.getMatchId().equals(c.getArgument(0))
                                                                && p.getUser()
                                                                        .getId()
                                                                        .equals(c.getArgument(1))));
        when(participants.save(any(MatchParticipant.class)))
                .thenAnswer(
                        c -> {
                            owned("history");
                            MatchParticipant value = c.getArgument(0);
                            persistedParticipants.add(value);
                            return value;
                        });
        var historyTarget = new MatchHistoryService(participants, users);
        var factory = new ProxyFactory(historyTarget);
        factory.setProxyTargetClass(true);
        factory.addAdvice(
                new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        var history = (MatchHistoryService) factory.getProxy();
        service =
                new MatchLifecycleService(
                        matches,
                        users,
                        mock(RankService.class),
                        new EloService(),
                        history,
                        gateway,
                        em,
                        mock(ObjectProvider.class));
        set(service, "transactionManager", manager);
        runner =
                JpaSportTransactionRunner.forWorkflowMatches(
                        em, manager, sports, seasons, users, ranks);
        coordinator =
                new JpaMatchSeasonCoordinator(runner, em, Clock.fixed(now, ZoneOffset.UTC), reader);
        service.configureSeasonCoordinator(coordinator);
        evidence = new JpaSeasonMatchEvidence(em, coordinator);
        workflows = new WorkflowTransaction(em, manager);
        provenance = new Object[] {2L, true, null, null, null, null, null};
    }

    @AfterEach
    void cleanup() {
        assertEquals(0, forbiddenConnections);
        assertFalse(TransactionSynchronizationManager.hasResource(emf));
        assertFalse(TransactionSynchronizationManager.hasResource(ds));
    }

    void owned(String phase) {
        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        assertTrue(TransactionSynchronizationManager.isSynchronizationActive());
        assertFalse(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
        var holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(emf);
        assertNotNull(holder);
        assertSame(target, holder.getEntityManager());
        assertSame(target, ((EntityManagerProxy) em).getTargetEntityManager());
        Object connection = TransactionSynchronizationManager.getResource(ds);
        assertInstanceOf(ConnectionHolder.class, connection);
        Object previous = resources.putIfAbsent(holder, connection);
        if (previous != null) assertSame(previous, connection);
        phases.add(phase);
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
                    LocalDateTime.ofInstant(now, ZoneOffset.UTC).toString().replace('T', ' ')
                };
        match.setStatus("IN_PROGRESS");
        match.setActualStartAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
    }

    MatchResultRequest result() {
        return new MatchResultRequest(2, 1, List.of(7L), List.of(8L));
    }

    @Test
    void actualStartUsesBothFrozenRostersAndOneActualManagerTransaction() {
        var dto = service.start(9L);
        assertEquals("IN_PROGRESS", dto.status());
        assertEquals(5L, provenance[2]);
        assertEquals(2, provenance[4]);
        assertEquals(JpaMatchSeasonCoordinator.POLICY, provenance[5]);
        verify(registrations, atLeastOnce()).verifiedFrozen(17);
        verify(registrations, atLeastOnce()).verifiedFrozen(18);
        verify(jpaTx, times(1)).begin();
        verify(jpaTx, times(1)).commit();
        verify(target, never()).clear();
        assertTrue(phases.containsAll(Set.of("sport", "frozen-history", "match")));
    }

    @Test
    void actualCompleteRetainsExistingEloHistoryAndProvenanceWithinOneTransaction() {
        bound();
        var dto = service.complete(9L, result(), "recorder");
        assertEquals("COMPLETED", dto.status());
        assertEquals(16, currentRanks.get(7L).getRatingPoints());
        assertEquals(-16, currentRanks.get(8L).getRatingPoints());
        assertEquals(1, currentRanks.get(7L).getRankedMatches());
        assertEquals(1, currentRanks.get(8L).getLosses());
        assertEquals(2, persistedParticipants.size());
        assertEquals(1L, season.getResultSequence());
        assertEquals(1L, provenance[3]);
        verify(jpaTx, times(1)).begin();
        verify(jpaTx, times(1)).commit();
        assertTrue(phases.containsAll(Set.of("history", "frozen-history", "match", "user-rank")));
        verify(target, never()).persist(any(UserSportRank.class));
    }

    @Test
    void forgedActualParticipantCannotSettleRanks() {
        bound();
        assertThrows(
                RuntimeException.class,
                () ->
                        service.complete(
                                9L,
                                new MatchResultRequest(2, 1, List.of(8L), List.of(7L)),
                                "recorder"));
        assertEquals(0, currentRanks.get(7L).getRatingPoints());
        assertTrue(persistedParticipants.isEmpty());
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void forgedAndLegacyUnmappedEntryRollBackBeforeStart() {
        unmapped = true;
        assertThrows(RuntimeException.class, () -> service.start(9L));
        assertEquals("SCHEDULED", match.getStatus());
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void forgedCanonicalEntryIdCannotStartOrComplete() {
        var forged = new TournamentTeam();
        forged.setId(999L);
        forged.setTournament(tournament);
        forged.setRegistrationStatus("APPROVED");
        match.setTeam1TournamentTeam(forged);
        assertThrows(RuntimeException.class, () -> service.start(9L));
        bound();
        assertThrows(RuntimeException.class, () -> service.complete(9L, result(), "recorder"));
        verify(jpaTx, times(2)).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void unknownTransactionOrMissingResourceCannotProduceTrustedEvidence() {
        var identity = new MatchTransactionIdentity(em, manager);
        assertThrows(IllegalStateException.class, identity::capture);
        var failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                workflows.write(
                                        2,
                                        scope -> {
                                            Object resource =
                                                    TransactionSynchronizationManager
                                                            .unbindResource(ds);
                                            try {
                                                identity.capture();
                                                return null;
                                            } finally {
                                                TransactionSynchronizationManager.bindResource(
                                                        ds, resource);
                                            }
                                        }));
        assertEquals("MATCH_TRANSACTION_RESOURCE_MISMATCH", failure.getMessage());
        verify(jpaTx).rollback();
    }

    @Test
    void actualReadOnlyTransactionIsNotAnEvidenceOwner() {
        var template = new org.springframework.transaction.support.TransactionTemplate(manager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setReadOnly(true);
        var identity = new MatchTransactionIdentity(em, manager);
        assertThrows(
                IllegalStateException.class, () -> template.execute(status -> identity.capture()));
        verify(jpaTx).rollback();
    }

    @Test
    void unrelatedTargetContextCannotSupplyEvidence() {
        EntityManager unrelated = mock(EntityManager.class);
        when(unrelated.getEntityManagerFactory()).thenReturn(emf);
        when(unrelated.isOpen()).thenReturn(true);
        when(unrelated.isJoinedToTransaction()).thenReturn(true);
        var identity = new MatchTransactionIdentity(unrelated, manager);
        assertThrows(RuntimeException.class, () -> workflows.write(2, scope -> identity.capture()));
        verify(jpaTx).rollback();
    }

    @Test
    void matchCannotClaimStartBeforeFrozenApproval() {
        bound();
        provenance[6] =
                LocalDateTime.ofInstant(now.minusSeconds(120), ZoneOffset.UTC)
                        .toString()
                        .replace('T', ' ');
        assertThrows(RuntimeException.class, () -> service.complete(9L, result(), "recorder"));
        assertTrue(persistedParticipants.isEmpty());
        verify(jpaTx).rollback();
    }

    @Test
    void wrongFrozenSeasonCannotBindStart() {
        wrongSeason = true;
        assertThrows(RuntimeException.class, () -> service.start(9L));
        assertNull(provenance[2]);
        verify(jpaTx).rollback();
    }

    @Test
    void provenancePersistenceFailureNeverReturnsSuccess() {
        failProvenance = true;
        assertThrows(RuntimeException.class, () -> service.start(9L));
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void currentLockedRatingsAreUsedRatherThanFrozenApprovalRatings() {
        bound();
        currentRanks.get(7L).setRatingPoints(100);
        currentRanks.get(7L).setRankTier("BRONZE");
        currentRanks.get(8L).setRatingPoints(300);
        currentRanks.get(8L).setRankTier("GOLD");
        int delta = new EloService().delta(100, 300, true);
        service.complete(9L, result(), "recorder");
        assertEquals(100 + delta, currentRanks.get(7L).getRatingPoints());
        assertEquals(
                300 + new EloService().delta(300, 100, false),
                currentRanks.get(8L).getRatingPoints());
        assertEquals(0, approvals.get(901L).frozenPlayers().getFirst().rating());
        assertEquals(100, persistedParticipants.getFirst().getRatingBefore());
    }

    @Test
    void unjoinedEntityManagerCannotSupplyWorkflowEvidence() {
        var identity = new MatchTransactionIdentity(em, manager);
        assertThrows(
                RuntimeException.class,
                () ->
                        workflows.write(
                                2,
                                scope -> {
                                    when(target.isJoinedToTransaction()).thenReturn(false);
                                    return identity.capture();
                                }));
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void participantEvidenceFailureRollsBackActualLifecycleAndHistoryTransaction() {
        bound();
        corruptParticipants = true;
        assertThrows(RuntimeException.class, () -> service.complete(9L, result(), "recorder"));
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
        assertEquals(2, persistedParticipants.size());
    }

    @Test
    void commitFailurePropagatesWithoutReceiptOrRetry() {
        doThrow(new RollbackException("mock commit failure")).when(jpaTx).commit();
        assertThrows(RuntimeException.class, () -> service.start(9L));
        verify(jpaTx, times(1)).begin();
        verify(jpaTx, times(1)).commit();
    }

    @Test
    void fullEvidenceRequiresBothOriginalRostersInWorkflowTransaction() {
        bound();
        service.complete(9L, result(), "recorder");
        var state =
                new SeasonLifecyclePolicy.State(
                        season.snapshot(), 1, "Season", season.getResultSequence());
        var context =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
        var accepted =
                workflows.write(
                        2,
                        scope -> {
                            owned("season-evidence");
                            return evidence.unboundMatches(context, state);
                        });
        assertEquals(SeasonEvidencePort.Status.VERIFIED, accepted.status());
        unmapped = true;
        var rejected = workflows.write(2, scope -> evidence.unboundMatches(context, state));
        assertEquals(SeasonEvidencePort.Status.BLOCKED, rejected.status());
    }

    @Test
    void absentCoordinatorStaysUnknownEvenWithValidMappingAndMetadata() {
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
        var value =
                workflows.write(
                        2, scope -> new JpaSeasonMatchEvidence(em).unboundMatches(context, state));
        assertEquals(SeasonEvidencePort.Status.UNKNOWN, value.status());
    }

    @Test
    void wrongManagerOrFactoryCannotBeInstalled() {
        var other = new JpaTransactionManager(emf);
        other.setDataSource(ds);
        set(service, "transactionManager", other);
        assertFalse(coordinator.covers(em));
        assertThrows(IllegalStateException.class, () -> coordinator.bindWriter(service));
        var foreign = new JpaTransactionManager(mock(EntityManagerFactory.class));
        foreign.setDataSource(ds);
        assertThrows(
                IllegalStateException.class,
                () ->
                        JpaSportTransactionRunner.forWorkflowMatches(
                                em,
                                foreign,
                                mock(SportRepository.class),
                                mock(RankSeasonJpaRepository.class),
                                mock(UserRepository.class),
                                mock(UserSportRankRepository.class)));
    }

    @Test
    void replacingConnectionResourceInsideCallbackFailsClosed() {
        assertThrows(
                RuntimeException.class,
                () ->
                        runner.execute(
                                2,
                                null,
                                scope -> {
                                    TransactionSynchronizationManager.unbindResource(ds);
                                    TransactionSynchronizationManager.bindResource(
                                            ds, mock(ConnectionHolder.class));
                                    return "not a receipt";
                                }));
        verify(jpaTx).rollback();
        verify(jpaTx, never()).commit();
    }

    @Test
    void duplicateResultRemainsRejectedBeforeSettlement() {
        bound();
        service.complete(9L, result(), "recorder");
        int rating = currentRanks.get(7L).getRatingPoints();
        assertThrows(RuntimeException.class, () -> service.complete(9L, result(), "recorder"));
        assertEquals(rating, currentRanks.get(7L).getRatingPoints());
        assertEquals(2, persistedParticipants.size());
        verify(jpaTx, times(1)).commit();
    }

    @Test
    void participantQueryMayFlushOnlyCompleteGuardedMatchRow() {
        bound();
        var history = (MatchHistoryService) ReflectionTestUtils.getField(service, "history");
        var participants =
                (com.sporthub.repository.MatchParticipantRepository)
                        ReflectionTestUtils.getField(history, "matchParticipantRepository");
        when(participants.existsByMatchIdAndUser_Id(anyLong(), anyLong()))
                .thenAnswer(
                        call -> {
                            assertEquals("COMPLETED", match.getStatus());
                            assertNotNull(match.getRatingProcessedAt());
                            assertEquals(match.getResultEnteredAt(), match.getRatingProcessedAt());
                            return false;
                        });
        service.complete(9L, result(), "recorder");
        assertEquals(2, persistedParticipants.size());
        verify(jpaTx).commit();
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
        when(q.getSingleResult())
                .thenAnswer(
                        c -> {
                            owned("metadata-audit");
                            if (sql.contains("information_schema.columns")) return 4L;
                            if (sql.contains("rank_season_lifecycle_audits")) return 1L;
                            throw new AssertionError(sql);
                        });
        when(q.getResultList())
                .thenAnswer(
                        c -> {
                            if (TransactionSynchronizationManager.isActualTransactionActive())
                                owned("query");
                            if (sql.startsWith("SELECT t.sport_id"))
                                return Collections.singletonList(provenance.clone());
                            if (sql.startsWith("SELECT tournament_id,tournament_team1_id"))
                                return Collections.singletonList(
                                        new Object[] {
                                            match.getTournament().getId(),
                                            match.getTeam1TournamentTeam().getId(),
                                            match.getTeam2TournamentTeam().getId()
                                        });
                            if (sql.startsWith(
                                    "SELECT user_id,tournament_team_id FROM match_participants"))
                                return persistedParticipants.stream()
                                        .map(
                                                v ->
                                                        new Object[] {
                                                            v.getUser().getId(),
                                                            corruptParticipants
                                                                    ? 999L
                                                                    : v.getTournamentTeamId()
                                                        })
                                        .toList();
                            if (sql.startsWith("SELECT m.id,t.sport_id")) return inventory();
                            return scalar(sql, p).stream().map(this::tuple).toList();
                        });
        when(q.executeUpdate())
                .thenAnswer(
                        c -> {
                            owned("provenance-write");
                            if (!sql.startsWith("UPDATE matches")) throw new AssertionError(sql);
                            if (failProvenance) return 0;
                            if (p.containsKey("season")) {
                                provenance[2] = p.get("season");
                                provenance[4] = p.get("version");
                                provenance[5] = p.get("policy");
                                provenance[6] =
                                        LocalDateTime.ofInstant(
                                                        ((java.sql.Timestamp) p.get("occurred"))
                                                                .toInstant(),
                                                        ZoneOffset.UTC)
                                                .toString()
                                                .replace('T', ' ');
                            } else provenance[3] = p.get("sequence");
                            return 1;
                        });
        return q;
    }

    List<Object[]> inventory() {
        if (!"COMPLETED".equals(match.getStatus())) return List.of();
        return Collections.singletonList(
                new Object[] {
                    9L,
                    2L,
                    provenance[2],
                    provenance[4],
                    provenance[3],
                    provenance[5],
                    match.getStatus(),
                    match.getResultEnteredAt(),
                    match.getRatingProcessedAt(),
                    match.getActualStartAt(),
                    match.getTeam1Score(),
                    match.getTeam2Score(),
                    match.getWinnerTournamentTeam().getId(),
                    2L,
                    0L,
                    1L,
                    1L
                });
    }

    List<Map<String, Object>> scalar(String sql, Map<String, Object> p) throws Exception {
        if (sql.contains("FROM tournament_official_entries")) {
            if (unmapped) return List.of();
            long entry = ((Number) p.get("id")).longValue();
            var r = receipts.get(entry);
            if (r == null) return List.of();
            return List.of(
                    map(
                            "request_id",
                            Long.parseLong(r.requestId()),
                            "tournament_team_id",
                            entry,
                            "tournament_id",
                            4L,
                            "team_id",
                            Long.parseLong(r.teamId()),
                            "sport_id",
                            2L,
                            "season_id",
                            wrongSeason ? 99L : 5L,
                            "approve_command_id",
                            r.approveCommandId(),
                            "approval_version",
                            2L,
                            "roster_fingerprint",
                            r.rosterFingerprint(),
                            "materialization_command_id",
                            r.commandId(),
                            "materialized_at",
                            r.occurredAt()));
        }
        if (sql.contains("FROM tournament_teams")) {
            long entry = ((Number) p.get("id")).longValue();
            var r = receipts.get(entry);
            return List.of(
                    map(
                            "id",
                            entry,
                            "tournament_id",
                            4L,
                            "team_id",
                            Long.parseLong(r.teamId()),
                            "registration_status",
                            "APPROVED",
                            "registered_at",
                            r.occurredAt()));
        }
        if (sql.contains("FROM tournament_season_bindings"))
            return List.of(map("season_id", 5L, "sport_id", 2L));
        if (sql.contains("FROM tournaments"))
            return List.of(map("sport_id", 2L, "is_ranked", true));
        if (sql.contains("FROM teams")) return List.of(map("sport_id", 2L));
        if (sql.contains("FROM tournament_registration_requests"))
            return List.of(map("status", "APPROVED", "version", 2L, "is_ranked", true));
        if (sql.contains("FROM registration_workflow_commands")) {
            var a =
                    approvals.values().stream()
                            .filter(v -> v.commandId().equals(p.get("c")))
                            .findFirst()
                            .orElseThrow();
            return List.of(
                    map(
                            "operation",
                            "APPROVE",
                            "command_fingerprint",
                            a.fingerprint(),
                            "receipt_json",
                            json.writeValueAsString(a)));
        }
        if (sql.contains("FROM tournament_materialization_receipts")) {
            var r =
                    receipts.values().stream()
                            .filter(v -> v.commandId().equals(p.get("c")))
                            .findFirst()
                            .orElseThrow();
            return List.of(
                    map(
                            "protocol",
                            r.protocol(),
                            "command_fingerprint",
                            r.fingerprint(),
                            "receipt_json",
                            json.writeValueAsString(r)));
        }
        throw new AssertionError("Unexpected SQL: " + sql);
    }

    static void set(Object target, String field, Object value) {
        ReflectionTestUtils.setField(target, field, value);
    }

    static Map<String, Object> map(Object... v) {
        var m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < v.length; i += 2) m.put((String) v[i], v[i + 1]);
        return m;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    Tuple tuple(Map<String, Object> values) {
        Tuple t = mock(Tuple.class);
        List<TupleElement<?>> fields = new ArrayList<>();
        for (String key : values.keySet()) {
            TupleElement field = mock(TupleElement.class);
            when(field.getAlias()).thenReturn(key);
            fields.add(field);
            when(t.get(field)).thenReturn(values.get(key));
        }
        when(t.getElements()).thenReturn(fields);
        return t;
    }
}
