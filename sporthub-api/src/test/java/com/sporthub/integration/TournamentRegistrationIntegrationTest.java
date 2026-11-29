package com.sporthub.integration;

import com.sporthub.dto.request.RegisterTournamentRequest;
import com.sporthub.dto.request.ReviewRegistrationRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.TeamMemberRole;
import com.sporthub.exception.ConflictException;
import com.sporthub.registration.*;
import com.sporthub.repository.TournamentTeamRepository;
import com.sporthub.security.JwtService;
import com.sporthub.service.TournamentRegistrationService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:registration_only;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000"
})
class TournamentRegistrationIntegrationTest {
    @Autowired TournamentRegistrationService service;
    @Autowired EntityManager manager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired TestRestTemplate http;
    @Autowired JwtService jwt;
    @Autowired UserDetailsService userDetails;
    @SpyBean TournamentTeamRepository registrations;
    @MockBean TournamentRegistrationPolicy policy;
    @MockBean RankSnapshotProvider ranks;
    TransactionTemplate transaction;
    Fixture fixture;
    record Fixture(Long tournamentId, Long teamId, Long alternateTeamId, Long captainId,
                   Long playerId, Long outsiderId, String captainName, String playerName, String outsiderName) { }

    @BeforeEach
    void setup() {
        transaction = new TransactionTemplate(transactionManager);
        fixture = transaction.execute(status -> createFixture());
        authenticate(fixture.captainName());
        when(policy.rulesFor(any())).thenAnswer(invocation -> {
            Tournament tournament = invocation.getArgument(0);
            return new TournamentRegistrationPolicy.Rules(tournament.getId(), tournament.getSport().getId(), 2, 3, "test-policy-v1");
        });
        when(policy.mayReview(any(), anyLong())).thenAnswer(invocation -> {
            Tournament tournament = invocation.getArgument(0);
            return tournament.getCreatedBy().getId().equals(invocation.getArgument(1));
        });
        when(ranks.snapshot(anyLong(), anyList())).thenAnswer(invocation -> {
            List<Long> users = invocation.getArgument(1);
            return users.stream().map(id -> new RankSnapshotProvider.MemberRank(id, 1200, "R1", "rank-v1",
                    Instant.parse("2026-11-17T00:00:00Z"))).toList();
        });
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void lockedSnapshotsSurviveMembershipNameAndRankChanges() {
        RegistrationResponse initial = service.register(fixture.tournamentId(), request(fixture.teamId()));
        transaction.executeWithoutResult(status -> {
            manager.find(Team.class, fixture.teamId()).setName("Changed team name");
            manager.find(User.class, fixture.playerId()).setUsername("changed-" + UUID.randomUUID().toString().substring(0, 8));
            manager.createQuery("delete from TeamMember member where member.team.id = :team and member.user.id = :user")
                    .setParameter("team", fixture.teamId()).setParameter("user", fixture.playerId()).executeUpdate();
        });
        when(ranks.snapshot(anyLong(), anyList())).thenThrow(new AssertionError("Live ranks must not be read after submission"));
        RegistrationResponse persisted = service.mine().getFirst();
        assertEquals(initial.teamName(), persisted.teamName());
        assertEquals(initial.roster(), persisted.roster());
        assertEquals(initial.rosterLockedAt(), persisted.rosterLockedAt());
        assertEquals("APPROVED", service.decide(fixture.tournamentId(), initial.id(), decision(ReviewRegistrationRequest.Decision.APPROVED)).status());
        assertEquals(initial.roster(), service.approvedForTournament(fixture.tournamentId()).getFirst().roster());
        verify(ranks, times(1)).snapshot(anyLong(), anyList());
    }

    @Test
    void duplicateChildFailureRollsBackParentAndPreviouslyInsertedChild() {
        doAnswer(invocation -> {
            TournamentTeam registration = invocation.getArgument(0);
            registration.getRoster().get(1).setUser(registration.getRoster().getFirst().getUser());
            return new SimpleJpaRepository<TournamentTeam, Long>(TournamentTeam.class, manager).saveAndFlush(registration);
        }).when(registrations).saveAndFlush(any());
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.register(fixture.tournamentId(), request(fixture.teamId())));
        assertTrue(failure.toString().toUpperCase(Locale.ROOT).contains("UK_TOURNAMENT_ROSTER_USER"));
        assertEquals(0L, registrations.countByTournament_IdAndRegistrationStatus(fixture.tournamentId(), "PENDING"));
        long children = transaction.execute(status -> manager.createQuery(
                "select count(member) from TournamentTeamMember member where member.registration.tournament.id = :id", Long.class)
                .setParameter("id", fixture.tournamentId()).getSingleResult());
        assertEquals(0L, children);
    }

