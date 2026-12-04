package com.sporthubrank.persistence;

import java.util.*;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResultStoreCoordinatorTest {
    final GroupDrawLifecycleTest g = new GroupDrawLifecycleTest();
    ProductionMatchCoordinatorIntegrationTest f;

    @BeforeEach
    void setup() throws Exception {
        g.setup();
        f = g.f;
    }

    @AfterEach
    void cleanup() {
        g.cleanup();
    }

    Object invoke(
            MatchResultRequest request,
            java.util.function.Function<Runnable, Optional<Object>> retry,
            Runnable before,
            Runnable after) {
        try {
            Class<?> type = Class.forName("com.sporthub.service.MatchLifecycleService$ResultHooks");
            Object hooks =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (p, m, args) ->
                                    switch (m.getName()) {
                                        case "reconcile" -> retry.apply((Runnable) args[0]);
                                        case "beforeSettlement" -> {
                                            assertTrue(f.persistedParticipants.isEmpty());
                                            f.owned("result-command-before-history");
                                            assertEquals(f.now, args[1]);
                                            before.run();
                                            yield null;
                                        }
                                        case "afterSettlement" -> {
                                            assertEquals(1L, f.provenance[3]);
                                            f.owned("durable-receipt-before-commit");
                                            verify(f.jpaTx, never()).commit();
                                            after.run();
                                            yield "original-persisted-receipt-fixture";
                                        }
                                        default -> throw new IllegalStateException(m.getName());
                                    });
            return ReflectionTestUtils.invokeMethod(
                    f.service, "completeResultCoordinated", 9L, request, "recorder", hooks);
        } catch (ClassNotFoundException failure) {
            throw new AssertionError(failure);
        }
    }

    Object settle(MatchResultRequest request, Runnable before, Runnable after) {
        return invoke(request, a -> Optional.empty(), before, after);
    }

    @Test
    void winningResultDefersInlineAdvanceUntilDurableResultCallback() {
        var target = new Match();
        target.setId(50L);
        target.setTournament(f.tournament);
        var round = new TournamentRound();
        round.setRoundNumber(99);
        target.setRound(round);
        target.setStatus("CREATED");
        f.match.setNextMatch(target);
        f.match.setNextMatchSlot("TEAM1");
        assertEquals(
                "original-persisted-receipt-fixture",
                settle(
                        f.result(),
                        () -> assertNull(target.getTeam1TournamentTeam()),
                        () -> {
                            assertNull(target.getTeam1TournamentTeam());
                            assertEquals("COMPLETED", f.match.getStatus());
                            assertEquals(2, f.persistedParticipants.size());
                        }));
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        assertEquals(16, f.currentRanks.get(7L).getRatingPoints());
        assertEquals(-16, f.currentRanks.get(8L).getRatingPoints());
    }

    @Test
    void genuineGroupDrawUsesExistingNonzeroFormulaAndOriginalHistory() {
        f.currentRanks.get(7L).setRatingPoints(300);
        f.currentRanks.get(7L).setRankTier("GOLD");
        f.currentRanks.get(8L).setRatingPoints(500);
        f.currentRanks.get(8L).setRankTier(new com.sporthub.service.EloService().tier(500));
        settle(g.draw(), () -> {}, () -> {});
        assertNull(f.match.getWinnerTournamentTeam());
        assertEquals(308, f.currentRanks.get(7L).getRatingPoints());
        assertEquals(492, f.currentRanks.get(8L).getRatingPoints());
        for (var rank : f.currentRanks.values()) {
            assertEquals(1, rank.getDraws());
            assertEquals(1, rank.getRankedMatches());
            assertEquals(0, rank.getWins());
            assertEquals(0, rank.getLosses());
        }
        assertTrue(
                f.persistedParticipants.stream()
                        .allMatch(p -> p.getResult() == com.sporthub.enums.MatchResult.DRAW));
    }

    @Test
    void committedRetryAuthenticatesThenReturnsBeforeDuplicateSettlement() {

        f.match.setStatus("COMPLETED");
        f.provenance[3] = 8L;
        AtomicInteger admission = new AtomicInteger();
        assertEquals(
                "original",
                invoke(
                        f.result(),
                        authenticate -> {
                            authenticate.run();
                            admission.incrementAndGet();
                            return Optional.of("original");
                        },
                        () -> fail("retry settled"),
                        () -> fail("retry rewrote")));
        assertEquals(1, admission.get());
        assertTrue(f.persistedParticipants.isEmpty());
        assertEquals(0, f.currentRanks.get(7L).getRatingPoints());
        verify(f.jpaTx).commit();
    }

    @Test
    void retryCannotSkipPersistedAuthorization() {
        assertThrows(
                SecurityException.class,
                () -> invoke(f.result(), a -> Optional.of("forged"), () -> {}, () -> {}));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void revokedGrantAndInactiveRetryActorReject() {
        g.previous.permission = false;
        assertThrows(
                SecurityException.class,
                () ->
                        invoke(
                                f.result(),
                                a -> {
                                    a.run();
                                    return Optional.of("forged");
                                },
                                () -> {},
                                () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void absentRetryCannotAcquireActorThenInvertUserLockOrder() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        invoke(
                                f.result(),
                                a -> {
                                    a.run();
                                    return Optional.empty();
                                },
                                () -> {},
                                () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void preparationFailureStopsHistoryAndRequestsRollback() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        settle(
                                f.result(),
                                () -> {
                                    throw new IllegalStateException("prepare");
                                },
                                () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void receiptFailureRollsBackWithoutReturningSuccess() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        settle(
                                f.result(),
                                () -> {},
                                () -> {
                                    throw new IllegalStateException("readback");
                                }));
        verify(f.jpaTx, atLeastOnce()).setRollbackOnly();
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void unknownCommitOutcomePropagatesWithoutAutomaticReplay() {
        doThrow(new jakarta.persistence.RollbackException("unknown commit outcome"))
                .when(f.jpaTx)
                .commit();
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}, () -> {}));
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        assertEquals(2, f.persistedParticipants.size());
    }

    @Test
    void knockoutTieAndInvalidActualPlayerStillReject() {
        g.stage = "KNOCKOUT";
        assertThrows(RuntimeException.class, () -> settle(g.draw(), () -> {}, () -> {}));
        g.stage = "GROUP";
        assertThrows(
                RuntimeException.class,
                () ->
                        settle(
                                new MatchResultRequest(2, 1, List.of(8L), List.of(7L)),
                                () -> {},
                                () -> {}));
        verify(f.jpaTx, never()).commit();
    }
}
