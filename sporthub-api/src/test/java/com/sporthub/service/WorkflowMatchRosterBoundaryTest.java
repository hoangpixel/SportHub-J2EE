package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthubrank.persistence.WorkflowRosterReader;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;

class WorkflowMatchRosterBoundaryTest {
    EntityManager em;
    MatchRepository matches;
    MatchLifecycleService service;
    JdbcTournamentRosterGateway gateway;
    PlatformTransactionManager manager;
    Match match;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        matches = mock(MatchRepository.class);
        gateway =
                new JdbcTournamentRosterGateway(
                        mock(org.springframework.jdbc.core.JdbcTemplate.class));
        manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        service =
                new MatchLifecycleService(
                        matches,
                        mock(UserRepository.class),
                        mock(RankService.class),
                        mock(EloService.class),
                        mock(MatchHistoryService.class),
                        gateway,
                        em,
                        mock(ObjectProvider.class));
        ReflectionTestUtils.setField(service, "transactionManager", manager);
        TypedQuery<Long> sport = mock(TypedQuery.class, RETURNS_SELF);
        when(sport.getResultStream()).thenAnswer(c -> java.util.stream.Stream.of(2L));
        when(em.createQuery(startsWith("select m.tournament.sport.id"), eq(Long.class)))
                .thenReturn(sport);
        TypedQuery<Boolean> ranked = mock(TypedQuery.class, RETURNS_SELF);
        when(ranked.getSingleResult()).thenReturn(false);
        when(em.createQuery(startsWith("select m.tournament.ranked"), eq(Boolean.class)))
                .thenReturn(ranked);
        Tournament tournament = new Tournament();
        tournament.setId(4L);
        tournament.setBracketType("SINGLE_ELIMINATION");
        TournamentTeam a = new TournamentTeam();
        a.setId(901L);
        a.setTournament(tournament);
        a.setRegistrationStatus("APPROVED");
        TournamentTeam b = new TournamentTeam();
        b.setId(902L);
        b.setTournament(tournament);
        b.setRegistrationStatus("APPROVED");
        match = new Match();
        match.setId(8L);
        match.setTournament(tournament);
        match.setTeam1TournamentTeam(a);
        match.setTeam2TournamentTeam(b);
        when(matches.findLockedById(8L)).thenReturn(Optional.of(match));
    }

    @Test
    void missingVerifiedProviderBlocksStartBeforeStatusMutation() {
        match.setStatus("SCHEDULED");
        assertThrows(ConflictException.class, () -> service.start(8L));
        assertEquals("SCHEDULED", match.getStatus());
        assertNull(match.getActualStartAt());
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    @Test
    void missingVerifiedProviderBlocksCompleteBeforeResultMutation() {
        match.setStatus("IN_PROGRESS");
        assertThrows(
                ConflictException.class,
                () ->
                        service.complete(
                                8L,
                                new MatchResultRequest(2, 1, List.of(7L), List.of(8L)),
                                "actor"));
        assertEquals("IN_PROGRESS", match.getStatus());
        assertNull(match.getWinnerTournamentTeam());
        assertNull(match.getRatingProcessedAt());
        verify(manager).rollback(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void enabledProviderMustRejectForgedEntryAtStartAndComplete() {
        var provider = mock(ObjectProvider.class);
        var reader = mock(WorkflowRosterReader.class);
        when(provider.getIfAvailable()).thenReturn(reader);
        ReflectionTestUtils.setField(gateway, "verifiedReaders", provider);
        when(reader.roster(901)).thenThrow(new ConflictException("UNMAPPED_ENTRY"));
        var coordinator = mock(com.sporthubrank.persistence.JpaMatchSeasonCoordinator.class);
        when(coordinator.execute(eq(8L), anyCollection(), anyBoolean(), any()))
                .thenAnswer(
                        c -> {
                            java.util.function.BiFunction<
                                            Map<Long, UserSportRank>,
                                            java.time.Instant,
                                            java.util.function.Supplier<Object>>
                                    action = c.getArgument(3);
                            return action.apply(
                                            Map.of(),
                                            java.time.Instant.parse("2026-11-29T00:00:00Z"))
                                    .get();
                        });
        service.configureSeasonCoordinator(coordinator);
        match.setStatus("SCHEDULED");
        assertThrows(ConflictException.class, () -> service.start(8L));
        match.setStatus("IN_PROGRESS");
        assertThrows(
                ConflictException.class,
                () ->
                        service.complete(
                                8L,
                                new MatchResultRequest(2, 1, List.of(7L), List.of(8L)),
                                "actor"));
        verify(reader, times(2)).roster(901);
        verify(manager, never()).commit(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void validReaderCannotFallBackToUncoordinatedMatchWrites() {
        var provider = mock(ObjectProvider.class);
        var reader = mock(WorkflowRosterReader.class);
        when(provider.getIfAvailable()).thenReturn(reader);
        ReflectionTestUtils.setField(gateway, "verifiedReaders", provider);
        match.setStatus("SCHEDULED");
        assertThrows(ConflictException.class, () -> service.start(8L));
        assertThrows(
                ConflictException.class,
                () ->
                        service.complete(
                                8L,
                                new MatchResultRequest(2, 1, List.of(7L), List.of(8L)),
                                "actor"));
        verifyNoInteractions(reader);
        verify(manager, never()).getTransaction(any());
    }

    @Test
    void displayNamesEnrichOnlyTheApprovedRosterWithoutReadingCurrentMembers() {
        var roster = mock(TournamentRosterGateway.class);
        when(roster.rosterUserIds(901L)).thenReturn(List.of(7L, 8L));
        var named = new MatchLifecycleService(matches, null, null, null, null, roster, em, null);
        when(em.find(TournamentTeam.class, 901L)).thenReturn(new TournamentTeam());
        var first = new User();
        first.setUsername("account7");
        var profile = new UserProfile();
        profile.setFullName("Nguyễn Minh An");
        first.setProfile(profile);
        var second = new User();
        second.setUsername("minhbao");
        when(em.find(User.class, 7L)).thenReturn(first);
        when(em.find(User.class, 8L)).thenReturn(second);
        var result = named.rosterPlayers(901L);
        assertEquals(
                List.of(
                        new MatchLifecycleService.RosterPlayer("7", "Nguyễn Minh An"),
                        new MatchLifecycleService.RosterPlayer("8", "minhbao")),
                result);
        verify(roster).rosterUserIds(901L);
        verifyNoInteractions(matches);
    }
}
