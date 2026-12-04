package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import jakarta.persistence.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;

class JdbcTournamentRosterGatewayTest {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    JdbcTournamentRosterGateway gateway = new JdbcTournamentRosterGateway(jdbc);

    @Test
    void unverifiedEntryNeverReturnsSnapshotIdsOrSuccessfulEmptyRoster() {
        var failure = assertThrows(ConflictException.class, () -> gateway.rosterUserIds(1L));
        assertEquals(
                "Tournament frozen roster evidence unavailable; eligibility was not verified",
                failure.getMessage());
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void invalidEntryIdentityCannotQueryOrCertifyEligibility(Long id) {
        assertThrows(IllegalArgumentException.class, () -> gateway.rosterUserIds(id));
        verifyNoInteractions(jdbc);
    }

    @Test
    void repeatedAndDifferentEntryRequestsRemainBlockedWithoutCachingOrGuessing() {
        for (long id : List.of(1L, 1L, 2L, Long.MAX_VALUE))
            assertThrows(ConflictException.class, () -> gateway.rosterUserIds(id));
        verifyNoInteractions(jdbc);
    }

    @Test
    void evenAnAvailableDatasourceCannotTurnUnapprovedEvidenceIntoEligibility() {
        class Tripwire extends AbstractDataSource {
            int attempts;

            @Override
            public Connection getConnection() throws SQLException {
                attempts++;
                throw new SQLException("TEST: JDBC forbidden");
            }

            @Override
            public Connection getConnection(String user, String password) throws SQLException {
                attempts++;
                throw new SQLException("TEST: JDBC forbidden");
            }
        }
        var ds = new Tripwire();
        var actual = new JdbcTournamentRosterGateway(new JdbcTemplate(ds));
        assertThrows(ConflictException.class, () -> actual.rosterUserIds(1L));
        assertEquals(0, ds.attempts);
    }

    MatchLifecycleService service(
            Match match,
            boolean ranked,
            EntityManager em,
            MatchRepository matches,
            RankService ranks,
            MatchHistoryService history,
            PlatformTransactionManager manager) {
        return service(match, ranked, em, matches, ranks, history, manager, gateway);
    }

    MatchLifecycleService service(
            Match match,
            boolean ranked,
            EntityManager em,
            MatchRepository matches,
            RankService ranks,
            MatchHistoryService history,
            PlatformTransactionManager manager,
            TournamentRosterGateway roster) {
        var sport = match.getTournament().getSport();
        @SuppressWarnings("unchecked")
        var routing = (TypedQuery<Long>) mock(TypedQuery.class, RETURNS_SELF);
        @SuppressWarnings("unchecked")
        var rating = (TypedQuery<Boolean>) mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains("select m.tournament.sport.id"), eq(Long.class)))
                .thenReturn(routing);
        when(routing.getResultStream())
                .thenAnswer(call -> java.util.stream.Stream.of(sport.getId()));
        when(em.createQuery(contains("select m.tournament.ranked"), eq(Boolean.class)))
                .thenReturn(rating);
        when(rating.getSingleResult()).thenReturn(ranked);
        when(matches.findLockedById(9L)).thenReturn(Optional.of(match));
        @SuppressWarnings("unchecked")
        var scheduling = (ObjectProvider<MatchSchedulePolicy>) mock(ObjectProvider.class);
        var writer =
                new MatchLifecycleService(
                        matches,
                        mock(UserRepository.class),
                        ranks,
                        new EloService(),
                        history,
                        roster,
                        em,
                        scheduling);
        ReflectionTestUtils.setField(writer, "transactionManager", manager);
        return writer;
    }

    Match match(boolean ranked) {
        var sport = new Sport();
        sport.setId(2L);
        var tournament = new Tournament();
        tournament.setId(10L);
        tournament.setSport(sport);
        tournament.setRanked(ranked);
        tournament.setBracketType("SINGLE_ELIMINATION");
        tournament.setMinPlayersPerTeam(1);
        tournament.setMaxPlayersPerTeam(1);
        var match = new Match();
        match.setId(9L);
        match.setTournament(tournament);
        match.setStatus("IN_PROGRESS");
        match.setActualStartAt(LocalDateTime.of(2026, 11, 28, 8, 0));
        for (long id : List.of(20L, 21L)) {
            var entry = new TournamentTeam();
            entry.setId(id);
            entry.setTournament(tournament);
            entry.setRegistrationStatus("APPROVED");
            if (id == 20) match.setTeam1TournamentTeam(entry);
            else match.setTeam2TournamentTeam(entry);
        }
        return match;
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void completionWithUnavailableRosterCannotRecordResultOrReturnSuccess(boolean ranked) {
        var match = match(ranked);
        var em = mock(EntityManager.class);
        var matches = mock(MatchRepository.class);
        var ranks = mock(RankService.class);
        var history = mock(MatchHistoryService.class);
        var manager = mock(PlatformTransactionManager.class);
        var tx = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(tx);
        var rankA = new UserSportRank();
        var rankB = new UserSportRank();
        when(ranks.lockOrCreate(7L, 2L)).thenReturn(rankA);
        when(ranks.lockOrCreate(8L, 2L)).thenReturn(rankB);
        var writer = service(match, ranked, em, matches, ranks, history, manager);
        assertThrows(
                ConflictException.class,
                () ->
                        writer.complete(
                                9L,
                                new MatchResultRequest(11, 7, List.of(7L), List.of(8L)),
                                "recorder"));
        assertEquals("IN_PROGRESS", match.getStatus());
        assertNull(match.getActualEndAt());
        assertNull(match.getResultEnteredAt());
        assertNull(match.getRatingProcessedAt());
        assertNull(match.getWinnerTournamentTeam());
        assertEquals(0, match.getTeam1Score());
        assertEquals(0, match.getTeam2Score());
        assertEquals(0, rankA.getRatingPoints());
        assertEquals(0, rankB.getRatingPoints());
        verifyNoInteractions(history, jdbc);
        verify(em, never()).flush();
        verify(em, never()).persist(any());
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());

        if (ranked) {
            verify(ranks).lockOrCreate(7L, 2L);
            verify(ranks).lockOrCreate(8L, 2L);
        } else verifyNoInteractions(ranks);
    }

    @Test
    void legacyUnrankedStartRejectsUnavailableRosterWithoutInventingEvidence() {
        var match = match(false);
        match.setStatus("SCHEDULED");
        var court = new Court();
        court.setId(1L);
        match.setCourt(court);
        match.setScheduledStartAt(LocalDateTime.of(2026, 11, 28, 8, 0));
        match.setScheduledEndAt(LocalDateTime.of(2026, 11, 28, 9, 0));
        var round = new TournamentRound();
        round.setId(1L);
        round.setTournament(match.getTournament());
        match.setRound(round);
        var a = new Team();
        a.setName("A");
        match.getTeam1TournamentTeam().setTeam(a);
        var b = new Team();
        b.setName("B");
        match.getTeam2TournamentTeam().setTeam(b);
        var em = mock(EntityManager.class);
        var matches = mock(MatchRepository.class);
        var ranks = mock(RankService.class);
        var history = mock(MatchHistoryService.class);
        var manager = mock(PlatformTransactionManager.class);
        var tx = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(tx);
        var previousStart = match.getActualStartAt();
        assertThrows(
                ConflictException.class,
                () -> service(match, false, em, matches, ranks, history, manager).start(9L));
        assertEquals("SCHEDULED", match.getStatus());
        assertEquals(previousStart, match.getActualStartAt());
        verifyNoInteractions(jdbc, ranks, history);
        verify(em, never()).flush();
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
    }

    @Test
    void legacyUnrankedStartWithBothTrustedRostersPreservesStartContract() {
        var match = match(false);
        match.setStatus("SCHEDULED");
        var court = new Court();
        court.setId(1L);
        match.setCourt(court);
        match.setScheduledStartAt(LocalDateTime.of(2026, 11, 28, 8, 0));
        match.setScheduledEndAt(LocalDateTime.of(2026, 11, 28, 9, 0));
        var round = new TournamentRound();
        round.setId(1L);
        round.setTournament(match.getTournament());
        match.setRound(round);
        var a = new Team();
        a.setName("A");
        match.getTeam1TournamentTeam().setTeam(a);
        var b = new Team();
        b.setName("B");
        match.getTeam2TournamentTeam().setTeam(b);
        var em = mock(EntityManager.class);
        var matches = mock(MatchRepository.class);
        var ranks = mock(RankService.class);
        var history = mock(MatchHistoryService.class);
        var manager = mock(PlatformTransactionManager.class);
        var tx = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(tx);
        var trusted = mock(TournamentRosterGateway.class);
        when(trusted.rosterUserIds(20L)).thenReturn(List.of(7L));
        when(trusted.rosterUserIds(21L)).thenReturn(List.of(8L));
        var result = service(match, false, em, matches, ranks, history, manager, trusted).start(9L);
        assertEquals("IN_PROGRESS", result.status());
        assertNotNull(result.actualStartAt());
        verify(trusted).rosterUserIds(20L);
        verify(trusted).rosterUserIds(21L);
        verifyNoInteractions(jdbc, ranks, history);
        verify(manager).commit(tx);
        verify(manager, never()).rollback(any());
    }
}
