package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.RankCreationPolicy.Season;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class LocalV11TournamentBindingTest {
    EntityManager em;
    EntityManagerFactory emf;
    Sport sport;
    RankSeasonEntity season;
    Query insert;
    Tournament tournament;
    TournamentSeasonBinding binding;
    final Instant start = Instant.parse("2026-11-30T00:00:00Z"),
            end = Instant.parse("2026-12-05T00:00:00Z");
    final LocalDate first = LocalDate.of(2026, 12, 2), last = LocalDate.of(2026, 12, 3);

    @Test
    void existingNominationOfAnyStatusBlocksMetadataChangesUnderActualBindingContract() {
        var current = mock(Query.class, RETURNS_SELF);
        when(current.getResultList()).thenReturn(Collections.singletonList(new Object[] {9L, 6L}));
        when(em.createNativeQuery(startsWith("SELECT season_id,sport_id"))).thenReturn(current);
        var requests = mock(Query.class, RETURNS_SELF);
        when(requests.getSingleResult()).thenReturn(1L);
        when(em.createNativeQuery(
                        startsWith("SELECT COUNT(*) FROM tournament_registration_requests")))
                .thenReturn(requests);
        assertEquals(
                "EXISTING_NOMINATION_REQUIRES_LIFECYCLE_REVIEW",
                assertThrows(
                                ConflictException.class,
                                () -> binding.lock(sport).validate(first, last, 2L))
                        .getMessage());
        verifyNoInteractions(insert);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(em.isJoinedToTransaction()).thenReturn(true);
        sport = new Sport();
        sport.setId(6L);
        when(em.contains(sport)).thenReturn(true);
        when(em.getLockMode(sport)).thenReturn(LockModeType.PESSIMISTIC_WRITE);
        season = mock(RankSeasonEntity.class);
        when(season.snapshot())
                .thenReturn(new Season(9, 6, SeasonStatus.ACTIVE, 2, start, end, start));
        var query = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(anyString(), eq(RankSeasonEntity.class))).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(season));
        insert = mock(Query.class, RETURNS_SELF);
        when(insert.executeUpdate()).thenReturn(1);
        when(em.createNativeQuery(startsWith("INSERT INTO tournament_season_bindings")))
                .thenReturn(insert);
        var actor = new User();
        actor.setId(21L);
        tournament = new Tournament();
        tournament.setId(2L);
        tournament.setSport(sport);
        tournament.setCreatedBy(actor);
        tournament.setRanked(false);
        tournament.setStartDate(first);
        tournament.setEndDate(last);
        when(em.contains(tournament)).thenReturn(true);
        binding = new TournamentSeasonBinding(em);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.bindResource(emf, new Object());
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void newUnrankedTournamentBindsExactActiveSeasonAndServerActorInOwner() {
        var locked = binding.lock(sport);
        locked.validate(first, last, null);
        locked.bind(tournament, 21, start);
        verify(insert).setParameter("id", 2L);
        verify(insert).setParameter("season", 9L);
        verify(insert).setParameter("sport", 6L);
        verify(insert).setParameter("actor", 21L);
        verify(insert).setParameter("now", Timestamp.from(start));
        verify(insert).executeUpdate();
        verify(em, never()).persist(any());
    }

    @Test
    void absentSeasonAndWrongCoverageRejectBeforeInsert() {
        when(season.snapshot())
                .thenReturn(new Season(9, 6, SeasonStatus.UPCOMING, 1, start, end, null));
        assertThrows(
                ConflictException.class, () -> binding.lock(sport).validate(first, last, null));
        when(season.snapshot())
                .thenReturn(new Season(9, 6, SeasonStatus.ACTIVE, 2, start, end, start));
        assertThrows(
                ConflictException.class,
                () -> binding.lock(sport).validate(first, LocalDate.of(2026, 12, 5), null));
        verifyNoInteractions(insert);
    }

    @Test
    void persistedTournamentIdentityAndCreatorCannotChangeAfterValidation() {
        var locked = binding.lock(sport);
        locked.validate(first, last, null);
        assertThrows(ConflictException.class, () -> locked.bind(tournament, 99, start));
        tournament.setEndDate(last.plusDays(1));
        assertThrows(ConflictException.class, () -> locked.bind(tournament, 21, start));
        verifyNoInteractions(insert);
    }

    @Test
    void endedOrReplacedTransactionCannotBind() {
        var locked = binding.lock(sport);
        locked.validate(first, last, null);
        TransactionSynchronizationManager.unbindResource(emf);
        TransactionSynchronizationManager.bindResource(emf, new Object());
        assertThrows(ConflictException.class, () -> locked.bind(tournament, 21, start));
        verifyNoInteractions(insert);
    }
}
