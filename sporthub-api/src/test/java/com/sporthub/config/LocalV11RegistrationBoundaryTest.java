package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.domain.ranking.RankCreationPolicy.Season;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy;
import com.sporthub.entity.Sport;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.RankSeasonEntity;
import com.sporthubrank.persistence.TournamentSeasonBinding;
import jakarta.persistence.*;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class LocalV11RegistrationBoundaryTest {
    @Test
    void autoMigrationAndDemoDoNotAuthorizeRegistrationComposition() {
        var env =
                DevelopmentAutoMigrationTest.env()
                        .withProperty("DEMO_ACCOUNTS_ENABLED", "true")
                        .withProperty("sporthub.workflow.v2.enabled", "true");
        var failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> DevelopmentAutoMigration.configured(env));
        assertEquals("DEV_AUTO_V11:RUNTIME_OR_DEMO_NOT_READY", failure.getMessage());
    }

    @Test
    void unrankedRosterNeedsNoRankButDoesNotSupplyAnActiveSeason() {
        var now = Instant.parse("2026-11-30T00:00:00Z");
        var member =
                new SeasonRegistrationPolicy.Member(7, 5, 1, true, 7L, now, true, null, null, null);
        var frozen =
                SeasonRegistrationPolicy.capture(false, null, 6, List.of(7L), List.of(member), now)
                        .getFirst();
        assertFalse(frozen.ranked());
        assertNull(frozen.rankId());
        assertNull(frozen.enrollmentId());
        assertEquals(
                "ACTIVE_SEASON_REQUIRED",
                assertThrows(
                                ConflictException.class,
                                () -> SeasonRegistrationPolicy.active(6, List.of()))
                        .getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void existingTournamentWithoutBindingCannotBeSilentlyAdoptedEvenWithActiveSeason() {
        var em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        var sport = new Sport();
        sport.setId(6L);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.contains(sport)).thenReturn(true);
        when(em.getLockMode(sport)).thenReturn(LockModeType.PESSIMISTIC_WRITE);
        var season = mock(RankSeasonEntity.class);
        when(season.snapshot())
                .thenReturn(
                        new Season(
                                9,
                                6,
                                SeasonStatus.ACTIVE,
                                2,
                                Instant.parse("2026-11-30T00:00:00Z"),
                                Instant.parse("2026-12-05T00:00:00Z"),
                                Instant.parse("2026-11-30T00:00:00Z")));
        TypedQuery<RankSeasonEntity> seasons = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(anyString(), eq(RankSeasonEntity.class))).thenReturn(seasons);
        when(seasons.getResultList()).thenReturn(List.of(season));
        var binding = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(contains("FROM tournament_season_bindings"))).thenReturn(binding);
        when(binding.getResultList()).thenReturn(List.of());
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.bindResource(emf, new Object());
        try {
            var locked = new TournamentSeasonBinding(em).lock(sport);
            var failure =
                    assertThrows(
                            ConflictException.class,
                            () ->
                                    locked.validate(
                                            LocalDate.of(2026, 12, 2),
                                            LocalDate.of(2026, 12, 3),
                                            1L));
            assertEquals("EXISTING_TOURNAMENT_BINDING_REQUIRED", failure.getMessage());
            verify(binding, never()).executeUpdate();
            verify(em, never()).persist(any());
        } finally {
            TransactionSynchronizationManager.unbindResource(emf);
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
