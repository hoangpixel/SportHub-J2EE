package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.dto.request.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "spring.jpa.show-sql=false",
            "logging.level.root=WARN",
            "logging.level.org.hibernate.SQL=OFF"
        },
        showSql = false)
@Import({
    MatchLifecycleService.class,
    RankService.class,
    EloService.class,
    MatchHistoryService.class,
    UserService.class,
    AccessControlService.class
})
@EnableMethodSecurity
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MatchRankIntegrationTest {
    @Autowired MatchLifecycleService service;
    @Autowired RankService ranks;
    @Autowired EloService elo;
    @Autowired MatchHistoryService history;
    @Autowired MatchRepository matches;
    @Autowired MatchParticipantRepository participants;
    @Autowired UserSportRankRepository rankRows;
    @Autowired UserRepository users;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @MockBean AccountRankInitialization rankInitialization;
    AccountRankInitialization.Prepared rankScope;
    @MockBean TournamentRosterGateway rosters;
    @MockBean AzureBlobStorageService storage;
    @MockBean org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired UserService userService;
    @Autowired AccessControlService accessControl;
    @Autowired javax.sql.DataSource dataSource;
    User a, b, substitute, recorder;
    Sport sport, secondSport;
    Tournament tournament;
    TournamentTeam teamA, teamB;
    Match match, next;
    Long courtId, roundId;

    void auth(String... permissions) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "staff",
                                "",
                                Arrays.stream(permissions)
                                        .map(SimpleGrantedAuthority::new)
                                        .toList()));
    }

    <T> T tx(java.util.function.Supplier<T> action) {
        return new TransactionTemplate(manager).execute(s -> action.get());
    }

    <T> T save(T value) {
        em.persist(value);
        return value;
    }

    User user() {
        User u = new User();
        u.setUsername("u" + UUID.randomUUID().toString().replace("-", ""));
        u.setEmail(u.getUsername() + "@test.invalid");
        return save(u);
    }

    Sport sport() {
        Sport s = new Sport();
        s.setName("sport-" + UUID.randomUUID());
        s.setDefaultMatchDurationMinutes(15);
        return save(s);
    }

    TournamentTeam team(User owner) {
        Team t = new Team();
        t.setName(owner.getUsername());
        t.setSport(sport);
        t.setOwnerUser(owner);
        save(t);
        TournamentTeam tt = new TournamentTeam();
        tt.setTeam(t);
        tt.setTournament(tournament);
        tt.setRegistrationStatus("APPROVED");
        return save(tt);
    }

    TournamentRound round(int number) {
        TournamentRound r = new TournamentRound();
        r.setTournament(tournament);
        r.setName("Round " + number);
        r.setRoundNumber(number);
        return save(r);
    }

    Match match(TournamentRound round) {
        Match m = new Match();
        m.setTournament(tournament);
        m.setRound(round);
        m.setMatchNumber(1);
        m.setStatus("CREATED");
        return save(m);
    }

    @BeforeEach
    void setup() {
        rankScope = mock(AccountRankInitialization.Prepared.class);
        when(rankInitialization.prepare()).thenReturn(rankScope);
        auth("MANAGE_MATCHES", "MANAGE_TOURNAMENTS", "VIEW_MATCHES");
        tx(
                () -> {
                    a = user();
                    b = user();
                    substitute = user();
                    recorder = user();
                    sport = sport();
                    secondSport = sport();
                    tournament = new Tournament();
                    tournament.setName("Cup");
                    tournament.setSport(sport);
                    tournament.setCreatedBy(recorder);
                    tournament.setStartDate(LocalDate.now());
                    tournament.setEndDate(LocalDate.now());
                    tournament.setMinPlayersPerTeam(1);
                    tournament.setMaxPlayersPerTeam(2);
                    save(tournament);
                    teamA = team(a);
                    teamB = team(b);
                    Venue venue = new Venue();
                    venue.setName("Test venue");
                    venue.setAddress("Test address");
                    venue.setOwner(recorder);
                    save(venue);
                    Court court = new Court();
                    court.setName("Test court");
                    court.setVenue(venue);
                    court.setSport(sport);
                    save(court);
                    courtId = court.getId();
                    var round = round(1);
                    roundId = round.getId();
                    next = match(round(2));
                    match = match(round);
                    match.setTeam1TournamentTeam(teamA);
                    match.setTeam2TournamentTeam(teamB);
                    match.setNextMatch(next);
                    match.setNextMatchSlot("TEAM1");
                    match.setCourt(court);
                    match.setStatus("SCHEDULED");
                    match.setScheduledStartAt(LocalDateTime.now().minusHours(2));
                    match.setScheduledEndAt(LocalDateTime.now().minusHours(1));
                    return null;
                });
        when(rosters.rosterUserIds(teamA.getId()))
                .thenReturn(List.of(a.getId(), substitute.getId()));
        when(rosters.rosterUserIds(teamB.getId())).thenReturn(List.of(b.getId()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    MatchResultRequest result() {
        return new MatchResultRequest(11, 7, List.of(a.getId()), List.of(b.getId()));
    }

    void seedRank(User u, int points) {
        tx(
                () -> {
                    var r = new UserSportRank();
                    r.setUser(em.getReference(User.class, u.getId()));
                    r.setSport(em.getReference(Sport.class, sport.getId()));
                    r.setRatingPoints(points);
                    r.setRankTier(elo.tier(points));
                    save(r);
                    return null;
                });
    }

    @Test
    void rankedCompletionIsAtomicAndHistoryIsPrivateFilteredAndPaginated() {
        seedRank(a, 200);
        seedRank(b, 420);
        var started = service.start(match.getId());
        assertEquals("IN_PROGRESS", started.status());
        assertEquals(courtId, started.courtId());
        assertEquals(1, started.matchNumber());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertEquals("COMPLETED", done.status());
        assertNotNull(done.ratingProcessedAt());
        assertEquals(recorder.getId(), done.resultEnteredBy());
        assertEquals(225, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(395, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, ranks.getRank(b.getId(), sport.getId()).losses());
        assertThrows(
                ResourceNotFoundException.class,
                () -> ranks.getRank(substitute.getId(), sport.getId()));
        assertTrue(rankRows.findByUser_IdAndSport_Id(substitute.getId(), sport.getId()).isEmpty());
        assertEquals(
                teamA.getId(),
                tx(
                        () ->
                                matches.findById(next.getId())
                                        .orElseThrow()
                                        .getTeam1TournamentTeam()
                                        .getId()));
        var mine = history.getMyMatchHistory(a.getUsername(), 0, 1, sport.getId(), MatchResult.WIN);
        assertEquals(1, mine.getTotalElements());
        assertEquals(200, mine.getContent().getFirst().getRatingBefore());
        assertEquals(25, mine.getContent().getFirst().getRatingChange());
        assertEquals("11 - 7", mine.getContent().getFirst().getScore());
        assertEquals(
                "7 - 11",
                history.getMyMatchHistory(b.getUsername(), 0, 10)
                        .getContent()
                        .getFirst()
                        .getScore());
        assertEquals(
                0, history.getMyMatchHistory(substitute.getUsername(), 0, 10).getTotalElements());
        assertEquals(
                0,
                history.getMyMatchHistory(a.getUsername(), 0, 10, secondSport.getId(), null)
                        .getTotalElements());
        assertEquals(
                0,
                history.getMyMatchHistory(a.getUsername(), 0, 10, null, MatchResult.LOSS)
                        .getTotalElements());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 1, 1).getNumberOfElements());
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals(225, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
    }

    @Test
    void invalidScoresAndUnstartedResultAreRejected() {
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        service.start(match.getId());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        1, 1, List.of(a.getId()), List.of(b.getId())),
                                recorder.getUsername()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        -1, 0, List.of(a.getId()), List.of(b.getId())),
                                recorder.getUsername()));
        assertThrows(ConflictException.class, () -> service.start(match.getId()));
    }

    @Test
    void outsidersAndDuplicatePlayersAreRejected() {
        service.start(match.getId());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        11, 7, List.of(recorder.getId()), List.of(b.getId())),
                                recorder.getUsername()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        11, 7, List.of(a.getId(), a.getId()), List.of(b.getId())),
                                recorder.getUsername()));
        assertNull(matches.findById(match.getId()).orElseThrow().getResultEnteredAt());
    }

    @Test
    void lateFailureRollsBackWinnerProgressionAndAllRatings() {
        seedRank(a, 200);
        seedRank(b, 420);
        service.start(match.getId());

        tx(
                () -> {
                    MatchParticipant p = new MatchParticipant();
                    p.setMatchId(match.getId());
                    p.setTournamentTeamId(teamB.getId());
                    p.setUser(em.getReference(User.class, b.getId()));
                    p.setResult(MatchResult.LOSS);
                    save(p);
                    return null;
                });
        assertThrows(
                IllegalStateException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertNull(tx(() -> matches.findById(next.getId()).orElseThrow().getTeam1TournamentTeam()));
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
        assertEquals(0, ranks.getRank(b.getId(), sport.getId()).rankedMatches());
        assertEquals(200, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(420, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertNull(matches.findById(match.getId()).orElseThrow().getRatingProcessedAt());
    }

    @Test
    void unrankedTournamentAdvancesWithoutRankOrHistory() {
        tx(
                () -> {
                    em.find(Tournament.class, tournament.getId()).setRanked(false);
                    return null;
                });
        service.start(match.getId());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertNull(done.ratingProcessedAt());
        assertEquals("COMPLETED", done.status());
        assertThrows(
                ResourceNotFoundException.class, () -> ranks.getRank(a.getId(), sport.getId()));
        assertTrue(rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId()).isEmpty());
        assertTrue(rankRows.findByUser_IdAndSport_Id(b.getId(), sport.getId()).isEmpty());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
    }

    @Test
    void occupiedBracketSlotRejectsWholeResult() {
        tx(
                () -> {
                    em.find(Match.class, next.getId())
                            .setTeam1TournamentTeam(
                                    em.getReference(TournamentTeam.class, teamB.getId()));
                    return null;
                });
        service.start(match.getId());
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertThrows(
                ResourceNotFoundException.class, () -> ranks.getRank(a.getId(), sport.getId()));
        assertTrue(rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId()).isEmpty());
        assertTrue(rankRows.findByUser_IdAndSport_Id(b.getId(), sport.getId()).isEmpty());
    }

    @Test
    void permissionsProtectServiceEvenWithoutController() {
        auth("VIEW_MATCHES");
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> service.start(match.getId()));
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () ->
                        service.create(
                                new MatchCreationRequest(
                                        tournament.getId(), roundId, 2, null, null, null, null)));
    }

    @Test
    void leaderboardIsScopedStableAndBounded() {
        seedRank(a, 100);
        seedRank(b, 200);
        var board = ranks.leaderboard(sport.getId(), -1, 1);
        assertEquals(b.getId(), board.getContent().getFirst().userId());
        assertEquals(2, board.getTotalElements());
        assertEquals(
                a.getId(), ranks.leaderboard(sport.getId(), 1, 1).getContent().getFirst().userId());
        assertEquals(0, ranks.leaderboard(secondSport.getId(), 0, 20).getTotalElements());
        assertEquals(100, ranks.leaderboard(sport.getId(), 0, 1000).getSize());
        assertThrows(
                ResourceNotFoundException.class,
                () -> ranks.getMyRank(a.getUsername(), secondSport.getId()));
        assertTrue(rankRows.findByUser_IdAndSport_Id(a.getId(), secondSport.getId()).isEmpty());
    }

    @Test
    void parallelConfirmationProcessesOnce() throws Exception {
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        Callable<Boolean> call =
                () -> {
                    auth("MANAGE_MATCHES");
                    gate.await();
                    try {
                        service.complete(match.getId(), result(), recorder.getUsername());
                        return true;
                    } catch (ConflictException ex) {
                        return false;
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                };
        try {
            var f = pool.submit(call);
            var g = pool.submit(call);
            gate.countDown();
            assertNotEquals(f.get(10, TimeUnit.SECONDS), g.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }

    @Test
    void creationAndMissingSchedulingDependencyPreserveMatch() {
        var created =
                service.create(
                        new MatchCreationRequest(
                                tournament.getId(),
                                roundId,
                                2,
                                teamA.getId(),
                                teamB.getId(),
                                next.getId(),
                                "TEAM2"));
        assertEquals("CREATED", created.status());
        assertEquals(2, created.matchNumber());
        assertNull(created.courtId());
        assertThrows(
                ConflictException.class,
                () ->
                        service.schedule(
                                created.id(),
                                new MatchScheduleRequest(
                                        courtId,
                                        LocalDateTime.now(),
                                        LocalDateTime.now().plusMinutes(15))));
        assertEquals("CREATED", matches.findById(created.id()).orElseThrow().getStatus());
    }

    @Test
    void floorUsesActualDeltaAndDoesNotCreateNegativeRating() {
        service.start(match.getId());
        service.complete(match.getId(), result(), recorder.getUsername());
        var loss = history.getMyMatchHistory(b.getUsername(), 0, 10).getContent().getFirst();
        assertEquals(0, loss.getRatingAfter());
        assertEquals(0, loss.getRatingChange());
    }

    @Test
    void optedInSeasonResultUsesSignedEloWithoutChangingLegacyFloor() {
        seedRank(a, 0);
        seedRank(b, 0);
        var coordinator = mock(com.sporthubrank.persistence.JpaMatchSeasonCoordinator.class);

        when(coordinator.isSeasonBound(match.getId())).thenReturn(true);
        when(coordinator.execute(anyLong(), anyCollection(), anyBoolean(), any()))
                .thenAnswer(
                        call ->
                                tx(
                                        () -> {
                                            Map<Long, UserSportRank> current = new TreeMap<>();
                                            if ((boolean) call.getArgument(2))
                                                for (Long user : List.of(a.getId(), b.getId()))
                                                    current.put(
                                                            user,
                                                            rankRows.findByUser_IdAndSport_Id(
                                                                            user, sport.getId())
                                                                    .orElseThrow());
                                            java.util.function.BiFunction<
                                                            Map<Long, UserSportRank>,
                                                            Instant,
                                                            java.util.function.Supplier<Object>>
                                                    work = call.getArgument(3);
                                            return work.apply(current, Instant.now()).get();
                                        }));
        @SuppressWarnings("unchecked")
        var policy =
                (org.springframework.beans.factory.ObjectProvider<MatchSchedulePolicy>)
                        mock(org.springframework.beans.factory.ObjectProvider.class);
        var writer =
                new MatchLifecycleService(matches, users, ranks, elo, history, rosters, em, policy);
        writer.configureSeasonCoordinator(coordinator);
        writer.start(match.getId());
        writer.complete(match.getId(), result(), recorder.getUsername());
        assertEquals(16, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(-16, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        var loss = history.getMyMatchHistory(b.getUsername(), 0, 10).getContent().getFirst();
        assertEquals(-16, loss.getRatingAfter());
        assertEquals(-16, loss.getRatingChange());
        assertThrows(
                ConflictException.class,
                () -> writer.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals(1, ranks.getRank(b.getId(), sport.getId()).rankedMatches());
    }

    @Test
    void adminSearchFiltersStatusRoleSortAndPagination() {
        tx(
                () -> {
                    Role role = new Role();
                    role.setName("role-" + UUID.randomUUID().toString().substring(0, 20));
                    save(role);
                    UserRole ur = new UserRole();
                    ur.setId(new UserRoleId(a.getId(), role.getId()));
                    ur.setRole(role);
                    ur.setUser(em.getReference(User.class, a.getId()));
                    save(ur);
                    assertEquals(
                            a.getId(),
                            userService
                                    .getUsers(
                                            a.getUsername(),
                                            0,
                                            1,
                                            UserStatus.ACTIVE,
                                            role.getName(),
                                            "username",
                                            "asc")
                                    .getContent()
                                    .getFirst()
                                    .getId());
                    assertEquals(
                            0,
                            userService
                                    .getUsers(
                                            a.getUsername(),
                                            0,
                                            1,
                                            UserStatus.INACTIVE,
                                            null,
                                            "id",
                                            "desc")
                                    .getTotalElements());
                    return null;
                });
        assertEquals(
                100, userService.getUsers(null, -1, 1000, null, null, "email", "asc").getSize());
        assertThrows(
                IllegalArgumentException.class,
                () -> userService.getUsers(null, 0, 10, null, null, "passwordHash", "asc"));
    }

    @Test
    void twoFeedersAdvanceIntoDifferentSlotsWithoutLostUpdates() throws Exception {
        Long secondId =
                tx(
                        () -> {
                            Match other = new Match();
                            other.setTournament(
                                    em.getReference(Tournament.class, tournament.getId()));
                            other.setRound(em.getReference(TournamentRound.class, roundId));
                            other.setMatchNumber(2);
                            other.setTeam1TournamentTeam(
                                    em.getReference(TournamentTeam.class, teamA.getId()));
                            other.setTeam2TournamentTeam(
                                    em.getReference(TournamentTeam.class, teamB.getId()));
                            other.setStatus("IN_PROGRESS");
                            other.setNextMatch(em.getReference(Match.class, next.getId()));
                            other.setNextMatchSlot("TEAM2");
                            save(other);
                            return other.getId();
                        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        try {
            var first =
                    pool.submit(
                            () -> {
                                auth("MANAGE_MATCHES");
                                gate.await();
                                try {
                                    return service.complete(
                                            match.getId(), result(), recorder.getUsername());
                                } finally {
                                    SecurityContextHolder.clearContext();
                                }
                            });
            var second =
                    pool.submit(
                            () -> {
                                auth("MANAGE_MATCHES");
                                gate.await();
                                try {
                                    return service.complete(
                                            secondId,
                                            new MatchResultRequest(
                                                    7, 11, List.of(a.getId()), List.of(b.getId())),
                                            recorder.getUsername());
                                } finally {
                                    SecurityContextHolder.clearContext();
                                }
                            });
            gate.countDown();
            assertEquals("COMPLETED", first.get(10, TimeUnit.SECONDS).status());
            assertEquals("COMPLETED", second.get(10, TimeUnit.SECONDS).status());
        } finally {
            pool.shutdownNow();
        }
        tx(
                () -> {
                    Match target = em.find(Match.class, next.getId());
                    assertEquals(teamA.getId(), target.getTeam1TournamentTeam().getId());
                    assertEquals(teamB.getId(), target.getTeam2TournamentTeam().getId());
                    return null;
                });
        assertEquals(2, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
    }

    @Test
    void adminLifecycleReturnsFreshRolesAndPersistsChanges() {
        String first = "r" + UUID.randomUUID().toString().substring(0, 20),
                second = "r" + UUID.randomUUID().toString().substring(0, 20);
        tx(
                () -> {
                    for (String name : List.of(first, second)) {
                        Role role = new Role();
                        role.setName(name);
                        save(role);
                    }
                    return null;
                });
        when(encoder.encode("Password123!")).thenReturn("hashed-password");
        var create = new CreateAdminUserRequest();
        create.setUsername("new" + UUID.randomUUID().toString().replace("-", ""));
        create.setEmail(create.getUsername() + "@test.invalid");
        create.setPassword("Password123!");
        create.setFullName("New User");
        create.setRoles(Set.of(first));
        var created = userService.createUser(create);
        verify(rankInitialization).prepare();
        verify(rankScope).initialize(argThat(u -> u.getId().equals(created.getId())));
        assertEquals(List.of(first), created.getRoles());
        var roles = new UpdateUserRolesRequest();
        roles.setRoles(Set.of(first, second));
        assertEquals(2, userService.updateRoles(created.getId(), roles).getRoles().size());
        roles.setRoles(Set.of(second));
        assertEquals(List.of(second), userService.updateRoles(created.getId(), roles).getRoles());
        assertEquals(List.of(second), userService.getUserById(created.getId()).getRoles());
        var update = new UpdateAdminUserRequest();
        update.setFullName("Updated Name");
        assertEquals("Updated Name", userService.updateUser(created.getId(), update).getFullName());
        userService.deactivateUser(created.getId());
        assertEquals(UserStatus.INACTIVE, userService.getUserById(created.getId()).getStatus());
    }

    @Test
    void replacingPermissionsPreservesExistingCompositeKeys() {
        Long roleId =
                tx(
                        () -> {
                            for (String code : List.of("VIEW_USERS", "VIEW_MATCHES")) {
                                Permission p = new Permission();
                                p.setCode(code);
                                save(p);
                            }
                            Role r = new Role();
                            r.setName("r" + UUID.randomUUID().toString().substring(0, 20));
                            save(r);
                            return r.getId();
                        });
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of("VIEW_USERS", "VIEW_MATCHES"));
        assertEquals(
                2, accessControl.updateRolePermissions(roleId, request).getPermissions().size());
        assertEquals(
                2, accessControl.updateRolePermissions(roleId, request).getPermissions().size());
        request.setPermissionCodes(List.of("VIEW_MATCHES"));
        assertEquals(
                List.of("VIEW_MATCHES"),
                accessControl.updateRolePermissions(roleId, request).getPermissions());
    }

    @Test
    void rankLockRefreshesAnEntityReadBeforeAnotherTransactionCommitted() throws Exception {
        seedRank(a, 200);
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx(
                    () -> {
                        var stale =
                                rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId())
                                        .orElseThrow();
                        assertEquals(200, stale.getRatingPoints());
                        try {
                            pool.submit(
                                            () ->
                                                    tx(
                                                            () -> {
                                                                var updated =
                                                                        ranks.lockOrCreate(
                                                                                a.getId(),
                                                                                sport.getId());
                                                                updated.setRatingPoints(225);
                                                                updated.setRankedMatches(1);
                                                                updated.setWins(1);
                                                                return null;
                                                            }))
                                    .get(10, TimeUnit.SECONDS);
                        } catch (Exception ex) {
                            throw new RuntimeException(ex);
                        }
                        var locked = ranks.lockOrCreate(a.getId(), sport.getId());
                        assertEquals(225, locked.getRatingPoints());
                        assertEquals(1, locked.getRankedMatches());
                        return null;
                    });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void separateFinalMatchesWithSharedPlayersUseLatestRatingAndHistory() throws Exception {
        seedRank(a, 200);
        seedRank(b, 420);
        Long secondId =
                tx(
                        () -> {
                            var first = em.find(Match.class, match.getId());
                            first.setNextMatch(null);
                            first.setNextMatchSlot(null);
                            Match other = new Match();
                            other.setTournament(first.getTournament());
                            other.setRound(first.getRound());
                            other.setMatchNumber(2);
                            other.setTeam1TournamentTeam(first.getTeam1TournamentTeam());
                            other.setTeam2TournamentTeam(first.getTeam2TournamentTeam());
                            other.setStatus("IN_PROGRESS");
                            save(other);
                            return other.getId();
                        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        try {
            var calls = new ArrayList<Future<String>>();
            for (Long id : List.of(match.getId(), secondId))
                calls.add(
                        pool.submit(
                                () -> {
                                    auth("MANAGE_MATCHES");
                                    gate.await();
                                    try {
                                        return service.complete(
                                                        id, result(), recorder.getUsername())
                                                .status();
                                    } finally {
                                        SecurityContextHolder.clearContext();
                                    }
                                }));
            gate.countDown();
            for (var call : calls) assertEquals("COMPLETED", call.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(248, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(372, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertEquals(2, ranks.getRank(a.getId(), sport.getId()).wins());
        var entries = history.getMyMatchHistory(a.getUsername(), 0, 10).getContent();
        assertEquals(
                List.of(200, 225),
                entries.stream().map(e -> e.getRatingBefore()).sorted().toList());
        assertEquals(
                List.of(225, 248), entries.stream().map(e -> e.getRatingAfter()).sorted().toList());
    }

    @Test
    void concurrentFirstRankCreationUsesOneRow() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        Callable<Integer> call =
                () -> {
                    gate.await();
                    return ranks.getOrCreateRank(a.getId(), sport.getId()).ratingPoints();
                };
        try {
            var first = pool.submit(call);
            var second = pool.submit(call);
            gate.countDown();
            assertEquals(0, first.get(10, TimeUnit.SECONDS));
            assertEquals(0, second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ranks.leaderboard(sport.getId(), 0, 20).getTotalElements());
    }

    @Test
    void rankCreatedAfterAnEarlierEmptySnapshotIsFoundByLockingRead() throws Exception {
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx(
                    () -> {
                        assertTrue(
                                rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId())
                                        .isEmpty());
                        try {
                            pool.submit(() -> ranks.getOrCreateRank(a.getId(), sport.getId()))
                                    .get(10, TimeUnit.SECONDS);
                        } catch (Exception ex) {
                            throw new RuntimeException(ex);
                        }
                        assertNotNull(ranks.lockOrCreate(a.getId(), sport.getId()).getId());
                        return null;
                    });
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ranks.leaderboard(sport.getId(), 0, 20).getTotalElements());
    }

    @Test
    void finalResultWithoutNextMatchIsRecordedOnce() {
        tx(
                () -> {
                    var m = em.find(Match.class, match.getId());
                    m.setNextMatch(null);
                    m.setNextMatchSlot(null);
                    return null;
                });
        service.start(match.getId());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertNull(done.nextMatchId());
        assertEquals(teamA.getId(), done.winnerTournamentTeamId());
        assertNotNull(done.ratingProcessedAt());
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
    }

    @Test
    void invalidBracketOrStartedTargetCannotPartiallyCompleteResult() {
        service.start(match.getId());
        for (String state : List.of("IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            tx(
                    () -> {
                        em.find(Match.class, next.getId()).setStatus(state);
                        return null;
                    });
            assertThrows(
                    ConflictException.class,
                    () -> service.complete(match.getId(), result(), recorder.getUsername()));
        }
        tx(
                () -> {
                    em.find(Match.class, next.getId()).setStatus("CREATED");
                    em.find(Match.class, match.getId()).setNextMatchSlot("INVALID");
                    return null;
                });
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(
                () -> {
                    var m = em.find(Match.class, match.getId());
                    m.setNextMatchSlot("TEAM1");
                    m.setNextMatch(m);
                    return null;
                });
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertNull(matches.findById(match.getId()).orElseThrow().getResultEnteredAt());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }

    @Test
    void processingMarkersBlockResultsEvenWithInProgressStatus() {
        service.start(match.getId());
        tx(
                () -> {
                    em.find(Match.class, match.getId()).setRatingProcessedAt(LocalDateTime.now());
                    return null;
                });
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(
                () -> {
                    var m = em.find(Match.class, match.getId());
                    m.setRatingProcessedAt(null);
                    m.setResultEnteredAt(LocalDateTime.now());
                    return null;
                });
        assertThrows(
                ConflictException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }

    @Test
    void crossTeamPlayerAndUnchangedActualPlayerLimitsAreEnforced() {
        service.start(match.getId());
        when(rosters.rosterUserIds(teamB.getId())).thenReturn(List.of(a.getId(), b.getId()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        11, 7, List.of(a.getId()), List.of(a.getId())),
                                recorder.getUsername()));
        tx(
                () -> {
                    em.find(Tournament.class, tournament.getId()).setMinPlayersPerTeam(2);
                    return null;
                });
        assertThrows(
                IllegalArgumentException.class,
                () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(
                () -> {
                    em.find(Tournament.class, tournament.getId()).setMinPlayersPerTeam(1);
                    return null;
                });
        when(rosters.rosterUserIds(teamA.getId()))
                .thenReturn(List.of(a.getId(), substitute.getId(), recorder.getId()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.complete(
                                match.getId(),
                                new MatchResultRequest(
                                        11,
                                        7,
                                        List.of(a.getId(), substitute.getId(), recorder.getId()),
                                        List.of(b.getId())),
                                recorder.getUsername()));
        assertThrows(
                ResourceNotFoundException.class, () -> ranks.getRank(a.getId(), sport.getId()));
        assertTrue(rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId()).isEmpty());
        assertTrue(rankRows.findByUser_IdAndSport_Id(b.getId(), sport.getId()).isEmpty());
    }

    @Test
    void configuredDatabaseAndIsolationAreActuallyUsed() throws Exception {
        try (var connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            assertEquals(System.getProperty("audit.expectedDatabase", "H2"), product);
            if ("MySQL".equals(product))
                assertEquals(
                        java.sql.Connection.TRANSACTION_REPEATABLE_READ,
                        connection.getTransactionIsolation());
            System.out.println(
                    "AUDIT_DATABASE="
                            + product
                            + " ISOLATION="
                            + connection.getTransactionIsolation());
        }
    }

    @Test
    void twoFeedersRacingForOneSlotCannotCommitTwoResults() throws Exception {
        Long secondId =
                tx(
                        () -> {
                            var first = em.find(Match.class, match.getId());
                            Match other = new Match();
                            other.setTournament(first.getTournament());
                            other.setRound(first.getRound());
                            other.setMatchNumber(2);
                            other.setTeam1TournamentTeam(first.getTeam1TournamentTeam());
                            other.setTeam2TournamentTeam(first.getTeam2TournamentTeam());
                            other.setNextMatch(first.getNextMatch());
                            other.setNextMatchSlot("TEAM1");
                            other.setStatus("IN_PROGRESS");
                            save(other);
                            return other.getId();
                        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        try {
            var calls = new ArrayList<Future<Boolean>>();
            for (Long id : List.of(match.getId(), secondId))
                calls.add(
                        pool.submit(
                                () -> {
                                    auth("MANAGE_MATCHES");
                                    gate.await();
                                    try {
                                        service.complete(id, result(), recorder.getUsername());
                                        return true;
                                    } catch (ConflictException ex) {
                                        return false;
                                    } finally {
                                        SecurityContextHolder.clearContext();
                                    }
                                }));
            gate.countDown();
            assertNotEquals(
                    calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
        assertEquals(
                teamA.getId(),
                tx(() -> em.find(Match.class, next.getId()).getTeam1TournamentTeam().getId()));
        for (Long id : List.of(match.getId(), secondId)) {
            var m = matches.findById(id).orElseThrow();
            if ("IN_PROGRESS".equals(m.getStatus())) {
                assertNull(m.getResultEnteredAt());
                assertNull(m.getRatingProcessedAt());
            }
        }
    }
}
