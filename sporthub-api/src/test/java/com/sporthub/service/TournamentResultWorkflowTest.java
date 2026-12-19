package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.domain.tournament.TournamentResultEngine.*;
import com.sporthub.service.TournamentResultWorkflow.*;
import com.sporthub.exception.ConflictException;

class TournamentResultWorkflowTest {
    static final String COMMAND = "00000000-0000-4000-8000-000000000099";
    final Store store = mock(Store.class);
    final Locked locked = mock(Locked.class);
    final AtomicReference<Frame> frame = new AtomicReference<>();
    final Map<String, Receipt> receipts = new HashMap<>();
    final TournamentResultWorkflow workflow = new TournamentResultWorkflow(store);

    @SuppressWarnings("unchecked")
    TournamentResultWorkflowTest() {
        var plan =
                TournamentStartPlan.create(
                        java.util.stream.IntStream.rangeClosed(1, 3)
                                .mapToObj(
                                        i ->
                                                new TournamentStartPlan.Entry(
                                                        i,
                                                        i,
                                                        i,
                                                        "A".repeat(64),
                                                        new UUID(0, i).toString()))
                                .toList(),
                        new Options(
                                FourTeams.RoundRobin,
                                TwelveTeams.ThreeGroups,
                                false,
                                false,
                                TieBreaker.H2hFirst));
        Map<Integer, Long> ids = new HashMap<>(), versions = new HashMap<>();
        Map<Integer, String> statuses = new HashMap<>();
        Map<Integer, Pair> occupied = new HashMap<>();
        for (var f : plan.fixtures()) {
            ids.put(f.number(), 1000L + f.number());
            versions.put(f.number(), 1L);
            statuses.put(f.number(), f.number() == 1 ? "IN_PROGRESS" : "CREATED");
            occupied.put(f.number(), new Pair(f.home().reference(), f.away().reference()));
        }
        frame.set(
                new Frame(
                        7,
                        COMMAND,
                        TournamentResultEngine.generationFingerprint(plan),
                        plan,
                        ids,
                        List.of(),
                        occupied,
                        versions,
                        statuses,
                        Map.of(),
                        Set.of(1)));
        when(store.write(anyLong(), anyLong(), any()))
                .thenAnswer(i -> ((Function<Locked, Object>) i.getArgument(2)).apply(locked));
        when(store.read(anyLong(), anyLong(), any()))
                .thenAnswer(i -> ((Function<Locked, Object>) i.getArgument(2)).apply(locked));
        when(locked.verifiedFrame()).thenAnswer(i -> frame.get());
        when(locked.command(anyString())).thenAnswer(i -> receipts.get(i.getArgument(0)));
        when(locked.fairPlay(anyInt())).thenReturn(new int[] {0, 0});
        when(locked.readback(anyString())).thenAnswer(i -> receipts.get(i.getArgument(0)));
        doAnswer(
                        i -> {
                            int fixture = i.getArgument(1);
                            Command c = i.getArgument(2);
                            String fingerprint = i.getArgument(3);
                            Frame old = frame.get();
                            var next = new ArrayList<>(old.results());
                            Pair p = old.occupied().get(fixture);
                            next.add(
                                    new Completed(
                                            fixture,
                                            old.matchIds().get(fixture),
                                            p.home(),
                                            p.away(),
                                            new Score(c.homeScore(), c.awayScore(), 0, 0)));
                            var v = new HashMap<>(old.versions());
                            v.put(fixture, 2L);
                            var st = new HashMap<>(old.statuses());
                            st.put(fixture, "COMPLETED");
                            frame.set(
                                    new Frame(
                                            7,
                                            old.startCommandId(),
                                            old.generationFingerprint(),
                                            old.plan(),
                                            old.matchIds(),
                                            next,
                                            old.occupied(),
                                            v,
                                            st,
                                            Map.of(fixture, c.commandId()),
                                            Set.of()));
                            receipts.put(
                                    c.commandId(),
                                    new Receipt(
                                            PROTOCOL,
                                            c.commandId(),
                                            fingerprint,
                                            "7",
                                            "1001",
                                            old.startCommandId(),
                                            old.generationFingerprint(),
                                            "2"));
                            return null;
                        })
                .when(locked)
                .settleAndAssign(anyLong(), anyInt(), any(), anyString(), any());
    }

