package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.RankedRegistrationApprovalRequest;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JpaTournamentRegistrationApprovalTest {
    static final String APPROVE = "00000000-0000-4000-8000-000000000002";
    static final String OTHER = "00000000-0000-4000-8000-000000000003";
    JpaTournamentRegistrationWriterTest.F f;
    JpaTournamentRegistrationWriter.Receipt submitted;
    boolean previous;

    @BeforeEach
    void setup() {
        previous = TransactionSynchronizationManager.isActualTransactionActive();
        fresh();
    }

    void fresh() {
        f = new JpaTournamentRegistrationWriterTest().new F();
        var organizer = new User();
        organizer.setId(9L);
        organizer.setStatus(UserStatus.ACTIVE);
        f.accounts.put(9L, organizer);
        f.tournament.setCreatedBy(organizer);
        submitted = f.execute();
        JpaTournamentRegistrationWriterTest.login(9);
        f.committed = false;
        clearInvocations(f.em, f.tx, f.users, f.ranks);
        f.checkedGrants.clear();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.setActualTransactionActive(previous);
    }

    long entry() {
        return f.entries.getFirst().getId();
    }

    RankedRegistrationApprovalRequest command() {
        return new RankedRegistrationApprovalRequest(APPROVE, 1);
    }

    JpaTournamentRegistrationWriter.ApprovalReceipt approve() {
        return f.writer.approve(4, entry(), command());
    }

    @Test
    void pendingApprovalCommitsStateAndAuditWithOriginalFrozenSnapshot() {
        var result = approve();
        assertTrue(f.committed);
        assertEquals("APPROVE_V1", result.contractVersion());
        assertEquals("APPROVED", result.newStatus());
        assertEquals("1", result.expectedVersion());
        assertEquals("2", result.newVersion());
        assertEquals("9", result.actorUserId());
        assertEquals(submitted, result.submission());
        assertEquals("APPROVED", f.entries.getFirst().getRegistrationStatus());
        assertEquals(2L, f.entries.getFirst().getRegistrationVersion());
        assertEquals(2, f.audits.size());
        assertNotEquals(submitted.commandFingerprint(), result.commandFingerprint());
        assertEquals(64, result.captureFingerprint().length());
        assertEquals(-17, f.rankRows.get(8L).getRatingPoints());
        assertEquals(120, f.rankRows.get(5L).getRatingPoints());
        verify(f.em, never()).persist(any(TournamentRosterMemberEntity.class));
        verify(f.em, never()).persist(any(TournamentRosterCaptureEntity.class));
        verify(f.em, never())
                .createQuery(contains("TeamMembershipEntity"), eq(TeamMembershipEntity.class));
        verify(f.ranks, never()).findLockedByUserAndSport(5L, 3L);
        verify(f.ranks, never()).findLockedByUserAndSport(8L, 3L);
        var order = inOrder(f.users, f.em, f.tx);
        order.verify(f.users).findLockedById(9L);
        order.verify(f.em).flush();
        order.verify(f.em).persist(any(TournamentRegistrationAuditEntity.class));
        order.verify(f.tx).commit(f.status);
    }

    @Test
    void exactRetryReturnsStoredReceiptWithoutRecaptureOrSecondMutation() {
        var accepted = approve();
        f.rankRows.clear();
        f.memberships.clear();
        f.consent.clear();
        clearInvocations(f.em);
        assertEquals(accepted, approve());
        assertEquals(2, f.audits.size());
        assertEquals(2L, f.entries.getFirst().getRegistrationVersion());
        verify(f.em, never()).persist(any());
        assertEquals(submitted.members(), accepted.submission().members());
    }

    @Test
    void staleVersionChangedIntentAndReusedCommandConflictWithStrictDto() throws Exception {
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.approve(
                                4, entry(), new RankedRegistrationApprovalRequest(APPROVE, 2)));
        assertEquals(1L, f.entries.getFirst().getRegistrationVersion());
        approve();
        clearInvocations(f.em);
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.approve(
                                4, entry(), new RankedRegistrationApprovalRequest(APPROVE, 2)));
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.approve(
                                4, entry(), new RankedRegistrationApprovalRequest(OTHER, 1)));
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.approve(
                                4,
                                entry(),
                                new RankedRegistrationApprovalRequest(
                                        JpaTournamentRegistrationWriterTest.ID, 1)));
        verify(f.em, never()).persist(any());
        var mapper = new ObjectMapper();
        String json = "{\"commandId\":\"" + APPROVE + "\",\"expectedVersion\":1}";
        assertEquals(command(), mapper.readValue(json, RankedRegistrationApprovalRequest.class));
        for (String bad :
                List.of(
                        json.replace(":1}", ":1.0}"),
                        json.replace(":1}", ":\"1\"}"),
                        json.replace(":1}", ":1,\"actorUserId\":9}"),
                        json.replace("4000", "5000")))
            assertThrows(
                    com.fasterxml.jackson.core.JsonProcessingException.class,
                    () -> mapper.readValue(bad, RankedRegistrationApprovalRequest.class));
    }

    @Test
    void missingSubmitIncompleteSnapshotAndCorruptApprovedHistoryFailClosed() {
        f.audits.clear();
        assertThrows(ConflictException.class, () -> approve());
        assertEquals(1L, f.entries.getFirst().getRegistrationVersion());
        verify(f.em, never()).persist(any());
        fresh();
        ReflectionTestUtils.setField(f.audits.getFirst(), "commandFingerprint", "0".repeat(64));
        assertThrows(ConflictException.class, () -> approve());
        fresh();
        f.dropSnapshot = true;
        assertThrows(ConflictException.class, () -> approve());
        assertEquals(1L, f.entries.getFirst().getRegistrationVersion());
        fresh();
        approve();
        ReflectionTestUtils.setField(f.members.getFirst(), "membershipGeneration", 99L);
        assertThrows(ConflictException.class, () -> approve());
        JpaTournamentRegistrationWriterTest.login(1);
        assertThrows(ConflictException.class, () -> f.execute());
        fresh();
        approve();
        f.audits.removeLast();
        assertThrows(ConflictException.class, () -> approve());
    }

    @Test
    void currentOrganizerActiveAccountAndPersistedManageAuthorityAreAllRequired() {
        JpaTournamentRegistrationWriterTest.login(1);
        assertThrows(SecurityException.class, () -> approve());
        JpaTournamentRegistrationWriterTest.login(9);
        f.accounts.get(9L).setStatus(UserStatus.INACTIVE);
        assertThrows(SecurityException.class, () -> approve());
        f.accounts.get(9L).setStatus(UserStatus.ACTIVE);
        f.admin = false;
        assertThrows(SecurityException.class, () -> approve());
        verify(f.em, never()).persist(any());
        f.grant = true;
        var accepted = approve();
        assertEquals("9", accepted.actorUserId());
        assertFalse(f.checkedGrants.isEmpty());
        assertTrue(f.checkedGrants.stream().allMatch(Permissions.MANAGE_TOURNAMENTS::equals));
        f.grant = false;
        assertThrows(SecurityException.class, () -> approve());
        assertEquals(2, f.audits.size());
    }

    @Test
    void auditFailureAfterStateFlushAndCommitFailureCannotReturnReceipt() {
        f.auditFailure = true;
        assertThrows(IllegalStateException.class, () -> approve());
        assertEquals(2L, f.entries.getFirst().getRegistrationVersion());
        assertEquals(1, f.audits.size());
        var order = inOrder(f.em, f.tx);
        order.verify(f.em).flush();
        order.verify(f.em).persist(any(TournamentRegistrationAuditEntity.class));
        order.verify(f.tx).rollback(f.status);
        verify(f.tx, never()).commit(any());
        assertFalse(f.committed);

        fresh();
        f.commitFailure = true;
        assertThrows(RankPersistenceException.class, () -> approve());
        assertFalse(f.committed);
        assertEquals(2, f.audits.size());
    }

    @Test
    void originalSubmitReceiptStillResolvesAfterTrustedApproval() {
        approve();
        f.memberships.clear();
        f.consent.clear();
        f.rankRows.clear();
        JpaTournamentRegistrationWriterTest.login(1);
        clearInvocations(f.em);
        assertEquals(submitted, f.execute());
        assertEquals(2, f.audits.size());
        assertEquals(2L, f.entries.getFirst().getRegistrationVersion());
        verify(f.em, never()).persist(any());
        ReflectionTestUtils.setField(f.audits.getLast(), "commandFingerprint", "0".repeat(64));
        assertThrows(ConflictException.class, () -> f.execute());
    }
}
