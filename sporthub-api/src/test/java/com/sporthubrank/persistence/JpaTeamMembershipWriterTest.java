package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.security.CustomUserDetails;
import jakarta.persistence.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JpaTeamMembershipWriterTest {
    static final Instant NOW = Instant.parse("2026-11-28T08:00:00.123456Z");
    final EntityManager em = mock(EntityManager.class);
    final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    final TransactionStatus transaction = new SimpleTransactionStatus(true);
    final SportRepository sports = mock(SportRepository.class);
    final RankSeasonJpaRepository seasons = mock(RankSeasonJpaRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final UserSportRankRepository ranks = mock(UserSportRankRepository.class);
    final TypedQuery<Long> routing = mock(TypedQuery.class);
    final TypedQuery<TeamMembershipEntity> memberships = mock(TypedQuery.class);
    final TypedQuery<TeamMembershipAuditEntity> receipts = mock(TypedQuery.class);
    final List<TeamMembershipEntity> members = new CopyOnWriteArrayList<>();
    final List<TeamMembershipAuditEntity> audits = new CopyOnWriteArrayList<>();
    final AtomicLong identity = new AtomicLong(100);
    final User owner = new User(), invitee = new User();
    final Sport sport = new Sport();
    final Team team = new Team();
    JpaTeamMembershipWriter writer;

    @BeforeEach
    void setup() {
        owner.setId(10L);
        owner.setStatus(UserStatus.ACTIVE);
        invitee.setId(20L);
        invitee.setStatus(UserStatus.ACTIVE);
        sport.setId(2L);
        sport.setStatus(SportStatus.ACTIVE);
        team.setId(3L);
        team.setOwnerUser(owner);
        team.setSport(sport);
        team.setStatus("ACTIVE");
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(tx.getTransaction(any())).thenReturn(transaction);
        when(sports.findLockedById(2L)).thenReturn(Optional.of(sport));
        when(seasons.lockLive(eq(2L), anyCollection())).thenReturn(List.of());
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenReturn(List.of());
        when(em.find(User.class, 10L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(owner);
        when(em.find(User.class, 20L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(invitee);
        when(ranks.findLockedByUserAndSport(anyLong(), eq(2L))).thenReturn(Optional.empty());
        when(em.find(Team.class, 3L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(team);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(routing);
        when(routing.setParameter(anyString(), any())).thenReturn(routing);
        when(routing.getResultList()).thenReturn(List.of(2L));
        when(em.createQuery(anyString(), eq(TeamMembershipEntity.class))).thenReturn(memberships);
        when(memberships.setParameter(anyString(), any())).thenReturn(memberships);
        when(memberships.setLockMode(any())).thenReturn(memberships);
        when(memberships.getResultList()).thenAnswer(call -> List.copyOf(members));
        when(em.createQuery(anyString(), eq(TeamMembershipAuditEntity.class))).thenReturn(receipts);

        ThreadLocal<String> command = new ThreadLocal<>();
        when(receipts.setParameter(eq("command"), any()))
                .thenAnswer(
                        call -> {
                            command.set(call.getArgument(1));
                            return receipts;
                        });
        when(receipts.getResultList())
                .thenAnswer(
                        call ->
                                audits.stream()
                                        .filter(a -> a.getCommandId().equals(command.get()))
                                        .toList());
        doAnswer(
                        call -> {
                            Object row = call.getArgument(0);
                            ReflectionTestUtils.setField(row, "id", identity.incrementAndGet());
                            if (row instanceof TeamMembershipEntity m) members.add(m);
                            else if (row instanceof TeamMembershipAuditEntity a) audits.add(a);
                            else fail("Unexpected persistence outside membership/audit");
                            return null;
                        })
                .when(em)
                .persist(any());
        writer =
                new JpaTeamMembershipWriter(
                        new JpaTeamMembershipTransaction(em, tx, sports),
                        em,
                        Clock.fixed(NOW, ZoneOffset.UTC));
        login(10);
        var permission = mock(Query.class);
        when(em.createNativeQuery(startsWith("SELECT p.id"))).thenReturn(permission);
        when(permission.setParameter(anyString(), any())).thenReturn(permission);
        when(permission.getResultList()).thenReturn(List.of());
    }

    @Test
    void persistedManagerInvitesAsRealActorAndRetryDoesNotWriteTwice() {
        var permission = em.createNativeQuery("SELECT p.id");
        when(permission.getResultList()).thenReturn(List.of(1L));
        login(20);
        var subject = new User();
        subject.setId(30L);
        subject.setStatus(UserStatus.ACTIVE);
        when(em.find(User.class, 30L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(subject);
        var command =
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 772).toString(), Operation.INVITE, 3, 30, 0, 0, null);
        var receipt = writer.execute(command);
        assertEquals(20, receipt.actorUserId());
        assertEquals(20, receipt.invitedByUserId());
        assertEquals(30, receipt.userId());
        assertEquals(Status.INVITED, receipt.status());
        assertEquals(receipt, writer.execute(command));
        assertEquals(1, audits.size());
        when(permission.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> writer.execute(command));
        assertEquals(1, audits.size());
        when(permission.getResultList()).thenReturn(List.of(1L));
        login(30);
        writer.execute(
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 773).toString(), Operation.ACCEPT, 3, 30, 1, 1, null));
        login(20);
        var removed =
                writer.execute(
                        new JpaTeamMembershipWriter.Command(
                                new UUID(0, 774).toString(),
                                Operation.REMOVE,
                                3,
                                30,
                                1,
                                2,
                                "Member requested removal"));
        assertEquals(Status.REMOVED, removed.status());
        assertEquals(20, removed.actorUserId());
        assertEquals(30L, removed.acceptedByUserId());
        assertThrows(
                SecurityException.class,
                () ->
                        writer.execute(
                                new JpaTeamMembershipWriter.Command(
                                        new UUID(0, 775).toString(),
                                        Operation.REMOVE,
                                        3,
                                        10,
                                        1,
                                        2,
                                        "Owner")));
    }

    @AfterEach
    void clearPrincipal() {
        SecurityContextHolder.clearContext();
    }

    static void login(long id) {
        var user =
                new CustomUserDetails(
                        id, "user" + id, "unused@example.invalid", "", true, List.of());
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    static JpaTeamMembershipWriter.Command command(int id, Operation op, long gen, long version) {
        return new JpaTeamMembershipWriter.Command(
                new UUID(0, id).toString(),
                op,
                3,
                20,
                gen,
                version,
                op == Operation.REMOVE ? " Owner removal " : null);
    }

    JpaTeamMembershipWriter.Receipt invite() {
        return writer.execute(command(1, Operation.INVITE, 0, 0));
    }

    void accept() {
        invite();
        login(20);
        writer.execute(command(2, Operation.ACCEPT, 1, 1));
    }

    @Test
    void ownerInvitationPersistsGeneratedIdentityAndAuditBeforeCommitWithCanonicalLocks() {
        var receipt = invite();
        assertEquals(Status.INVITED, receipt.status());
        assertEquals(1, receipt.version());
        assertEquals(1, receipt.invitationGeneration());
        assertEquals("MEMBER", members.getFirst().getTeamRole());
        assertEquals(members.getFirst().getId().longValue(), receipt.membershipId());
        assertEquals(NOW, receipt.invitedAt());
        assertNull(receipt.acceptedAt());
        var order = inOrder(sports, seasons, users, em, tx);
        order.verify(sports).findLockedById(2L);
        order.verify(em).find(User.class, 10L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).find(User.class, 20L, LockModeType.PESSIMISTIC_WRITE);
        verifyNoInteractions(seasons, users, ranks);
        order.verify(em).find(Team.class, 3L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).persist(any(TeamMembershipEntity.class));
        order.verify(em).flush();
        order.verify(em).persist(any(TeamMembershipAuditEntity.class));
        order.verify(tx).commit(transaction);
        verify(tx)
                .getTransaction(
                        argThat(
                                d ->
                                        d.getIsolationLevel()
                                                == TransactionDefinition.ISOLATION_READ_COMMITTED));
        verify(ranks, never()).save(any());
        assertEquals(1, members.size());
        assertEquals(1, audits.size());
    }

    @Test
    void nonOwnerCannotInviteAndMissingServerPrincipalFailsBeforePersistence() {
        login(20);
        assertThrows(SecurityException.class, this::invite);
        verify(em, never()).persist(any());
        clearPrincipal();
        clearInvocations(em);
        assertThrows(SecurityException.class, this::invite);
        verifyNoInteractions(em);
    }

    @Test
    void correctInviteeAcceptsAndAcceptanceMetadataIsPreservedByLeave() {
        accept();
        var active = members.getFirst();
        assertEquals(Status.ACTIVE, active.getStatus());
        assertEquals(20L, active.getAcceptedByUserId());
        assertEquals(NOW, active.getAcceptedAt());
        var left = writer.execute(command(3, Operation.LEAVE, 1, 2));
        assertEquals(Status.LEFT, left.status());
        assertEquals(3, left.version());
        assertEquals(20L, left.acceptedByUserId());
        assertEquals(NOW, left.acceptedAt());
    }

    @Test
    void wrongInviteeCannotAcceptOrLeave() {
        invite();
        assertThrows(
                SecurityException.class, () -> writer.execute(command(2, Operation.ACCEPT, 1, 1)));
        assertThrows(
                SecurityException.class, () -> writer.execute(command(3, Operation.LEAVE, 1, 1)));
        assertEquals(1, audits.size());
        assertEquals(Status.INVITED, members.getFirst().getStatus());
    }

    @Test
    void inviteeDeclinesAndOwnerCanReinviteSameIdentityWithNextGeneration() {
        var initial = invite();
        login(20);
        assertEquals(Status.DECLINED, writer.execute(command(2, Operation.DECLINE, 1, 1)).status());
        login(10);
        var next = writer.execute(command(3, Operation.INVITE, 1, 2));
        assertEquals(initial.membershipId(), next.membershipId());
        assertEquals(2, next.invitationGeneration());
        assertEquals(3, next.version());
        assertEquals("REINVITE", next.event());
        assertNull(next.acceptedAt());
        assertEquals(1, members.size());
        assertEquals(3, audits.size());
        assertEquals(1, audits.getFirst().getNewGeneration());
    }

    @Test
    void ownerCancelsInvitationAndCancellationPreservesOriginalInvitation() {
        var initial = invite();
        var cancelled = writer.execute(command(2, Operation.CANCEL, 1, 1));
        assertEquals(Status.CANCELLED, cancelled.status());
        assertEquals(initial.invitedAt(), cancelled.invitedAt());
        assertNull(cancelled.acceptedAt());
    }

    @Test
    void ownerRemovalRequiresReasonAndKeepsAcceptanceHistory() {
        accept();
        login(10);
        var invalid =
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 3).toString(), Operation.REMOVE, 3, 20, 1, 2, null);
        assertThrows(IllegalArgumentException.class, () -> writer.execute(invalid));
        var result = writer.execute(command(3, Operation.REMOVE, 1, 2));
        assertEquals(Status.REMOVED, result.status());
        assertEquals(" Owner removal ", result.reason());
        assertEquals(20L, result.acceptedByUserId());
        assertEquals(NOW, result.acceptedAt());
    }

    @Test
    void inactiveActorSubjectAndTeamFailClosed() {
        owner.setStatus(UserStatus.INACTIVE);
        assertThrows(SecurityException.class, this::invite);
        owner.setStatus(UserStatus.ACTIVE);
        invitee.setStatus(UserStatus.INACTIVE);
        assertEquals(
                "SUBJECT_ACCOUNT_INACTIVE",
                assertThrows(ConflictException.class, this::invite).getMessage());
        invitee.setStatus(UserStatus.ACTIVE);
        team.setStatus("INACTIVE");
        assertEquals(
                "TEAM_INACTIVE", assertThrows(ConflictException.class, this::invite).getMessage());
        verify(em, never()).persist(any());
    }

    @Test
    void absentMembershipRequiresZeroZeroAndDuplicateFreshInvitationConflicts() {
        assertThrows(
                ConflictException.class, () -> writer.execute(command(2, Operation.INVITE, 1, 1)));
        invite();
        assertThrows(
                ConflictException.class, () -> writer.execute(command(3, Operation.INVITE, 1, 1)));
        assertEquals(1, members.size());
        assertEquals(1, audits.size());
    }

    @Test
    void reinviteRejectsStaleAcceptanceGenerationAndVersion() {
        invite();
        writer.execute(command(2, Operation.CANCEL, 1, 1));
        writer.execute(command(3, Operation.INVITE, 1, 2));
        login(20);
        assertEquals(
                "INVITATION_GENERATION_CHANGED",
                assertThrows(
                                ConflictException.class,
                                () -> writer.execute(command(4, Operation.ACCEPT, 1, 1)))
                        .getMessage());
        assertEquals(
                "MEMBERSHIP_VERSION_CHANGED",
                assertThrows(
                                ConflictException.class,
                                () -> writer.execute(command(5, Operation.ACCEPT, 2, 2)))
                        .getMessage());
        assertEquals(Status.INVITED, members.getFirst().getStatus());
        assertEquals(3, audits.size());
    }

    @Test
    void exactRetryReturnsOriginalReceiptEvenAfterAcceptanceWithoutReadingCurrentMembership() {
        var initial = invite();
        login(20);
        writer.execute(command(2, Operation.ACCEPT, 1, 1));
        login(10);
        clearInvocations(memberships, em);
        assertEquals(initial, invite());
        assertEquals(Status.ACTIVE, members.getFirst().getStatus());
        verify(memberships, never()).getResultList();
        verify(em, never()).persist(any());
        assertEquals(2, audits.size());
    }

    @Test
    void retryRechecksPersistedOwnershipAndActiveAccount() {
        invite();
        team.setOwnerUser(invitee);
        assertThrows(SecurityException.class, this::invite);
        team.setOwnerUser(owner);
        owner.setStatus(UserStatus.INACTIVE);
        assertThrows(SecurityException.class, this::invite);
        assertEquals(1, audits.size());
    }

    @Test
    void commandIdCannotBeReusedWithDifferentCanonicalPayload() {
        invite();
        var changed =
                new JpaTeamMembershipWriter.Command(
                        command(1, Operation.INVITE, 0, 0).commandId(),
                        Operation.INVITE,
                        3,
                        20,
                        0,
                        0,
                        "different intent");
        assertThrows(ConflictException.class, () -> writer.execute(changed));
        assertEquals(1, audits.size());
    }

    @Test
    void canonicalUuidAndReasonValidationRejectsNoncanonicalInputBeforeQuerying() {
        for (String id :
                List.of(
                        "not-a-uuid",
                        "1-1-1-1-1",
                        "00000000-0000-0000-0000-00000000000A",
                        " " + new UUID(0, 1))) {
            var bad = new JpaTeamMembershipWriter.Command(id, Operation.INVITE, 3, 20, 0, 0, null);
            assertThrows(IllegalArgumentException.class, () -> writer.execute(bad));
        }
        for (String reason : List.of(" ", "\u00a0", "x".repeat(501))) {
            var bad =
                    new JpaTeamMembershipWriter.Command(
                            new UUID(0, 1).toString(), Operation.REMOVE, 3, 20, 1, 2, reason);
            assertThrows(IllegalArgumentException.class, () -> writer.execute(bad));
        }
        verify(em, never()).createQuery(anyString(), eq(Long.class));
    }

    @Test
    void canonicalHashIsDeterministicActorScopedAndDistinguishesNullFromLiteralNull() {
        var original = command(1, Operation.INVITE, 0, 0);
        var literal =
                new JpaTeamMembershipWriter.Command(
                        original.commandId(), original.operation(), 3, 20, 0, 0, "null");
        String hash = JpaTeamMembershipWriter.fingerprint(original, 10);
        assertTrue(hash.matches("[0-9A-F]{64}"));
        assertEquals(hash, JpaTeamMembershipWriter.fingerprint(original, 10));
        assertNotEquals(hash, JpaTeamMembershipWriter.fingerprint(literal, 10));
        assertNotEquals(hash, JpaTeamMembershipWriter.fingerprint(original, 20));
        assertNotEquals(
                hash, JpaTeamMembershipWriter.fingerprint(command(2, Operation.INVITE, 1, 0), 10));
    }

    @Test
    void ambientTransactionRejectsBeforeAnyPersistenceAccessAndNormalPathStillWorks() {
        boolean previous = TransactionSynchronizationManager.isActualTransactionActive();
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            var failure = assertThrows(IllegalStateException.class, this::invite);
            assertEquals("Sport writer requires its own clean transaction", failure.getMessage());
            verifyNoInteractions(em, tx, sports, seasons, users, ranks);
            assertTrue(members.isEmpty());
            assertTrue(audits.isEmpty());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(previous);
        }
        assertFalse(previous, "Test requires an initially transaction-free thread");
        assertEquals(Status.INVITED, invite().status());
        verify(tx).commit(transaction);
    }

    @Test
    void malformedHighAndLowSurrogatesRejectBeforeAnyPersistenceAccess() {
        for (String reason :
                List.of("\uD800", "\uDC00", "before\uD800after", "\uDC00\uD800", "\uD800\uD800")) {
            var bad =
                    new JpaTeamMembershipWriter.Command(
                            new UUID(0, 1).toString(), Operation.INVITE, 3, 20, 0, 0, reason);
            var failure = assertThrows(IllegalArgumentException.class, () -> writer.execute(bad));
            assertEquals("Reason must contain well-formed Unicode", failure.getMessage());
        }
        verifyNoInteractions(em, tx, sports, seasons, users, ranks);
        assertTrue(members.isEmpty());
        assertTrue(audits.isEmpty());
    }

    @Test
    void validSupplementaryUnicodeIsPreservedExactlyInAuditFingerprintAndRetry() {
        String reason = "  Member \uD83C\uDFC0 e\u0301  ";
        var command =
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 1).toString(), Operation.INVITE, 3, 20, 0, 0, reason);
        var receipt = writer.execute(command);
        assertEquals(reason, receipt.reason());
        assertEquals(reason, audits.getFirst().getReason());
        assertEquals(JpaTeamMembershipWriter.fingerprint(command, 10), receipt.fingerprint());
        assertEquals(receipt, writer.execute(command));
        assertEquals(1, audits.size());
    }

    @Test
    void malformedReasonCannotBeAcceptedAsReplacementLikeTextWithSameCommandId() {
        String id = new UUID(0, 1).toString();
        var malformed =
                new JpaTeamMembershipWriter.Command(id, Operation.INVITE, 3, 20, 0, 0, "\uD800");
        assertThrows(IllegalArgumentException.class, () -> writer.execute(malformed));
        verifyNoInteractions(em, tx);
        assertTrue(members.isEmpty());
        assertTrue(audits.isEmpty());
        var valid = new JpaTeamMembershipWriter.Command(id, Operation.INVITE, 3, 20, 0, 0, "?");
        var accepted = writer.execute(valid);
        assertEquals("?", accepted.reason());
        assertEquals(accepted, writer.execute(valid));
        assertThrows(IllegalArgumentException.class, () -> writer.execute(malformed));
        assertEquals(1, members.size());
        assertEquals(1, audits.size());
    }

    @Test
    void generationAndVersionExhaustionNeverWritesAnotherAudit() {
        invite();
        writer.execute(command(2, Operation.CANCEL, 1, 1));
        var row = members.getFirst();
        ReflectionTestUtils.setField(row, "version", Long.MAX_VALUE);
        assertThrows(
                ConflictException.class,
                () -> writer.execute(command(3, Operation.INVITE, 1, Long.MAX_VALUE)));
        ReflectionTestUtils.setField(row, "invitationGeneration", Long.MAX_VALUE);
        assertThrows(
                ConflictException.class,
                () -> writer.execute(command(4, Operation.INVITE, Long.MAX_VALUE, Long.MAX_VALUE)));
        assertEquals(2, audits.size());
    }

    @Test
    void auditInsertionFailureOccursAfterMembershipFlushAndRequestsRollbackWithoutReceipt() {
        doThrow(new IllegalStateException("deliberate audit failure"))
                .when(em)
                .persist(any(TeamMembershipAuditEntity.class));
        assertEquals(
                "deliberate audit failure",
                assertThrows(IllegalStateException.class, this::invite).getMessage());
        var order = inOrder(em, tx);
        order.verify(em).persist(any(TeamMembershipEntity.class));
        order.verify(em).flush();
        order.verify(em).persist(any(TeamMembershipAuditEntity.class));
        order.verify(tx).rollback(transaction);
        verify(tx, never()).commit(any());
    }

    @Test
    void failedCommitCannotExposeSuccessfulReceipt() {
        doThrow(new TransactionSystemException("deliberate commit failure"))
                .when(tx)
                .commit(transaction);
        assertThrows(RankPersistenceException.class, this::invite);
        assertEquals(1, audits.size());
        verify(tx).commit(transaction);
    }

    @Test
    void databaseDuplicateConstraintIsNotMistakenForSuccessfulRetry() {
        doThrow(new PersistenceException(new SQLException("duplicate command", "23000", 1062)))
                .when(em)
                .persist(any(TeamMembershipAuditEntity.class));
        assertEquals(
                RankPersistenceException.Kind.DUPLICATE_KEY,
                assertThrows(RankPersistenceException.class, this::invite).kind());
        verify(tx).rollback(transaction);
        verify(tx, never()).commit(any());
    }

    @Test
    void missingAuditSchemaIsNotTreatedAsEmptyReceiptInventory() {
        when(receipts.getResultList())
                .thenThrow(
                        new PersistenceException(new SQLException("missing table", "42S02", 1146)));
        assertEquals(
                RankPersistenceException.Kind.MISSING_SCHEMA,
                assertThrows(RankPersistenceException.class, this::invite).kind());
        verify(em, never()).persist(any());
        verify(tx).rollback(transaction);
    }

    @Test
    void ownerExplicitSelfInvitationStillOnlyCreatesInvitedMember() {
        var result =
                writer.execute(
                        new JpaTeamMembershipWriter.Command(
                                new UUID(0, 1).toString(), Operation.INVITE, 3, 10, 0, 0, null));
        assertEquals(10, result.userId());
        assertEquals(Status.INVITED, result.status());
        assertNull(result.acceptedAt());
        assertEquals(1, members.size());
        verify(ranks, never()).save(any());
    }

    @Test
    void concurrentlySubmittedSameIdSerializesAtMockSportBarrierAndReturnsOneOriginalReceipt()
            throws Exception {

        var gate = new ReentrantLock();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        when(tx.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus(true));
        when(sports.findLockedById(2L))
                .thenAnswer(
                        call -> {
                            gate.lock();
                            return Optional.of(sport);
                        });
        doAnswer(
                        call -> {
                            gate.unlock();
                            return null;
                        })
                .when(tx)
                .commit(any());
        doAnswer(
                        call -> {
                            if (gate.isHeldByCurrentThread()) gate.unlock();
                            return null;
                        })
                .when(tx)
                .rollback(any());
        var executor = Executors.newFixedThreadPool(2);
        Callable<JpaTeamMembershipWriter.Receipt> submit =
                () -> {
                    login(10);
                    ready.countDown();
                    try {
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                        return invite();
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                };
        try {
            var one = executor.submit(submit);
            var two = executor.submit(submit);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS));
            assertEquals(1, members.size());
            assertEquals(1, audits.size());
            assertEquals(1, members.getFirst().getVersion());
            verify(tx, times(2)).commit(any());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void ownerCannotBeRemovedEvenAfterExplicitConsentMembership() {
        var invite =
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 991).toString(), Operation.INVITE, 3, 10, 0, 0, null);
        writer.execute(invite);
        writer.execute(
                new JpaTeamMembershipWriter.Command(
                        new UUID(0, 992).toString(), Operation.ACCEPT, 3, 10, 1, 1, null));
        assertEquals(Status.ACTIVE, members.getFirst().getStatus());
        assertThrows(
                SecurityException.class,
                () ->
                        writer.execute(
                                new JpaTeamMembershipWriter.Command(
                                        new UUID(0, 993).toString(),
                                        Operation.REMOVE,
                                        3,
                                        10,
                                        1,
                                        2,
                                        "reason")));
        assertThrows(
                SecurityException.class,
                () ->
                        writer.execute(
                                new JpaTeamMembershipWriter.Command(
                                        new UUID(0, 994).toString(),
                                        Operation.LEAVE,
                                        3,
                                        10,
                                        1,
                                        2,
                                        null)));
        assertEquals(Status.ACTIVE, members.getFirst().getStatus());
        assertEquals(2, audits.size());
        assertEquals(2, members.getFirst().getVersion());
    }
}
