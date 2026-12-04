package com.sporthubrank.persistence;

import java.util.*;
import java.util.function.Supplier;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CoordinatedCompletionPrerequisitesTest {
    final ProductionMatchCoordinatorIntegrationTest f =
            new ProductionMatchCoordinatorIntegrationTest();
    boolean permission = true;
    boolean revokedEnrollment;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        f.setup();
        f.bound();
        var users = (UserRepository) ReflectionTestUtils.getField(f.service, "users");
        var actor = users.findByUsername("recorder").orElseThrow();
        actor.setStatus(UserStatus.ACTIVE);
        when(users.findLockedById(99L)).thenReturn(Optional.of(actor));
        for (var e : f.people.entrySet())
            doReturn(e.getValue()).when(f.target).find(User.class, e.getKey());
        doReturn(f.season).when(f.target).find(RankSeasonEntity.class, 5L);
        Query account = mock(Query.class, RETURNS_SELF),
                grant = mock(Query.class, RETURNS_SELF),
                route = mock(Query.class, RETURNS_SELF);
        when(account.getResultList()).thenReturn(List.of(99L));
        when(grant.getResultList()).thenAnswer(i -> permission ? List.of(1L) : List.of());
        when(route.getResultList())
                .thenAnswer(
                        i ->
                                Collections.singletonList(
                                        new Object[] {
                                            f.provenance[2], f.provenance[4], f.provenance[5]
                                        }));
        doReturn(account)
                .when(f.target)
                .createNativeQuery(startsWith("SELECT id FROM users WHERE id=:actor"));
        doReturn(grant)
                .when(f.target)
                .createNativeQuery(startsWith("SELECT p.id FROM permissions"));
        doReturn(route)
                .when(f.target)
                .createNativeQuery(startsWith("SELECT rank_season_id,start_version,policy_id"));
        TypedQuery<MatchParticipant> history = mock(TypedQuery.class, RETURNS_SELF);
        when(history.getResultList()).thenAnswer(i -> List.copyOf(f.persistedParticipants));
        doReturn(history)
                .when(f.target)
                .createQuery(
                        startsWith("select p from MatchParticipant"), eq(MatchParticipant.class));
        doAnswer(
                        i -> {
                            Map<String, Object> args = new HashMap<>();
                            TypedQuery<UserSeasonEnrollmentEntity> q = mock(TypedQuery.class);
                            when(q.setParameter(anyString(), any()))
                                    .thenAnswer(
                                            call -> {
                                                args.put(call.getArgument(0), call.getArgument(1));
                                                return q;
                                            });
                            when(q.getResultList())
                                    .thenAnswer(
                                            call -> {
                                                long user = ((Number) args.get("user")).longValue();
                                                if (revokedEnrollment) return List.of();
                                                var e =
                                                        UserSeasonEnrollmentEntity.from(
                                                                new Enrollment(
                                                                        5,
                                                                        2,
                                                                        user,
                                                                        user + 10,
                                                                        2,
                                                                        0,
                                                                        "IRON",
                                                                        0,
                                                                        0,
                                                                        0,
                                                                        0,
                                                                        EnrollmentSource
                                                                                .FRESH_START,
                                                                        f.now.minusSeconds(1800),
                                                                        f.now.minusSeconds(1800)));
                                                ReflectionTestUtils.setField(e, "id", user + 20);
                                                return List.of(e);
                                            });
                            return q;
                        })
                .when(f.target)
                .createQuery(anyString(), eq(UserSeasonEnrollmentEntity.class));
        var h = (MatchHistoryService) ReflectionTestUtils.getField(f.service, "history");
        var repo =
                (MatchParticipantRepository)
                        ReflectionTestUtils.getField(h, "matchParticipantRepository");
        doAnswer(
                        i -> {
                            MatchParticipant p = i.getArgument(0);
                            p.setId(100L + f.persistedParticipants.size());
                            f.persistedParticipants.add(p);
                            return p;
                        })
                .when(repo)
                .save(any(MatchParticipant.class));
    }

    @AfterEach
    void cleanup() {
        f.cleanup();
    }

    Object execute(MatchResultRequest request, Runnable before, Runnable after) {
        try {
            Class<?> hooks =
                    Class.forName("com.sporthub.service.MatchLifecycleService$CompletionHooks");
            Object callback =
                    java.lang.reflect.Proxy.newProxyInstance(
                            hooks.getClassLoader(),
                            new Class<?>[] {hooks},
                            (p, m, args) -> {
                                if (m.getName().equals("beforeSettlement")) {
                                    assertTrue(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive());
                                    before.run();
                                    return null;
                                }
                                if (m.getName().equals("afterSettlement")) {
                                    assertEquals(1L, f.provenance[3]);
                                    after.run();
                                    return "durable-command-adapter-result";
                                }
                                return null;
                            });
            return ReflectionTestUtils.invokeMethod(
                    f.service, "completeCoordinated", 9L, request, "recorder", callback);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void sameActualOwnerSettlesOnceThenParticipantAfterEvidenceBeforeCommit() {
        assertEquals(
                "durable-command-adapter-result",
                execute(
                        f.result(),
                        () -> assertTrue(f.persistedParticipants.isEmpty()),
                        () -> {
                            assertEquals(2, f.persistedParticipants.size());
                            verify(f.jpaTx, never()).commit();
                        }));
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        assertEquals(16, f.currentRanks.get(7L).getRatingPoints());
        assertEquals(-16, f.currentRanks.get(8L).getRatingPoints());
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        assertEquals(2, f.persistedParticipants.size());
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void foreignOrDuplicatePlayerCannotReachHookOrHistory() {
        for (var r :
                List.of(
                        new MatchResultRequest(2, 1, List.of(8L), List.of(7L)),
                        new MatchResultRequest(2, 1, List.of(7L, 7L), List.of(8L))))
            assertThrows(
                    RuntimeException.class,
                    () ->
                            execute(
                                    r,
                                    () -> fail("unauthorized selection reached callback"),
                                    () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void inactivePlayerRevokedEnrollmentAndMissingPermissionReject() {
        f.people.get(7L).setStatus(UserStatus.INACTIVE);
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        f.people.get(7L).setStatus(UserStatus.ACTIVE);
        revokedEnrollment = true;
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        revokedEnrollment = false;
        permission = false;
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void wrongSeasonAndForgedEntryReject() {
        f.wrongSeason = true;
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        f.wrongSeason = false;
        f.provenance[2] = 99L;
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void participantFailureMarksOwningRollbackAndNeverCommits() {
        assertThrows(
                RuntimeException.class,
                () ->
                        execute(
                                f.result(),
                                () -> {},
                                () -> {
                                    throw new IllegalStateException("injected command failure");
                                }));
        verify(f.jpaTx, atLeastOnce()).setRollbackOnly();
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void changedRecordedEntryAndDuplicateHistoryFailAfterHook() {
        assertThrows(
                RuntimeException.class,
                () ->
                        execute(
                                f.result(),
                                () -> {},
                                () ->
                                        f.persistedParticipants
                                                .getFirst()
                                                .setTournamentTeamId(999L)));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void duplicatedRecordedPlayerCannotBeAcceptedAfterHook() {
        assertThrows(
                RuntimeException.class,
                () ->
                        execute(
                                f.result(),
                                () -> {},
                                () ->
                                        f.persistedParticipants.add(
                                                f.persistedParticipants.getFirst())));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void commitFailurePropagatesWithoutReturningAdapterResult() {
        doThrow(new jakarta.persistence.RollbackException("commit failed")).when(f.jpaTx).commit();
        assertThrows(RuntimeException.class, () -> execute(f.result(), () -> {}, () -> {}));
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void drawMathExistsButLegacyLifecycleDrawRemainsRejected() {
        assertEquals(new EloPolicy.Deltas(0, 0), EloPolicy.calculate(0, 0, EloPolicy.Outcome.DRAW));
        assertEquals(
                new EloPolicy.Deltas(8, -8), EloPolicy.calculate(300, 500, EloPolicy.Outcome.DRAW));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        f.service.complete(
                                9L,
                                new MatchResultRequest(1, 1, List.of(7L), List.of(8L)),
                                "recorder"));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void ambientTransactionAndMissingResourcesDoNotBecomeOwners() {
        assertThrows(
                IllegalStateException.class, () -> new MatchCompletionParticipant(f.em, f.manager));
        var template = new TransactionTemplate(f.manager);
        template.setIsolationLevel(2);
        assertThrows(
                RuntimeException.class,
                () -> template.execute(status -> execute(f.result(), () -> {}, () -> {})));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void caughtParticipantFailureStillPoisonsTheExistingTransaction() {
        var rollback = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(
                        i -> {
                            rollback.set(true);
                            return null;
                        })
                .when(f.jpaTx)
                .setRollbackOnly();
        when(f.jpaTx.getRollbackOnly()).thenAnswer(i -> rollback.get());
        doAnswer(
                        i -> {
                            if (rollback.get())
                                throw new jakarta.persistence.RollbackException(
                                        "provider rejected rollback-only commit");
                            return null;
                        })
                .when(f.jpaTx)
                .commit();
        var template = new TransactionTemplate(f.manager);
        template.setIsolationLevel(2);
        assertThrows(
                RuntimeException.class,
                () ->
                        template.execute(
                                status -> {
                                    var p = new MatchCompletionParticipant(f.em, f.manager);
                                    assertThrows(
                                            IllegalStateException.class,
                                            () ->
                                                    p.run(
                                                            () -> {
                                                                throw new IllegalStateException(
                                                                        "caught");
                                                            }));
                                    verify(f.jpaTx).setRollbackOnly();
                                    return null;
                                }));
        assertTrue(rollback.get());
        verify(f.jpaTx, times(1)).commit();
    }
}
