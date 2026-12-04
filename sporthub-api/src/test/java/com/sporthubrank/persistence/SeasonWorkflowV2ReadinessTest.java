package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;

class SeasonWorkflowV2ReadinessTest {
    EntityManager em;
    JpaTransactionManager manager;
    RankSeasonEntity season;
    Query pending, metadata;
    SeasonWorkflowV2 writer;
    final Instant start = Instant.parse("2026-01-01T00:00:00Z"),
            end = Instant.parse("2027-01-01T00:00:00Z");

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        manager = mock(JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        when(manager.getTransaction(any()))
                .thenAnswer(
                        call -> {
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            return new SimpleTransactionStatus(true);
                        });
        season = new RankSeasonEntity();
        ReflectionTestUtils.setField(season, "id", 1L);
        ReflectionTestUtils.setField(season, "sportId", 2L);
        ReflectionTestUtils.setField(season, "seasonNumber", 1);
        ReflectionTestUtils.setField(season, "name", "Season");
        ReflectionTestUtils.setField(season, "status", SeasonStatus.UPCOMING);
        ReflectionTestUtils.setField(season, "version", 1);
        ReflectionTestUtils.setField(season, "startAt", start);
        ReflectionTestUtils.setField(season, "endAt", end);
        var sport = new Sport();
        sport.setId(2L);
        sport.setStatus(SportStatus.ACTIVE);
        when(em.find(Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        var user = new User();
        user.setId(7L);
        user.setStatus(UserStatus.ACTIVE);
        when(em.find(User.class, 7L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(user);
        for (Class<?> type :
                List.of(Long.class, UserSportRank.class, UserSeasonEnrollmentEntity.class)) {
            var query = mock(TypedQuery.class, RETURNS_SELF);
            when(query.getResultList()).thenReturn(List.of());
            when(query.getResultStream()).thenAnswer(call -> java.util.stream.Stream.empty());
            doReturn(query).when(em).createQuery(anyString(), eq(type));
        }
        var seasons = mock(TypedQuery.class, RETURNS_SELF);
        when(seasons.getResultList()).thenReturn(List.of(season));
        when(em.createQuery(
                        startsWith("select s from RankSeasonEntity"), eq(RankSeasonEntity.class)))
                .thenReturn(seasons);
        var audits = mock(TypedQuery.class, RETURNS_SELF);
        when(audits.getResultList())
                .thenAnswer(
                        call ->
                                List.of(
                                        RankSeasonLifecycleAuditEntity.from(
                                                new RankSeasonLifecycleAuditEntity.Data(
                                                        1,
                                                        2,
                                                        null,
                                                        "UPCOMING",
                                                        0,
                                                        1,
                                                        "MANUAL",
                                                        7L,
                                                        start))));
        when(em.createQuery(
                        startsWith("select a from RankSeasonLifecycleAuditEntity"),
                        eq(RankSeasonLifecycleAuditEntity.class)))
                .thenReturn(audits);
        pending = mock(Query.class, RETURNS_SELF);
        when(pending.getSingleResult()).thenReturn(0L);
        metadata = mock(Query.class, RETURNS_SELF);
        when(metadata.getSingleResult()).thenReturn(4L);
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            if (sql.startsWith("SELECT COUNT(*) FROM tournament_season_bindings"))
                                return pending;
                            if (sql.startsWith("SELECT COUNT(*) FROM information_schema.columns"))
                                return metadata;
                            var q = mock(Query.class, RETURNS_SELF);
                            when(q.getResultList())
                                    .thenReturn(
                                            sql.contains("FROM users")
                                                            || sql.contains("FROM permissions")
                                                    ? List.of(7L)
                                                    : List.of());
                            return q;
                        });
        writer =
                new SeasonWorkflowV2(
                        em,
                        new WorkflowTransaction(em, manager),
                        new JpaSeasonMatchEvidence(em),
                        Clock.fixed(start, ZoneOffset.UTC));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    SeasonWorkflowV2.ActionCommand command(int version) {
        return new SeasonWorkflowV2.ActionCommand("20d08858-a0a9-4d8c-bd0c-8beecf88fa4a", version);
    }

    void active() {
        ReflectionTestUtils.setField(season, "status", SeasonStatus.ACTIVE);
        ReflectionTestUtils.setField(season, "version", 2);
        ReflectionTestUtils.setField(season, "enrollmentActivatedAt", start);
        writer =
                new SeasonWorkflowV2(
                        em,
                        new WorkflowTransaction(em, manager),
                        new JpaSeasonMatchEvidence(em),
                        Clock.fixed(end, ZoneOffset.UTC));
    }

    @Test
    void activationWithoutInstalledMatchCoordinatorIsNotReadyAndRollsBack() {
        var failure =
                assertThrows(ConflictException.class, () -> writer.activate(7, 2, 1, command(1)));
        assertEquals("MATCH_EVIDENCE_NOT_VERIFIED", failure.getMessage());
        assertEquals(SeasonStatus.UPCOMING, season.getStatus());
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
        verify(em, never()).persist(any());
    }

    @Test
    void missingMatchProvenanceNeverAllowsActivation() {
        when(metadata.getSingleResult()).thenReturn(3L);
        assertThrows(ConflictException.class, () -> writer.activate(7, 2, 1, command(1)));
        verify(manager).rollback(any());
        verify(em, never()).persist(any());
    }

    @Test
    void openBoundTournamentIncludingPendingRegistrationsBlocksCloseBeforeEvidence() {
        active();
        when(pending.getSingleResult()).thenReturn(1L);
        var failure =
                assertThrows(ConflictException.class, () -> writer.close(7, 2, 1, command(2)));
        assertEquals("ASSOCIATED_TOURNAMENTS_STILL_OPEN", failure.getMessage());
        verify(metadata, never()).getSingleResult();
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
        assertEquals(SeasonStatus.ACTIVE, season.getStatus());
    }

    @Test
    void terminalTournamentInventoryStillCannotBypassUnknownMatchEvidence() {
        active();
        var failure =
                assertThrows(ConflictException.class, () -> writer.close(7, 2, 1, command(2)));
        assertEquals("MATCH_EVIDENCE_NOT_VERIFIED", failure.getMessage());
        verify(metadata).getSingleResult();
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
        verify(em, never()).persist(any());
    }
}
