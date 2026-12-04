package com.sporthubrank.persistence;

import java.util.*;
import java.lang.reflect.Proxy;
import com.sporthub.service.*;
import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.entity.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.beans.factory.ObjectProvider;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MatchLifecycleLedgerTest {
    final CoordinatedCompletionPrerequisitesTest previous =
            new CoordinatedCompletionPrerequisitesTest();
    ProductionMatchCoordinatorIntegrationTest f;
    MatchSchedulePolicy policy;
    ObjectProvider<MatchSchedulePolicy> provider;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        previous.setup();
        f = previous.f;
        f.provenance = new Object[] {2L, true, null, null, null, null, null};
        f.match.setStatus("SCHEDULED");
        f.match.setActualStartAt(null);
        var court = f.match.getCourt();
        court.setSport(f.tournament.getSport());
        doReturn(court).when(f.target).find(Court.class, court.getId());
        provider =
                (ObjectProvider<MatchSchedulePolicy>)
                        ReflectionTestUtils.getField(f.service, "scheduling");
        policy = mock(MatchSchedulePolicy.class);
        when(provider.getIfAvailable()).thenReturn(policy);
        doAnswer(
                        i -> {
                            f.owned("same-unit-court-policy");
                            return null;
                        })
                .when(policy)
                .validateAndLock(any(), any());
    }

    @AfterEach
    void cleanup() {
        previous.cleanup();
    }

    MatchScheduleRequest request() {
        return new MatchScheduleRequest(
                22L, f.match.getScheduledStartAt(), f.match.getScheduledEndAt());
    }

    Object run(
            boolean schedule,
            java.util.function.Function<Runnable, Optional<Object>> retry,
            Runnable prepare,
            Runnable readback) {
        try {
            Class<?> type =
                    Class.forName("com.sporthub.service.MatchLifecycleService$LifecycleHooks");
            Object hook =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (p, m, args) ->
                                    switch (m.getName()) {
                                        case "reconcile" -> retry.apply((Runnable) args[0]);
                                        case "prepare" -> {
                                            f.owned("prepare-intent");
                                            assertNull(f.match.getActualStartAt());
                                            assertEquals(f.now, args[1]);
                                            prepare.run();
                                            yield null;
                                        }
                                        case "readback" -> {
                                            f.owned("receipt-after-flush");
                                            verify(f.jpaTx, never()).commit();
                                            readback.run();
                                            yield "original-stored-receipt";
                                        }
                                        default -> throw new AssertionError(m.getName());
                                    });
            return ReflectionTestUtils.invokeMethod(
                    f.service,
                    "lifecycleCommand",
                    9L,
                    "recorder",
                    schedule,
                    schedule ? request() : null,
                    hook);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    Object execute(boolean schedule, Runnable before, Runnable after) {
        return run(schedule, a -> Optional.empty(), before, after);
    }

    @Test
    void scheduleUsesOneOwnerAndPolicyWithoutAnyStartOrRankWrite() {
        f.match.setStatus("CREATED");
        assertEquals(
                "original-stored-receipt",
                execute(
                        true,
                        () -> assertEquals("CREATED", f.match.getStatus()),
                        () -> {
                            assertEquals("SCHEDULED", f.match.getStatus());
                            assertNull(f.provenance[2]);
                            assertNull(f.match.getActualStartAt());
                        }));
        verify(f.jpaTx).commit();
        verify(policy).validateAndLock(any(), any());
        assertTrue(f.persistedParticipants.isEmpty());
        for (var r : f.currentRanks.values()) assertEquals(0, r.getRankedMatches());
    }

    @Test
    void authorizedStartRetainsOriginalNativeSeasonProvenanceWithoutSettlement() {
        execute(
                false,
                () -> assertNull(f.provenance[2]),
                () -> {
                    assertEquals("IN_PROGRESS", f.match.getStatus());
                    assertEquals(5L, f.provenance[2]);
                    assertEquals(2, f.provenance[4]);
                    assertNull(f.provenance[3]);
                });
        verify(f.jpaTx).commit();
        assertTrue(f.persistedParticipants.isEmpty());
        for (var r : f.currentRanks.values()) {
            assertEquals(0, r.getRatingPoints());
            assertEquals(0, r.getRankedMatches());
        }
        verify(f.target, never()).persist(any(UserSportRank.class));
    }

    @Test
    void missingOrConflictingCourtPolicyNeverPreparesCommand() {
        when(provider.getIfAvailable()).thenReturn(null);
        assertThrows(
                RuntimeException.class,
                () -> execute(true, () -> fail("prepared"), () -> fail("receipt")));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void courtBookingDateConflictPropagatesWithoutCommand() {
        doThrow(new com.sporthub.exception.ConflictException("occupied"))
                .when(policy)
                .validateAndLock(any(), any());
        assertThrows(RuntimeException.class, () -> execute(true, () -> fail("prepared"), () -> {}));
        verify(f.jpaTx).rollback();
    }

    @Test
    void foreignCourtSportAndInvalidScheduleReject() {
        var foreign = new Sport();
        foreign.setId(999L);
        f.match.getCourt().setSport(foreign);
        assertThrows(RuntimeException.class, () -> execute(true, () -> fail("prepared"), () -> {}));
        verify(policy, never()).validateAndLock(any(), any());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void revokedAuthorityAndInactiveRosterCannotStart() {
        previous.permission = false;
        assertThrows(
                SecurityException.class, () -> execute(false, () -> fail("prepared"), () -> {}));
        previous.permission = true;
        f.people.get(7L).setStatus(com.sporthub.enums.UserStatus.INACTIVE);
        assertThrows(
                RuntimeException.class, () -> execute(false, () -> fail("prepared"), () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void missingEnrollmentAndWrongSeasonRejectBeforeIntent() {
        previous.revokedEnrollment = true;
        assertThrows(
                RuntimeException.class, () -> execute(false, () -> fail("prepared"), () -> {}));
        previous.revokedEnrollment = false;
        f.wrongSeason = true;
        assertThrows(
                RuntimeException.class, () -> execute(false, () -> fail("prepared"), () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void historicalExactRetryAuthenticatesWithoutRunningScheduleOrStartAgain() {
        f.provenance[2] = 5L;
        f.provenance[3] = 8L;
        f.match.setStatus("COMPLETED");
        assertEquals(
                "persisted-original",
                run(
                        false,
                        a -> {
                            a.run();
                            return Optional.of("persisted-original");
                        },
                        () -> fail("replayed"),
                        () -> fail("new receipt")));
        verify(policy, never()).validateAndLock(any(), any());
        verify(f.jpaTx).commit();
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void retryWithMissingAuthorizationCannotReturnReceipt() {
        assertThrows(
                SecurityException.class,
                () -> run(false, a -> Optional.of("fake"), () -> {}, () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void staleOrConcurrentIntentSimulationAndReadbackErrorRollBack() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        execute(
                                true,
                                () -> {
                                    throw new IllegalStateException(
                                            "unique expected-version conflict");
                                },
                                () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void commitFailureAndUnknownOutcomeDoNotAutoReplay() {
        doThrow(new jakarta.persistence.RollbackException("unknown outcome"))
                .when(f.jpaTx)
                .commit();
        assertThrows(RuntimeException.class, () -> execute(true, () -> {}, () -> {}));
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void receiptPersistenceFailureNeverReturnsSuccess() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        execute(
                                false,
                                () -> {},
                                () -> {
                                    throw new IllegalStateException("receipt missing");
                                }));
        verify(f.jpaTx, atLeastOnce()).setRollbackOnly();
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void invalidScheduleAndStartStatesNeverProduceReceipt() {
        f.match.setStatus("IN_PROGRESS");
        assertThrows(
                RuntimeException.class,
                () -> execute(true, () -> fail("started Match scheduled"), () -> fail("receipt")));
        f.match.setStatus("CREATED");
        assertThrows(
                RuntimeException.class,
                () -> execute(false, () -> {}, () -> fail("unstarted schedule accepted")));
        verify(f.jpaTx, never()).commit();
        assertTrue(f.persistedParticipants.isEmpty());
    }
}
