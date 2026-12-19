package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.JdbcTournamentRosterGateway;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JpaRankedFrozenRosterReaderTest {
    JpaTournamentRegistrationWriterTest.F f;
    JpaSportTransactionRunner runner;
    JpaRankedFrozenRosterReader reader;
    boolean previous;

    @BeforeEach
    void setup() {
        previous = TransactionSynchronizationManager.isActualTransactionActive();
        f = new JpaTournamentRegistrationWriterTest().new F();
        f.execute();
        f.writer.approve(
                4,
                entry(),
                new com.sporthub.dto.request.RankedRegistrationApprovalRequest(
                        JpaTournamentRegistrationApprovalTest.APPROVE, 1));
        runner = new JpaSportTransactionRunner(f.em, f.tx, f.sports, f.seasons, f.users, f.ranks);
        reader = new JpaRankedFrozenRosterReader(f.em);
        when(f.em.isJoinedToTransaction()).thenReturn(true);
        when(f.em.contains(f.sport)).thenReturn(true);
        when(f.em.getLockMode(f.sport)).thenReturn(LockModeType.PESSIMISTIC_WRITE);
        clearInvocations(f.em, f.tx, f.ranks);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.setActualTransactionActive(previous);
    }

    long entry() {
        return f.entries.getFirst().getId();
    }

    JpaRankedFrozenRosterReader.Request request() {
        return new JpaRankedFrozenRosterReader.Request(entry(), 4, 2, 3);
    }

    JpaRankedFrozenRosterReader.FrozenRoster read() {
        return runner.execute(3, null, s -> reader.read(s, request()));
    }

    @Test
    void approvedV2ReturnsExactImmutableHistoricalUsersAndSignedSnapshotsWithoutWrites() {
        var result =
                runner.execute(
                        3,
                        null,
                        s -> {
                            clearInvocations(f.em);
                            var value = reader.read(s, request());
                            verify(f.em, never()).flush();
                            verify(f.em, never()).persist(any());
                            verify(f.em, never()).merge(any());
                            verify(f.em, never()).remove(any());
                            return value;
                        });
        assertEquals(List.of(5L, 8L), result.userIds());
        assertEquals(entry(), result.entryId());
        assertEquals(4, result.tournamentId());
        assertEquals(2, result.teamId());
        assertEquals(3, result.sportId());
        assertEquals(2, result.registrationVersion());
        assertEquals(1, result.submittedBy());
        assertEquals(1, result.approvedBy());
        assertEquals(JpaTournamentRegistrationWriterTest.NOW, result.capturedAt());
        assertEquals(-17, result.members().get(1).ratingPointsSnapshot());
        assertEquals("IRON", result.members().get(1).rankTierSnapshot());
        assertEquals(1, result.members().get(1).invitationGeneration());
        assertEquals(64, result.captureFingerprint().length());
        assertThrows(UnsupportedOperationException.class, () -> result.members().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.userIds().clear());
        verifyNoInteractions(f.ranks);
    }

    @Test
    void pendingUnknownVersionOrMissingApprovalCannotMasqueradeAsApproved() {
        var e = f.entries.getFirst();
        ReflectionTestUtils.setField(e, "registrationStatus", "PENDING");
        ReflectionTestUtils.setField(e, "registrationVersion", 1L);
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(e, "registrationStatus", "APPROVED");
        ReflectionTestUtils.setField(e, "registrationVersion", 3L);
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(e, "registrationVersion", 2L);
        f.audits.removeLast();
        assertThrows(ConflictException.class, () -> read());
    }

    @Test
    void missingPartialOrContradictoryFrozenEvidenceIsRejected() {
        var header = f.headers.remove(entry());
        assertThrows(ConflictException.class, () -> read());
        f.headers.put(entry(), header);
        f.dropSnapshot = true;
        assertThrows(ConflictException.class, () -> read());
        f.dropSnapshot = false;
        ReflectionTestUtils.setField(header, "expectedCount", 3);
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(header, "expectedCount", 2);
        ReflectionTestUtils.setField(header, "captureState", "CAPTURING");
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(header, "captureState", "FROZEN");
        ReflectionTestUtils.setField(
                header, "frozenAt", JpaTournamentRegistrationWriterTest.NOW.plusNanos(1));
        assertThrows(ConflictException.class, () -> read());
    }

    @Test
    void exactTeamTournamentSportEntryScopeAndRankedClassificationAreRequired() {
        for (var scope :
                List.of(
                        new JpaRankedFrozenRosterReader.Request(entry(), 99, 2, 3),
                        new JpaRankedFrozenRosterReader.Request(entry(), 4, 99, 3),
                        new JpaRankedFrozenRosterReader.Request(entry(), 4, 2, 99),
                        new JpaRankedFrozenRosterReader.Request(99, 4, 2, 3)))
            assertThrows(
                    ConflictException.class,
                    () -> runner.execute(3, null, s -> reader.read(s, scope)));
        f.tournament.setRanked(false);
        assertThrows(ConflictException.class, () -> read());
        f.tournament.setRanked(true);
        ReflectionTestUtils.setField(f.headers.get(entry()), "teamId", 99L);
        assertThrows(ConflictException.class, () -> read());
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaRankedFrozenRosterReader.Request(0, 4, 2, 3));
    }

    @Test
    void duplicateOrIncorrectSnapshotIdentityAndTierAreRejected() {
        var row = f.members.getLast();
        long user = row.getUserId(), member = row.getMembershipId();
        ReflectionTestUtils.setField(row, "userId", 5L);
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(row, "userId", user);
        ReflectionTestUtils.setField(row, "membershipId", f.members.getFirst().getMembershipId());
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(row, "membershipId", member);
        ReflectionTestUtils.setField(row, "entryId", 99L);
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(row, "entryId", entry());
        ReflectionTestUtils.setField(row, "tier", "GOLD");
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(row, "tier", "IRON");
        ReflectionTestUtils.setField(row, "membershipGeneration", 0L);
        assertThrows(ConflictException.class, () -> read());
    }

    @Test
    void submitApprovalCommandsDigestsAndExtraAuditHistoryAreVerified() {
        var submit = f.audits.getFirst();
        var approval = f.audits.getLast();
        String hash = submit.getCommandFingerprint();
        ReflectionTestUtils.setField(submit, "commandFingerprint", "0".repeat(64));
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(submit, "commandFingerprint", hash);
        hash = approval.getCommandFingerprint();
        ReflectionTestUtils.setField(approval, "commandFingerprint", "0".repeat(64));
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(approval, "commandFingerprint", hash);
        String command = approval.getCommandId();
        ReflectionTestUtils.setField(approval, "commandId", submit.getCommandId());
        assertThrows(ConflictException.class, () -> read());
        ReflectionTestUtils.setField(approval, "commandId", command);
        f.audits.add(approval);
        assertThrows(ConflictException.class, () -> read());
    }

    @Test
    void laterLiveMembershipGenerationRankAndAccountChangesDoNotReplaceFrozenAuthority() {
        var before = read();
        ReflectionTestUtils.setField(f.memberships.getFirst(), "invitationGeneration", 20L);
        f.rankRows.get(8L).setRatingPoints(999);
        f.memberships.clear();
        f.consent.clear();
        f.rankRows.clear();
        f.accounts.clear();
        clearInvocations(f.em, f.users, f.ranks);
        assertEquals(before, read());
        verifyNoInteractions(f.users, f.ranks);
        verify(f.em, never()).createQuery(contains("TeamMembership"), any(Class.class));
    }

    @Test
    void readerRequiresOwningTransactionSameManagedSportAndLiveScopeAndGatewayStaysBlocked() {
        var ended = runner.execute(3, null, s -> s);
        assertThrows(IllegalStateException.class, () -> reader.read(ended, request()));
        when(f.em.isJoinedToTransaction()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> read());
        when(f.em.isJoinedToTransaction()).thenReturn(true);
        when(f.em.contains(f.sport)).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> read());
        when(f.em.contains(f.sport)).thenReturn(true);
        when(f.em.getLockMode(f.sport)).thenReturn(LockModeType.NONE);
        assertThrows(IllegalStateException.class, () -> read());
        when(f.em.getLockMode(f.sport)).thenReturn(LockModeType.PESSIMISTIC_WRITE);
        runner.execute(
                3,
                null,
                s -> {
                    assertThrows(IllegalStateException.class, () -> reader.read(ended, request()));
                    return null;
                });
        var jdbc = mock(JdbcTemplate.class);
        assertThrows(
                ConflictException.class,
                () -> new JdbcTournamentRosterGateway(jdbc).rosterUserIds(entry()));
        verifyNoInteractions(jdbc);
        assertFalse(
                JpaRankedFrozenRosterReader.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
    }
}