    @Test
    void competingSubmissionsCreateExactlyOneRegistration() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<String> submit = () -> {
                authenticate(fixture.captainName());
                try {
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    service.register(fixture.tournamentId(), request(fixture.teamId()));
                    return "CREATED";
                } catch (ConflictException conflict) {
                    return "CONFLICT";
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Future<String> first = pool.submit(submit);
            Future<String> second = pool.submit(submit);
            start.countDown();
            assertEquals(Set.of("CREATED", "CONFLICT"), Set.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)));
        }
        assertEquals(1L, registrations.countByTournament_IdAndRegistrationStatus(fixture.tournamentId(), "PENDING"));
    }

    @Test
    void approvedFeedExcludesPendingRejectedAndUnsnapshottedLegacyRows() {
        RegistrationResponse first = service.register(fixture.tournamentId(), request(fixture.teamId()));
        RegistrationResponse second = service.register(fixture.tournamentId(), request(fixture.alternateTeamId()));
        verify(policy).validateSubmission(any(), anyList(), eq(new TournamentRegistrationPolicy.Counts(0, 0)));
        verify(policy).validateSubmission(any(), anyList(), eq(new TournamentRegistrationPolicy.Counts(1, 0)));
        assertTrue(service.approvedForTournament(fixture.tournamentId()).isEmpty());
        service.decide(fixture.tournamentId(), first.id(), decision(ReviewRegistrationRequest.Decision.APPROVED));
        verify(policy).validateApproval(any(), any(), eq(new TournamentRegistrationPolicy.Counts(2, 0)));
        service.decide(fixture.tournamentId(), second.id(), decision(ReviewRegistrationRequest.Decision.REJECTED));
        transaction.executeWithoutResult(status -> {
            TournamentTeam legacy = new TournamentTeam();
            legacy.setTournament(manager.find(Tournament.class, fixture.tournamentId()));
            legacy.setTeam(team("legacy-" + UUID.randomUUID(), manager.find(User.class, fixture.captainId()),
                    manager.find(Team.class, fixture.teamId()).getSport()));
            legacy.setRegistrationStatus("APPROVED");
            manager.persist(legacy);
        });
        assertEquals(List.of(first.id()), service.approvedForTournament(fixture.tournamentId()).stream().map(RegistrationResponse::id).toList());
        assertEquals(3, service.reviewQueue(fixture.tournamentId()).size());
    }

    @Test
    void failureAfterDecisionFlushRollsBackStatusAndReviewMetadata() {
        RegistrationResponse initial = service.register(fixture.tournamentId(), request(fixture.teamId()));
        doAnswer(invocation -> {
            new SimpleJpaRepository<TournamentTeam, Long>(TournamentTeam.class, manager).saveAndFlush(invocation.getArgument(0));
            throw new IllegalStateException("Injected test failure after flush");
        }).when(registrations).saveAndFlush(any());
        assertThrows(IllegalStateException.class, () -> service.decide(fixture.tournamentId(), initial.id(), decision(ReviewRegistrationRequest.Decision.APPROVED)));
        RegistrationResponse after = service.mine().getFirst();
        assertEquals("PENDING", after.status());
        assertNull(after.reviewedAt());
        assertNull(after.reviewedBy());
        assertEquals(initial.roster(), after.roster());
    }

    @Test
    void snapshotColumnsCannotBeOverwrittenThroughJpaUpdates() {
        RegistrationResponse initial = service.register(fixture.tournamentId(), request(fixture.teamId()));
        transaction.executeWithoutResult(status -> {
            TournamentTeam managed = manager.find(TournamentTeam.class, initial.id());
            managed.setTeamNameSnapshot("Overwritten");
            managed.setRegistrationPolicyVersion("wrong");
            managed.getRoster().getFirst().setRatingPointsSnapshot(9999);
            managed.getRoster().getFirst().setRankVersionSnapshot("wrong");
        });
        RegistrationResponse persisted = service.mine().getFirst();
        assertEquals(initial.teamName(), persisted.teamName());
        assertEquals(initial.policyVersion(), persisted.policyVersion());
        assertEquals(initial.roster(), persisted.roster());
    }

    @Test
    void httpEnforcesJwtPermissionCaptainOwnershipAndReviewScope() {
        String path = "/api/tournament-registrations/tournaments/" + fixture.tournamentId();
        assertEquals(HttpStatus.UNAUTHORIZED, http.postForEntity(path, request(fixture.teamId()), String.class).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(path, HttpMethod.POST,
                entity(fixture.playerName(), request(fixture.teamId())), String.class).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(path, HttpMethod.POST,
                entity(fixture.outsiderName(), request(fixture.teamId())), String.class).getStatusCode());
        ResponseEntity<RegistrationResponse> created = http.exchange(path, HttpMethod.POST,
                entity(fixture.captainName(), request(fixture.teamId())), RegistrationResponse.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertNotNull(created.getBody());
        assertEquals("PENDING", created.getBody().status());
        assertEquals(HttpStatus.CONFLICT, http.exchange(path, HttpMethod.POST,
                entity(fixture.captainName(), request(fixture.teamId())), String.class).getStatusCode());
        String decisionPath = path + "/" + created.getBody().id() + "/decision";
        assertEquals(HttpStatus.FORBIDDEN, http.exchange(decisionPath, HttpMethod.PUT,
                entity(fixture.outsiderName(), decision(ReviewRegistrationRequest.Decision.APPROVED)), String.class).getStatusCode());
        assertEquals(HttpStatus.OK, http.exchange(decisionPath, HttpMethod.PUT,
                entity(fixture.captainName(), decision(ReviewRegistrationRequest.Decision.APPROVED)), String.class).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, http.exchange(decisionPath, HttpMethod.PUT,
                entity(fixture.captainName(), decision(ReviewRegistrationRequest.Decision.REJECTED)), String.class).getStatusCode());
    }

    @Test
    void httpIncompleteRankReturns503AndCreatesNothing() {
        when(ranks.snapshot(anyLong(), anyList())).thenReturn(List.of());
        ResponseEntity<String> failure = http.exchange("/api/tournament-registrations/tournaments/" + fixture.tournamentId(),
                HttpMethod.POST, entity(fixture.captainName(), request(fixture.teamId())), String.class);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        assertNotNull(failure.getBody());
        assertTrue(failure.getBody().contains("RankSnapshotProvider"));
        assertTrue(service.mine().isEmpty());
    }

    @Test
    void httpMissingTournamentRulesReturns503InsteadOfInventingPolicy() {
        doReturn(null).when(policy).rulesFor(any());
        ResponseEntity<String> failure = http.exchange("/api/tournament-registrations/tournaments/" + fixture.tournamentId() + "/options",
                HttpMethod.GET, entity(fixture.captainName(), null), String.class);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        assertNotNull(failure.getBody());
        assertTrue(failure.getBody().contains("TournamentRegistrationPolicy"));
        assertTrue(service.mine().isEmpty());
    }

    private RegisterTournamentRequest request(Long teamId) {
        return new RegisterTournamentRequest(teamId, List.of(fixture.captainId(), fixture.playerId()));
    }

    private ReviewRegistrationRequest decision(ReviewRegistrationRequest.Decision status) {
        return new ReviewRegistrationRequest(status, "test decision");
    }

    private void authenticate(String username) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(username, "test", List.of()));
    }

    private HttpEntity<Object> entity(String username, Object body) {
        var details = userDetails.loadUserByUsername(username);
        User user = transaction.execute(status -> manager.createQuery("select user from User user where user.username = :name", User.class)
                .setParameter("name", username).getSingleResult());
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt.generateToken(details, user.getId(), user.getEmail()));
        return new HttpEntity<>(body, headers);
    }

    private Fixture createFixture() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User captain = user("reg-captain-" + suffix, true);
        User player = user("reg-player-" + suffix, false);
        User outsider = user("reg-other-" + suffix, true);
        Sport sport = new Sport(); sport.setName("Registration sport " + suffix); sport.setDefaultMatchDurationMinutes(60); manager.persist(sport);
        Team team = team("Registration team " + suffix, captain, sport);
        Team alternate = team("Alternate team " + suffix, captain, sport);
        for (Team current : List.of(team, alternate)) {
            member(current, captain, TeamMemberRole.CAPTAIN);
            member(current, player, TeamMemberRole.MEMBER);
        }
        Tournament tournament = new Tournament(); tournament.setSport(sport); tournament.setCreatedBy(captain);
        tournament.setName("Registration cup " + suffix); tournament.setStartDate(LocalDate.now().plusDays(10));
        tournament.setEndDate(LocalDate.now().plusDays(11)); manager.persist(tournament);
        manager.flush();
        return new Fixture(tournament.getId(), team.getId(), alternate.getId(), captain.getId(), player.getId(), outsider.getId(),
                captain.getUsername(), player.getUsername(), outsider.getUsername());
    }

    private Team team(String name, User owner, Sport sport) {
        Team team = new Team(); team.setName(name); team.setOwnerUser(owner); team.setSport(sport); manager.persist(team); return team;
    }

    private void member(Team team, User user, TeamMemberRole role) {
        TeamMember member = new TeamMember(); member.setTeam(team); member.setUser(user); member.setRole(role); manager.persist(member);
    }

    private User user(String username, boolean permissions) {
        User user = new User(); user.setUsername(username); user.setEmail(username + "@example.invalid"); user.setPasswordHash("unused-test-hash"); manager.persist(user);
        if (permissions) {
            Role role = new Role(); role.setName("REG_" + UUID.randomUUID().toString().substring(0, 8)); manager.persist(role);
            for (String code : List.of("REGISTER_TOURNAMENT", "MANAGE_TOURNAMENTS")) {
                Permission permission = manager.createQuery("select permission from Permission permission where permission.code = :code", Permission.class)
                        .setParameter("code", code).getResultStream().findFirst().orElseGet(() -> {
                            Permission created = new Permission(); created.setCode(code); manager.persist(created); return created;
                        });
                RolePermission link = new RolePermission(); link.setRole(role); link.setPermission(permission);
                link.setId(new RolePermissionId(role.getId(), permission.getId())); manager.persist(link);
            }
            UserRole link = new UserRole(); link.setUser(user); link.setRole(role); link.setId(new UserRoleId(user.getId(), role.getId())); manager.persist(link);
        }
        return user;
    }
}