    static final String PROTOCOL = TournamentResultWorkflow.PROTOCOL;

    @Test
    void actualOrchestrationAndExactRetryUseOriginalReceiptWithPersistedState() {
        var c = new Command(COMMAND, 1, 2, 1);
        var receipt = workflow.record(8, 7, 1001, c);
        assertSame(receipt, workflow.record(8, 7, 1001, c));
        verify(locked, times(1)).settleAndAssign(anyLong(), anyInt(), any(), anyString(), any());
        assertEquals(2, workflow.read(8, 7).matches().getFirst().homeScore());
    }

    @Test
    void changedPayloadNewCommandAndStaleVersionConflict() {
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 3, 2, 1)));
        workflow.record(8, 7, 1001, new Command(COMMAND, 1, 2, 1));
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 3, 1)));
        assertThrows(
                ConflictException.class,
                () ->
                        workflow.record(
                                8, 7, 1001, new Command(UUID.randomUUID().toString(), 2, 2, 1)));
    }

    @Test
    void receiptWithoutCorrespondingResultCannotBecomeRetrySuccess() {
        var receipt = workflow.record(8, 7, 1001, new Command(COMMAND, 1, 2, 1));
        var f = frame.get();
        frame.set(
                new Frame(
                        f.tournament(),
                        f.startCommandId(),
                        f.generationFingerprint(),
                        f.plan(),
                        f.matchIds(),
                        List.of(),
                        f.occupied(),
                        f.versions(),
                        f.statuses(),
                        f.lastCommands(),
                        Set.of()));
        assertNotNull(receipt);
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 2, 1)));
    }

    @Test
    void unauthorizedActorAndMissingStorageRejectBeforeSettlement() {
        doThrow(new SecurityException()).when(locked).authorize(8);
        assertThrows(
                SecurityException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        verify(locked, never()).settleAndAssign(anyLong(), anyInt(), any(), anyString(), any());
        doThrow(new IllegalStateException()).when(store).requireVerifiedStorage();
        assertThrows(IllegalStateException.class, () -> workflow.read(8, 7));
    }

    @Test
    void missingStartProofOrFairplayRejectWithoutSyntheticDefaults() {
        var f = frame.get();
        frame.set(
                new Frame(
                        7,
                        null,
                        f.generationFingerprint(),
                        f.plan(),
                        f.matchIds(),
                        f.results(),
                        f.occupied(),
                        f.versions(),
                        f.statuses(),
                        f.lastCommands(),
                        f.recordable()));
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        frame.set(
                new Frame(
                        7,
                        f.startCommandId(),
                        "C".repeat(64),
                        f.plan(),
                        f.matchIds(),
                        f.results(),
                        f.occupied(),
                        f.versions(),
                        f.statuses(),
                        f.lastCommands(),
                        f.recordable()));
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        frame.set(f);
        when(locked.fairPlay(1)).thenReturn(null);
        assertThrows(
                ConflictException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        verify(locked, never()).settleAndAssign(anyLong(), anyInt(), any(), anyString(), any());
    }

    @Test
    void settlementExceptionAndOwningCommitExceptionNeverReturnSuccess() {
        doThrow(new IllegalStateException("injected write"))
                .when(locked)
                .settleAndAssign(anyLong(), anyInt(), any(), anyString(), any());
        assertThrows(
                IllegalStateException.class,
                () -> workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        verify(locked, never()).readback(anyString());
        var other = new TournamentResultWorkflowTest();
        doAnswer(
                        i -> {
                            Function<Locked, ?> action = i.getArgument(2);
                            action.apply(other.locked);
                            throw new IllegalStateException("commit failed");
                        })
                .when(other.store)
                .write(anyLong(), anyLong(), any());
        assertThrows(
                IllegalStateException.class,
                () -> other.workflow.record(8, 7, 1001, new Command(COMMAND, 1, 1, 0)));
        assertFalse(other.receipts.isEmpty());
    }
}
