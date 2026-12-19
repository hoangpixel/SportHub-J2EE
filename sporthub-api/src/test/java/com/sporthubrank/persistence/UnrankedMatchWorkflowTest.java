package com.sporthubrank.persistence;

import com.sporthub.config.TournamentUnrankedSchemaVerifier;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.*;
import jakarta.persistence.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnrankedMatchWorkflowTest {
    final GroupDrawLifecycleTest group = new GroupDrawLifecycleTest();
    ProductionMatchCoordinatorIntegrationTest f;
    WorkflowRosterReader rosters;
    TournamentUnrankedSchemaVerifier.Ready readiness;
    final Map<Long, List<Object>> originalRanks = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        group.setup();
        f = group.f;
        f.tournament.setRanked(false);
        f.provenance[1] = false;
        f.provenance[5] = JpaMatchSeasonCoordinator.UNRANKED_POLICY;
        rosters = mock(WorkflowRosterReader.class);
        for (long entry : List.of(901L, 902L)) {
            long user = entry == 901 ? 7 : 8;
            when(rosters.entry(entry))
                    .thenReturn(
                            new OfficialEntryMaterializer.Verified(
                                    f.receipts.get(entry),
                                    List.of(
                                            new FrozenPlayer(
                                                    user, user + 60, 2, false, null, null, null,
                                                    null))));
            when(rosters.roster(entry)).thenReturn(List.of(user));
        }
        ReflectionTestUtils.setField(f.coordinator, "workflowRosters", rosters);
        readiness = mock(TournamentUnrankedSchemaVerifier.Ready.class);
        doAnswer(
                        i -> {
                            f.owned("V12-readiness-same-unit");
                            assertSame(f.em, i.getArgument(0));
                            assertSame(f.manager, i.getArgument(1));
                            return null;
                        })
                .when(readiness)
                .require(any(), any());
        ReflectionTestUtils.setField(f.coordinator, "unrankedSchema", readiness);
        var gateway = ReflectionTestUtils.getField(f.service, "rosters");
        ObjectProvider<WorkflowRosterReader> readers = mock(ObjectProvider.class);
        when(readers.getIfAvailable()).thenReturn(rosters);
        ReflectionTestUtils.setField(gateway, "verifiedReaders", readers);
        for (var r : f.currentRanks.values()) {
            r.setRatingPoints(r.getUser().getId() == 7 ? 123 : -456);
            r.setRankTier(com.sporthub.service.EloPolicy.tier(r.getRatingPoints()));
            r.setRankedMatches(10);
            r.setWins(4);
            r.setLosses(5);
            r.setDraws(1);
            r.setCreatedAt(java.time.LocalDateTime.parse("2026-01-01T00:00:00"));
            r.setUpdatedAt(r.getCreatedAt());
            originalRanks.put(r.getUser().getId(), snapshot(r));
        }
        clearInvocations(f.target);
    }

    @AfterEach
    void cleanup() {
        group.cleanup();
    }

    Object invoke(
            MatchResultRequest request,
            java.util.function.Function<Runnable, Optional<Object>> retry,
            Runnable before,
            Runnable after) {
        try {
            var type = Class.forName("com.sporthub.service.MatchLifecycleService$ResultHooks");
            Object hooks =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (p, m, a) ->
                                    switch (m.getName()) {
                                        case "reconcile" -> retry.apply((Runnable) a[0]);
                                        case "beforeSettlement" -> {
                                            var e = (WorkflowActualPlayerEvidence.Evidence) a[0];
                                            assertEquals(5, e.season());
                                            assertTrue(e.before().isEmpty());
                                            assertEquals(Set.of(7L, 8L), e.players().all());
                                            before.run();
                                            yield null;
                                        }
                                        case "afterSettlement" -> {
                                            assertNull(f.match.getRatingProcessedAt());
                                            assertNull(f.provenance[3]);
                                            assertEquals(0, f.season.getResultSequence());
                                            assertTrue(f.persistedParticipants.isEmpty());
                                            verify(f.jpaTx, never()).commit();
                                            after.run();
                                            yield "fixture-immutable-receipt";
                                        }
                                        default -> throw new AssertionError(m.getName());
                                    });
            return ReflectionTestUtils.invokeMethod(
                    f.service, "completeResultCoordinated", 9L, request, "recorder", hooks);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    Object settle(MatchResultRequest request, Runnable after) {
        return invoke(request, a -> Optional.empty(), () -> {}, after);
    }

    void noRatingWrites() {
        assertTrue(f.persistedParticipants.isEmpty());
        assertEquals(0, f.season.getResultSequence());
        assertNull(f.provenance[3]);
        assertNull(f.match.getRatingProcessedAt());
        for (var rank : f.currentRanks.values())
            assertEquals(originalRanks.get(rank.getUser().getId()), snapshot(rank));
        verify(f.target, never()).persist(any(UserSportRank.class));
        verify(f.target, never()).persist(any(UserSeasonEnrollmentEntity.class));
        verify(f.target, never()).createQuery(anyString(), eq(UserSeasonEnrollmentEntity.class));
    }

    List<Object> snapshot(UserSportRank r) {
        return List.of(
                r.getId(),
                r.getRatingPoints(),
                r.getRankTier(),
                r.getRankedMatches(),
                r.getWins(),
                r.getLosses(),
                r.getDraws(),
                r.getCreatedAt(),
                r.getUpdatedAt());
    }

    @Test
    void genuineUnrankedWinUsesSelectedFrozenPlayersAndOneOwnerWithoutRatingHistory() {
        assertEquals("fixture-immutable-receipt", settle(f.result(), () -> {}));
        assertEquals("COMPLETED", f.match.getStatus());
        assertEquals(901L, f.match.getWinnerTournamentTeam().getId());
        assertNotNull(f.match.getResultEnteredAt());
        noRatingWrites();
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        verify(readiness, atLeastOnce()).require(f.em, f.manager);
    }

    @Test
    void genuineGroupDrawHasNullWinnerAndNoFakeRankEvenWhenRankAlreadyExists() {
        assertEquals("fixture-immutable-receipt", settle(group.draw(), () -> {}));
        assertNull(f.match.getWinnerTournamentTeam());
        noRatingWrites();
        verify(f.jpaTx).commit();
    }

    @Test
    void missingV12ReadinessRemainsFailClosedOnV11() {
        ReflectionTestUtils.setField(f.coordinator, "unrankedSchema", null);
        var error = assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        assertTrue(error.getMessage().contains("V12_VERIFIED_UNRANKED_SCHEMA_REQUIRED"));
        noRatingWrites();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void revokedOrMissingInstalledSchemaRejectsBeforeMutation() {
        doThrow(new IllegalStateException("schema drift")).when(readiness).require(any(), any());
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        assertEquals("IN_PROGRESS", f.match.getStatus());
        noRatingWrites();
        verify(f.jpaTx).rollback();
    }

    @Test
    void foreignDuplicateOrInactiveActualPlayersReject() {
        f.people.get(7L).setStatus(com.sporthub.enums.UserStatus.INACTIVE);
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        f.people.get(7L).setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        assertThrows(
                RuntimeException.class,
                () -> settle(new MatchResultRequest(2, 1, List.of(8L), List.of(7L)), () -> {}));
        assertThrows(
                RuntimeException.class,
                () -> settle(new MatchResultRequest(2, 1, List.of(7L, 7L), List.of(8L)), () -> {}));
        noRatingWrites();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void wrongSeasonPolicyRosterAndRevokedPermissionReject() {
        f.provenance[2] = 99L;
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        f.provenance[2] = 5L;
        f.provenance[5] = JpaMatchSeasonCoordinator.POLICY;
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        f.provenance[5] = JpaMatchSeasonCoordinator.UNRANKED_POLICY;
        group.previous.permission = false;
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        noRatingWrites();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void rankedFrozenSnapshotCannotAuthorizeUnrankedPlayers() {
        when(rosters.entry(901))
                .thenReturn(
                        new OfficialEntryMaterializer.Verified(
                                f.receipts.get(901L),
                                List.of(new FrozenPlayer(7, 67, 2, true, 17L, 27L, 0, "IRON"))));
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        noRatingWrites();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void knockoutTieStillRejected() {
        group.stage = "KNOCKOUT";
        assertThrows(RuntimeException.class, () -> settle(group.draw(), () -> {}));
        noRatingWrites();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void duplicateSettlementCannotRunHistoryTwice() {
        settle(f.result(), () -> {});
        assertThrows(RuntimeException.class, () -> settle(f.result(), () -> {}));
        noRatingWrites();
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void originalCommittedRetryAuthenticatesWithoutResettlement() {
        f.match.setStatus("COMPLETED");
        assertEquals(
                "original",
                invoke(
                        f.result(),
                        auth -> {
                            auth.run();
                            return Optional.of("original");
                        },
                        () -> fail("replayed"),
                        () -> fail("replayed")));
        noRatingWrites();
        verify(f.jpaTx).commit();
    }

    @Test
    void corruptReceiptCallbackFailsOwningTransaction() {
        assertThrows(
                RuntimeException.class,
                () ->
                        settle(
                                f.result(),
                                () -> {
                                    throw new IllegalStateException("receipt readback");
                                }));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
        noRatingWrites();
    }

    @Test
    void unknownCommitOutcomeDoesNotReplay() {
        var calls = new AtomicInteger();
        doThrow(new RollbackException("unknown commit")).when(f.jpaTx).commit();
        assertThrows(RuntimeException.class, () -> settle(f.result(), calls::incrementAndGet));
        assertEquals(1, calls.get());
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        noRatingWrites();
    }

    void scheduled() {
        f.match.setStatus("SCHEDULED");
        f.match.setActualStartAt(null);
        f.provenance = new Object[] {2L, false, null, null, null, null, null};
    }

    @SuppressWarnings("unchecked")
    void mockedBookingBoundary() {

        ObjectProvider<com.sporthub.service.MatchSchedulePolicy> provider =
                mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn((m, s) -> f.owned("mock-booking-boundary"));
        ReflectionTestUtils.setField(f.service, "scheduling", provider);
        f.match.getCourt().setSport(f.tournament.getSport());
        when(f.target.find(Court.class, 22L)).thenReturn(f.match.getCourt());
    }

    Object start() {
        try {
            var type = Class.forName("com.sporthub.service.MatchLifecycleService$LifecycleHooks");
            Object hooks =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (p, m, a) ->
                                    switch (m.getName()) {
                                        case "reconcile" -> Optional.empty();
                                        case "prepare" -> {
                                            f.owned("mock-command-prepare");
                                            yield null;
                                        }
                                        case "readback" -> {
                                            assertEquals("IN_PROGRESS", f.match.getStatus());
                                            assertEquals(5L, f.provenance[2]);
                                            assertEquals(
                                                    JpaMatchSeasonCoordinator.UNRANKED_POLICY,
                                                    f.provenance[5]);
                                            verify(f.jpaTx, never()).commit();
                                            yield "mock-ledger-start-receipt";
                                        }
                                        default -> throw new AssertionError(m.getName());
                                    });
            return ReflectionTestUtils.invokeMethod(
                    f.service, "lifecycleCommand", 9L, "recorder", false, null, hooks);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void scheduledStartWritesTypedSeasonProvenanceInSameOwnerWithoutRank() {
        scheduled();
        mockedBookingBoundary();
        assertEquals("mock-ledger-start-receipt", start());
        noRatingWrites();
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void createdCannotJumpToStartedEvenWithV12Capability() {
        scheduled();
        mockedBookingBoundary();
        f.match.setStatus("CREATED");
        assertThrows(RuntimeException.class, this::start);
        verify(f.jpaTx, never()).commit();
        assertEquals("CREATED", f.match.getStatus());
        noRatingWrites();
    }

    @Test
    void v12CapabilityDoesNotBypassMissingBookingArbitration() {
        scheduled();
        assertThrows(RuntimeException.class, this::start);
        assertEquals("SCHEDULED", f.match.getStatus());
        assertNull(f.provenance[2]);
        verify(f.jpaTx, never()).commit();
        noRatingWrites();
    }
}
