package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.config.WorkflowRuntimeReady;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.UserRepository;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class SeasonRankReadServiceTest {
    EntityManager em = mock(EntityManager.class);
    MatchLifecycleService matches = mock(MatchLifecycleService.class);
    UserRepository users = mock(UserRepository.class);
    ObjectProvider<WorkflowRuntimeReady> provider = mock(ObjectProvider.class);
    WorkflowRuntimeReady ready = mock(WorkflowRuntimeReady.class);
    SeasonRankReadService service = new SeasonRankReadService(matches, provider, users);
    Map<Class<?>, List<?>> data = new HashMap<>();
    User user = new User();
    Sport sport = new Sport();
    RankSeasonEntity season;
    Instant start = Instant.parse("2026-12-01T00:00:00Z"), end = start.plusSeconds(3600);

    static <T> T fields(T object, Object... pairs) {
        for (int i = 0; i < pairs.length; i += 2)
            ReflectionTestUtils.setField(object, pairs[i].toString(), pairs[i + 1]);
        return object;
    }

    @BeforeEach
    void setup() {
        user.setId(7L);
        user.setUsername("player");
        sport.setId(2L);
        when(users.findByUsername("player")).thenReturn(Optional.of(user));
        when(matches.seasonPersistenceContext()).thenReturn(em);
        when(provider.getIfAvailable()).thenReturn(ready);
        when(em.find(Sport.class, 2L)).thenReturn(sport);
        when(em.find(User.class, 7L)).thenReturn(user);
        season =
                fields(
                        mockSeason(),
                        "id",
                        3L,
                        "sportId",
                        2L,
                        "seasonNumber",
                        1,
                        "name",
                        "Real season",
                        "status",
                        SeasonStatus.ACTIVE,
                        "version",
                        2,
                        "startAt",
                        start,
                        "endAt",
                        end,
                        "enrollmentActivatedAt",
                        start);
        data.put(RankSeasonEntity.class, List.of(season));
        var audit =
                RankSeasonLifecycleAuditEntity.from(
                        new RankSeasonLifecycleAuditEntity.Data(
                                3, 2, "UPCOMING", "ACTIVE", 1, 2, "MANUAL", 7L, start));
        data.put(RankSeasonLifecycleAuditEntity.class, List.of(audit));
        data.put(UserSeasonEnrollmentEntity.class, List.of());
        data.put(UserSportRank.class, List.of());
        when(em.createQuery(anyString(), any(Class.class)))
                .thenAnswer(
                        call -> {
                            Class<?> type = call.getArgument(1);
                            TypedQuery<?> q = mock(TypedQuery.class);
                            when(q.setParameter(anyString(), any())).thenReturn((TypedQuery) q);
                            when(q.getResultList())
                                    .thenAnswer(x -> data.getOrDefault(type, List.of()));
                            return q;
                        });
    }

    @Test
    void aggregateHistoryUsesAuthenticatedActorAndServerPagination() {
        var count = mock(TypedQuery.class);
        when(em.createQuery(startsWith("select count(s)"), eq(Long.class))).thenReturn(count);
        when(count.setParameter(anyString(), any())).thenReturn(count);
        when(count.getSingleResult()).thenReturn(0L);
        var rows = mock(TypedQuery.class);
        when(em.createQuery(
                        startsWith("select s from RankSeasonEntity s where (:sport"),
                        eq(RankSeasonEntity.class)))
                .thenReturn(rows);
        when(rows.setParameter(anyString(), any())).thenReturn(rows);
        when(rows.setFirstResult(anyInt())).thenReturn(rows);
        when(rows.setMaxResults(anyInt())).thenReturn(rows);
        when(rows.getResultList()).thenReturn(List.of());
        var result = service.history("player", null, null, 2, 10);
        assertEquals(0, result.total());
        assertTrue(result.items().isEmpty());
        assertEquals(2, result.page());
        verify(rows).setParameter("user", 7L);
        verify(count).setParameter("user", 7L);
        verify(rows).setFirstResult(20);
        verify(rows).setMaxResults(10);
        verify(em, never()).persist(any());
        verify(em, never()).flush();
    }

    @Test
    void aggregateHistoryRejectsBadPagingAndInactiveActor() {
        assertThrows(
                ResponseStatusException.class, () -> service.history("player", null, null, -1, 10));
        user.setStatus(UserStatus.INACTIVE);
        assertThrows(
                ResponseStatusException.class, () -> service.history("player", null, null, 0, 10));
    }

    private RankSeasonEntity mockSeason() {
        try {
            var c = RankSeasonEntity.class.getDeclaredConstructor();
            c.setAccessible(true);
            return c.newInstance();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    void enroll() {
        var rank = new UserSportRank();
        rank.setId(11L);
        rank.setUser(user);
        rank.setSport(sport);
        rank.setRatingPoints(16);
        rank.setRankTier(EloPolicy.tier(16));
        rank.setRankedMatches(1);
        rank.setWins(1);
        data.put(UserSportRank.class, List.of(rank));
        data.put(
                UserSeasonEnrollmentEntity.class,
                List.of(
                        UserSeasonEnrollmentEntity.from(
                                new Enrollment(
                                        3,
                                        2,
                                        7,
                                        11,
                                        2,
                                        0,
                                        "IRON",
                                        0,
                                        0,
                                        0,
                                        0,
                                        EnrollmentSource.NEW_RANK,
                                        start,
                                        start))));
    }

    @Test
    void realCatalogDoesNotDependOnMatches() {
        assertEquals(1, service.seasons("player", 2, null, 1, 20).total());
        assertEquals(
                3L,
                ((SeasonRankReadService.SeasonView) service.current("player", 2).get("season"))
                        .id());
        verify(ready, times(2)).requireUnit(em);
    }

    @Test
    void noSeasonIsEmptyNotRuntimeError() {
        data.put(RankSeasonEntity.class, List.of());
        assertTrue(service.seasons("player", 2, null, 1, 20).items().isEmpty());
        assertNull(service.current("player", 2).get("season"));
    }

    @Test
    void noEnrollmentIsExplicit() {
        assertEquals("NOT_ENROLLED", service.own("player", 2, 3).dataStatus());
    }

    @Test
    void currentUsesValidatedEnrollmentAndSeasonCounters() {
        enroll();
        var own = service.own("player", 2, 3);
        assertEquals("CURRENT", own.dataStatus());
        assertEquals(1, own.current().rankedMatches());
        assertEquals(16, own.current().ratingPoints());
        assertNull(own.finalResult());
        verify(em, never()).flush();
        verify(em, never()).persist(any());
    }

    @Test
    void enrolledZeroMatchesIsRealStandingAndCorruptBaselineFailsClosed() {
        enroll();
        var rank = (UserSportRank) data.get(UserSportRank.class).getFirst();
        rank.setRankedMatches(0);
        rank.setWins(0);
        assertEquals(0, service.own("player", 2, 3).current().rankedMatches());
        var e = (UserSeasonEnrollmentEntity) data.get(UserSeasonEnrollmentEntity.class).getFirst();
        fields(e, "sportId", 99L);
        assertThrows(ResponseStatusException.class, () -> service.own("player", 2, 3));
    }

    @Test
    void activationCorruptionAndWrongScopeReject() {
        data.put(RankSeasonLifecycleAuditEntity.class, List.of());
        assertThrows(ResponseStatusException.class, () -> service.own("player", 2, 3));
        assertThrows(ResponseStatusException.class, () -> service.own("player", 2, 99));
    }

    @Test
    void missingReadinessOrInactiveActorCannotRead() {
        when(provider.getIfAvailable()).thenReturn(null);
        assertEquals(
                503,
                assertThrows(
                                ResponseStatusException.class,
                                () -> service.seasons("player", 2, null, 1, 20))
                        .getStatusCode()
                        .value());
        user.setStatus(UserStatus.INACTIVE);
        assertEquals(
                403,
                assertThrows(ResponseStatusException.class, () -> service.current("player", 2))
                        .getStatusCode()
                        .value());
    }

    @Test
    void closedNeverFallsBackToLiveRank() {
        enroll();
        fields(season, "status", SeasonStatus.CLOSED, "version", 4, "closedAt", end);
        assertThrows(
                ResponseStatusException.class, () -> service.leaderboard("player", 2, 3, 1, 20));
    }

    @Test
    void finalSnapshotUsesStoredPositionRatingAndSeal() {
        fields(season, "status", SeasonStatus.CLOSED, "version", 4, "closedAt", end);
        var value =
                new UserSeasonRankResultEntity.Data(
                        3,
                        7,
                        100,
                        EloPolicy.tier(100),
                        5,
                        2,
                        1,
                        1,
                        0,
                        EloPolicy.resetRating(100),
                        end);
        var row = UserSeasonRankResultEntity.from(value);
        var audit =
                RankSeasonFinalizationAuditEntity.from(
                        new RankSeasonFinalizationAuditEntity.Data(
                                3,
                                2,
                                7,
                                3,
                                4,
                                "RANK_SEASON_FINALIZATION_V1",
                                "FINALIZED",
                                "A".repeat(64),
                                SeasonFingerprint.hash(List.of("JAVA_SEASON_SNAPSHOT_V1", value)),
                                1,
                                end));
        data.put(UserSeasonRankResultEntity.class, List.of(row));
        data.put(RankSeasonFinalizationAuditEntity.class, List.of(audit));
        var result = service.own("player", 2, 3);
        assertNull(result.current());
        assertEquals(5, result.finalResult().position());
        assertEquals(100, result.finalResult().ratingPoints());
        fields(row, "finalRating", 200);
        assertThrows(ResponseStatusException.class, () -> service.own("player", 2, 3));
    }

    @Test
    void upcomingAndVoidedDoNotInventStanding() {
        fields(season, "status", SeasonStatus.UPCOMING);
        assertEquals("SCHEDULED", service.own("player", 2, 3).dataStatus());
        fields(season, "status", SeasonStatus.VOIDED);
        assertEquals("VOIDED_NO_ACHIEVEMENT", service.own("player", 2, 3).dataStatus());
    }

    @Test
    void validatesPaginationAndFilters() {
        assertEquals(0, service.seasons("player", 2, "absent", 1, 20).total());
        assertThrows(
                ResponseStatusException.class, () -> service.seasons("player", 2, null, 0, 20));
        assertThrows(
                ResponseStatusException.class, () -> service.leaderboard("player", 2, 3, 1, 101));
    }
}
