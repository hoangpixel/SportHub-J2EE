package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.exception.ConflictException;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class SeasonLifecycleCoreTest {
    static final Instant START = Instant.parse("2026-11-24T08:00:00Z"),
            END = START.plusSeconds(3600),
            NOW = START.plusSeconds(1800);
    static final String HASH = "a".repeat(64);
    final Inputs store = new Inputs();
    boolean granted = true;
    int authChecks;
    boolean revokeOnSecond;
    SeasonEvidencePort.Status status = SeasonEvidencePort.Status.VERIFIED;
    boolean absentEvidence;
    boolean wrongEvidence;

    static State state(SeasonStatus status, int version, Instant proof) {
        return new State(new Season(5, 2, status, version, START, END, proof), 1, "Season", 0);
    }

    static Rank rank(long user, int rating, int matches) {
        return new Rank(
                user + 100,
                user,
                2,
                rating,
                com.sporthub.service.EloPolicy.tier(rating),
                matches,
                matches,
                0,
                0);
    }

    static Enrollment enrollment(Rank r) {
        return new Enrollment(
                5,
                2,
                r.userId(),
                r.id(),
                2,
                r.ratingPoints(),
                r.rankTier(),
                r.rankedMatches(),
                r.wins(),
                r.losses(),
                r.draws(),
                r.rankedMatches() == 0
                        ? EnrollmentSource.FRESH_START
                        : EnrollmentSource.LEGACY_CARRY_FORWARD,
                START,
                START);
    }

    void setup(SeasonStatus state) {
        store.rows =
                List.of(
                        state(
                                state,
                                state == SeasonStatus.UPCOMING
                                        ? 1
                                        : state == SeasonStatus.ACTIVE ? 2 : 3,
                                state == SeasonStatus.UPCOMING ? null : START));
        store.ranks = List.of(rank(7, -101, 3), rank(3, -1, 0));
        store.enrollments =
                state == SeasonStatus.UPCOMING
                        ? List.of()
                        : store.ranks.stream().map(SeasonLifecycleCoreTest::enrollment).toList();
    }

    SeasonLifecycleCore core(Instant now) {
        return new SeasonLifecycleCore(
                store,
                (c, id, permission) -> {
                    authChecks++;
                    return granted && !(revokeOnSecond && authChecks % 2 == 0);
                },
                new SeasonEvidencePort() {
                    @Override
                    public Evidence unboundMatches(SeasonLifecycleStore.Context c, State s) {
                        return absentEvidence
                                ? null
                                : new Evidence(
                                        status,
                                        c.sportId(),
                                        wrongEvidence ? 99 : s.season().id(),
                                        s.season().version());
                    }

                    @Override
                    public TerminalEvidence completion(SeasonLifecycleStore.Context c, State s) {
                        return new TerminalEvidence(unboundMatches(c, s), HASH, null);
                    }

                    @Override
                    public TerminalEvidence emptySeason(SeasonLifecycleStore.Context c, State s) {
                        return new TerminalEvidence(
                                unboundMatches(c, s), HASH, EmptyClassification.A);
                    }
                },
                Clock.fixed(now, ZoneOffset.UTC));
    }

    static Create request(String name, Instant start, Instant end) {
        return new Create(2, 1, name, start, end);
    }

    @Test
    void createPreparesUnpersistedUpcomingAndNormalizesIdempotency() {
        var plan =
                assertInstanceOf(
                        CreatePlan.class,
                        core(NOW).prepareCreate(request(" Season ", START, END), 9));
        assertEquals(0, plan.candidate().season().id());
        assertEquals("Season", plan.candidate().name());
        assertEquals(SeasonStatus.UPCOMING, plan.candidate().season().status());
        assertEquals(1, plan.candidate().season().version());
        assertEquals(0, plan.candidate().resultSequence());
        assertNull(plan.candidate().season().enrollmentActivatedAt());
        assertEquals(2, authChecks);
        store.rows = List.of(state(SeasonStatus.CLOSED, 4, START));
        assertEquals(
                Retry.ALREADY_EXISTS,
                assertInstanceOf(
                                Unchanged.class,
                                core(NOW)
                                        .prepareCreate(
                                                request("\u00a0Season\u0085", START, END), 9))
                        .code());
        assertThrows(
                ConflictException.class,
                () -> core(NOW).prepareCreate(request("Other", START, END), 9));
    }

    @Test
    void createRejectsInvalidInputsAndInactiveSport() {
        for (Create c :
                List.of(
                        new Create(2, 0, "S", START, END),
                        request(" ", START, END),
                        request("x".repeat(151), START, END),
                        request("S", END, START),
                        request("S", START.plusNanos(1), END)))
            assertThrows(IllegalArgumentException.class, () -> core(NOW).prepareCreate(c, 9));
        store.active = false;
        assertThrows(
                ConflictException.class,
                () -> core(NOW).prepareCreate(request("S", START, END), 9));
    }

    @Test
    void overlapIncludesClosedAndVoidedHistoryButAllowsAdjacentIntervals() {
        for (SeasonStatus s : List.of(SeasonStatus.CLOSED, SeasonStatus.VOIDED)) {
            store.rows = List.of(new State(new Season(8, 2, s, 4, START, END, START), 2, "Old", 0));
            assertThrows(
                    ConflictException.class,
                    () ->
                            core(NOW)
                                    .prepareCreate(
                                            request("S", START.minusSeconds(1), END.plusSeconds(1)),
                                            9));
            assertInstanceOf(
                    CreatePlan.class,
                    core(NOW).prepareCreate(request("S", END, END.plusSeconds(100)), 9));
        }
    }

    @Test
    void activationHalfOpenIntervalAndImmutableAscendingBaselines() {
        setup(SeasonStatus.UPCOMING);
        assertThrows(
                ConflictException.class,
                () -> core(START.minusNanos(1000)).prepareActivation(2, 5, 1, 9));
        assertThrows(ConflictException.class, () -> core(END).prepareActivation(2, 5, 1, 9));
        for (Instant time : List.of(START, END.minusNanos(1000))) {
            var plan =
                    assertInstanceOf(
                            ActivationPlan.class, core(time).prepareActivation(2, 5, 1, 9));
            assertEquals(2, plan.proposedVersion());
            assertEquals(time, plan.proposedProofAt());
            assertEquals(
                    List.of(3L, 7L), plan.baselines().stream().map(Enrollment::userId).toList());
            assertEquals(EnrollmentSource.FRESH_START, plan.baselines().get(0).enrollmentSource());
            assertEquals(
                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                    plan.baselines().get(1).enrollmentSource());
            assertEquals(-101, plan.baselines().get(1).initialRating());
            assertEquals(3, plan.baselines().get(1).baselineWins());
            assertThrows(UnsupportedOperationException.class, () -> plan.baselines().clear());
        }
        assertEquals(SeasonStatus.UPCOMING, store.rows.getFirst().season().status());
        assertNull(store.rows.getFirst().season().enrollmentActivatedAt());
        assertTrue(store.enrollments.isEmpty());
    }

    @Test
    void activationRejectsInvalidRankInventory() {
        setup(SeasonStatus.UPCOMING);
        var good = rank(7, -16, 1);
        for (List<Rank> invalid :
                List.of(
                        List.of(good, good),
                        List.of(new Rank(1, 7, 3, 0, "IRON", 0, 0, 0, 0)),
                        List.of(new Rank(1, 7, 2, -16, "BRONZE", 0, 0, 0, 0)),
                        List.of(new Rank(1, 7, 2, 0, "IRON", 1, 0, 0, 0)),
                        List.of(new Rank(0, 7, 2, 0, "IRON", 0, 0, 0, 0)),
                        List.of(new Rank(1, 7, 2, 0, "IRON", -1, -1, 0, 0)))) {
            store.ranks = invalid;
            assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        }
    }

    @Test
    void activationRejectsOtherOccupantOverlapEnrollmentsSequenceAndAudit() {
        setup(SeasonStatus.UPCOMING);
        State target = store.rows.getFirst();
        store.rows =
                List.of(
                        target,
                        new State(
                                new Season(
                                        8,
                                        2,
                                        SeasonStatus.CLOSING,
                                        3,
                                        END,
                                        END.plusSeconds(100),
                                        END),
                                2,
                                "Next",
                                0));
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        store.rows =
                List.of(
                        target,
                        new State(
                                new Season(8, 2, SeasonStatus.CLOSED, 4, START, END, START),
                                2,
                                "Old",
                                0));
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        store.rows = List.of(target);
        store.enrollments = List.of(enrollment(store.ranks.getFirst()));
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        store.enrollments = List.of();
        store.rows = List.of(new State(target.season(), 1, "Season", 1));
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        store.rows = List.of(target);
        store.audits = Set.of(SeasonStatus.ACTIVE);
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
    }

    @Test
    void unknownMissingBlockedNullOrWrongScopeMatchEvidenceCannotPrepareActivation() {
        setup(SeasonStatus.UPCOMING);
        for (SeasonEvidencePort.Status s :
                List.of(
                        SeasonEvidencePort.Status.UNKNOWN,
                        SeasonEvidencePort.Status.MISSING,
                        SeasonEvidencePort.Status.BLOCKED)) {
            status = s;
            assertInstanceOf(NotReady.class, core(NOW).prepareActivation(2, 5, 1, 9));
        }
        status = SeasonEvidencePort.Status.VERIFIED;
        absentEvidence = true;
        assertInstanceOf(NotReady.class, core(NOW).prepareActivation(2, 5, 1, 9));
        absentEvidence = false;
        wrongEvidence = true;
        assertInstanceOf(NotReady.class, core(NOW).prepareActivation(2, 5, 1, 9));
    }

    @Test
    void activeRetryRequiresCompleteBaselinesAndProofWithoutIncrement() {
        setup(SeasonStatus.ACTIVE);
        for (Integer version : Arrays.asList(null, 1, 2))
            assertEquals(
                    Retry.ALREADY_ACTIVE,
                    assertInstanceOf(Unchanged.class, core(END).prepareActivation(2, 5, version, 9))
                            .code());
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 3, 9));
        store.enrollments = List.of();
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 2, 9));
        store.rows = List.of(state(SeasonStatus.ACTIVE, 2, null));
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 2, 9));
    }

    @Test
    void closeOnlyAtEndAndMatchingBaselinesAndRetryVersion() {
        setup(SeasonStatus.ACTIVE);
        assertThrows(
                ConflictException.class,
                () -> core(END.minusNanos(1000)).prepareClosing(2, 5, 2, 9));
        var plan = assertInstanceOf(ClosingPlan.class, core(END).prepareClosing(2, 5, 2, 9));
        assertEquals(3, plan.proposedVersion());
        assertEquals(2, store.rows.getFirst().season().version());
        status = SeasonEvidencePort.Status.UNKNOWN;
        assertInstanceOf(NotReady.class, core(END).prepareClosing(2, 5, 2, 9));
        status = SeasonEvidencePort.Status.VERIFIED;
        store.enrollments = List.of();
        assertThrows(ConflictException.class, () -> core(END).prepareClosing(2, 5, 2, 9));
        setup(SeasonStatus.CLOSING);
        for (int v : List.of(2, 3))
            assertEquals(
                    Retry.ALREADY_CLOSING,
                    assertInstanceOf(Unchanged.class, core(END).prepareClosing(2, 5, v, 9)).code());
        assertThrows(ConflictException.class, () -> core(END).prepareClosing(2, 5, 1, 9));
    }

    @Test
    void closingRetryRejectsEmptyMissingExtraAndDuplicateBaselinesWithoutRepair() {
        setup(SeasonStatus.CLOSING);
        var original = store.context();
        var one = store.enrollments.getFirst();
        var two = store.enrollments.get(1);
        for (List<Enrollment> invalid :
                List.of(
                        List.<Enrollment>of(),
                        List.of(one),
                        List.of(one, two, one),
                        List.of(one, one))) {
            store.enrollments = invalid;
            var before = store.context();
            assertThrows(ConflictException.class, () -> core(END).prepareClosing(2, 5, 3, 9));
            assertEquals(before, store.context());
        }
        assertEquals(original.history(), store.rows);
        assertEquals(original.ranks(), store.ranks);
    }

    @Test
    void activeAndClosingRetriesRejectEqualCountCorruptIdentityVersionCountersAndTier() {
        for (SeasonStatus status : List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING)) {
            setup(status);
            var good = store.enrollments.getFirst();
            var other = store.enrollments.get(1);
            for (Enrollment corrupt :
                    List.of(
                            new Enrollment(
                                    5,
                                    2,
                                    good.userId(),
                                    999,
                                    2,
                                    -101,
                                    "IRON",
                                    3,
                                    3,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START),
                            new Enrollment(
                                    5,
                                    2,
                                    999,
                                    good.userSportRankId(),
                                    2,
                                    -101,
                                    "IRON",
                                    3,
                                    3,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START),
                            new Enrollment(
                                    5,
                                    2,
                                    good.userId(),
                                    good.userSportRankId(),
                                    3,
                                    -101,
                                    "IRON",
                                    3,
                                    3,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START),
                            new Enrollment(
                                    5,
                                    2,
                                    good.userId(),
                                    good.userSportRankId(),
                                    2,
                                    -101,
                                    "IRON",
                                    4,
                                    4,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START),
                            new Enrollment(
                                    5,
                                    2,
                                    good.userId(),
                                    good.userSportRankId(),
                                    2,
                                    -101,
                                    "IRON",
                                    3,
                                    2,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START),
                            new Enrollment(
                                    5,
                                    2,
                                    good.userId(),
                                    good.userSportRankId(),
                                    2,
                                    -101,
                                    "BRONZE",
                                    3,
                                    3,
                                    0,
                                    0,
                                    EnrollmentSource.LEGACY_CARRY_FORWARD,
                                    START,
                                    START))) {
                store.enrollments = List.of(corrupt, other);
                assertEquals(store.ranks.size(), store.enrollments.size());
                var before = store.context();
                assertThrows(
                        ConflictException.class,
                        () -> retry(status, status == SeasonStatus.ACTIVE ? 2 : 3));
                assertEquals(before, store.context());
            }
        }
    }

    @Test
    void persistedMissingImpreciseAndOutOfIntervalProofsAreConflictsOnRetriesAndInitialClose() {
        for (SeasonStatus status : List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING)) {
            for (Instant invalid :
                    Arrays.asList(null, START.minusNanos(1000), END, START.plusNanos(1))) {
                setup(status);
                var original = store.rows.getFirst();
                store.rows = List.of(state(status, original.season().version(), invalid));
                var before = store.context();
                assertThrows(
                        ConflictException.class, () -> retry(status, original.season().version()));
                if (status == SeasonStatus.ACTIVE)
                    assertThrows(
                            ConflictException.class, () -> core(END).prepareClosing(2, 5, 2, 9));
                assertEquals(before, store.context());
            }
        }
    }

    @Test
    void validRetryVersionsReturnOnlyUnchangedAndPreserveAllSnapshots() {
        for (SeasonStatus status : List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING)) {
            setup(status);
            var before = store.context();
            int current = store.rows.getFirst().season().version();
            for (Integer expected : Arrays.asList(null, current - 1, current)) {
                var decision = assertInstanceOf(Unchanged.class, retry(status, expected));
                assertEquals(
                        status == SeasonStatus.ACTIVE
                                ? Retry.ALREADY_ACTIVE
                                : Retry.ALREADY_CLOSING,
                        decision.code());
                assertEquals(before.history().getFirst(), decision.state());
                assertEquals(before, store.context());
            }
            assertThrows(ConflictException.class, () -> retry(status, current + 1));
            if (current > 2)
                assertThrows(ConflictException.class, () -> retry(status, current - 2));
            assertEquals(before, store.context());
        }
    }

    private Decision retry(SeasonStatus status, Integer expected) {
        return status == SeasonStatus.ACTIVE
                ? core(END).prepareActivation(2, 5, expected, 9)
                : core(END).prepareClosing(2, 5, expected, 9);
    }

    @Test
    void checkedVersionOverflowAndStaleVersionAreNotSuccess() {
        setup(SeasonStatus.UPCOMING);
        assertThrows(ConflictException.class, () -> core(NOW).prepareActivation(2, 5, 2, 9));
        store.rows = List.of(state(SeasonStatus.UPCOMING, Integer.MAX_VALUE, null));
        assertThrows(
                ArithmeticException.class,
                () -> core(NOW).prepareActivation(2, 5, Integer.MAX_VALUE, 9));
        setup(SeasonStatus.ACTIVE);
        store.rows = List.of(state(SeasonStatus.ACTIVE, Integer.MAX_VALUE, START));
        store.enrollments =
                store.ranks.stream()
                        .map(
                                r -> {
                                    var e = enrollment(r);
                                    return new Enrollment(
                                            5,
                                            2,
                                            r.userId(),
                                            r.id(),
                                            Integer.MAX_VALUE,
                                            e.initialRating(),
                                            e.initialRankTier(),
                                            e.baselineRankedMatches(),
                                            e.baselineWins(),
                                            e.baselineLosses(),
                                            e.baselineDraws(),
                                            e.enrollmentSource(),
                                            START,
                                            START);
                                })
                        .toList();
        assertThrows(
                ArithmeticException.class,
                () -> core(END).prepareClosing(2, 5, Integer.MAX_VALUE, 9));
    }

    @Test
    void clockTruncatesOnlyClockInputAndRejectsImpreciseStoredOrCommandTimes() {
        setup(SeasonStatus.UPCOMING);
        assertEquals(
                NOW,
                assertInstanceOf(
                                ActivationPlan.class,
                                core(NOW.plusNanos(999)).prepareActivation(2, 5, 1, 9))
                        .proposedProofAt());
        store.rows =
                List.of(
                        new State(
                                new Season(
                                        5,
                                        2,
                                        SeasonStatus.UPCOMING,
                                        1,
                                        START.plusNanos(1),
                                        END,
                                        null),
                                1,
                                "S",
                                0));
        assertThrows(IllegalArgumentException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
    }

    @Test
    void finalizationPreviewSortsAndFloorsNegativeOddRatingsPreservingLifetime() {
        setup(SeasonStatus.CLOSING);
        var before = List.copyOf(store.ranks);
        var preview = previewFinalization(store.context(), store.rows.getFirst());
        assertEquals(List.of(3L, 7L), preview.stream().map(s -> s.lifetime().userId()).toList());
        assertEquals(List.of(-1, -51), preview.stream().map(Standing::nextRating).toList());
        assertTrue(
                preview.stream()
                        .allMatch(
                                s ->
                                        s.matches() == 0
                                                && s.wins() == 0
                                                && s.nextTier().equals("IRON")));
        assertEquals(before, store.ranks);
        assertEquals(3, preview.get(1).lifetime().rankedMatches());
        assertThrows(UnsupportedOperationException.class, () -> preview.clear());
    }

    @Test
    void terminalCommandsRequireVerifiedEvidenceAndExplicitCommandIdentity() {
        setup(SeasonStatus.CLOSING);
        assertThrows(
                ConflictException.class,
                () ->
                        core(END.minusNanos(1000))
                                .prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        var plan =
                assertInstanceOf(
                        FinalizationPlan.class,
                        core(END).prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        assertEquals(
                List.of(-1, -51), plan.standings().stream().map(Standing::nextRating).toList());
        assertEquals(4, plan.proposedVersion());
        var voidPlan =
                assertInstanceOf(
                        VoidPlan.class, core(END).prepareVoid(2, 5, 3, 9, " Empty season ", HASH));
        assertEquals("Empty season", voidPlan.reason());

        assertInstanceOf(NotReady.class, core(END).prepareVoid(2, 5, 9, " Empty season "));
        status = SeasonEvidencePort.Status.UNKNOWN;
        assertInstanceOf(
                NotReady.class,
                core(END).prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        assertInstanceOf(NotReady.class, core(END).prepareVoid(2, 5, 9, "Reason"));
        assertInstanceOf(NotReady.class, core(END).prepareVoid(2, 5, 3, 9, "Reason", HASH));
        assertThrows(
                IllegalArgumentException.class,
                () -> core(END).prepareFinalization(2, 5, 3, 9, HASH, "yes"));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        core(END)
                                .prepareFinalization(
                                        2, 5, 3, 9, "Ｆ".repeat(64), "FINALIZE_SEASON_V1"));
        assertThrows(IllegalArgumentException.class, () -> core(END).prepareVoid(2, 5, 9, " "));
    }

    @Test
    void tiedPreviewUsesUserIdAndSubtractsBaselinesWithoutChangingLifetime() {
        setup(SeasonStatus.CLOSING);
        var a = rank(7, 101, 4);
        var b = rank(3, 101, 4);
        store.ranks = List.of(a, b);
        store.enrollments = List.of(enrollment(rank(7, 0, 1)), enrollment(rank(3, 0, 1)));
        var plan = previewFinalization(store.context(), store.rows.getFirst());
        assertEquals(List.of(3L, 7L), plan.stream().map(s -> s.lifetime().userId()).toList());
        assertEquals(List.of(1, 2), plan.stream().map(Standing::position).toList());
        assertTrue(
                plan.stream()
                        .allMatch(s -> s.matches() == 3 && s.wins() == 3 && s.nextRating() == 50));
        assertEquals(List.of(a, b), store.ranks);
    }

    @Test
    void terminalPlansRejectOverflowStaleVersionAndChangedEmptyRating() {
        setup(SeasonStatus.CLOSING);
        assertThrows(
                ConflictException.class,
                () -> core(END).prepareFinalization(2, 5, 2, 9, HASH, "FINALIZE_SEASON_V1"));
        assertThrows(
                ConflictException.class,
                () ->
                        core(END.minusNanos(1000))
                                .prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        store.ranks = List.of(rank(7, -100, 3), rank(3, -1, 0));
        assertThrows(
                ConflictException.class, () -> core(END).prepareVoid(2, 5, 3, 9, "Reason", HASH));
        setup(SeasonStatus.CLOSING);
        store.rows = List.of(state(SeasonStatus.CLOSING, Integer.MAX_VALUE, START));
        assertThrows(
                ArithmeticException.class,
                () ->
                        core(END)
                                .prepareFinalization(
                                        2, 5, Integer.MAX_VALUE, 9, HASH, "FINALIZE_SEASON_V1"));
        assertThrows(
                ArithmeticException.class,
                () -> core(END).prepareVoid(2, 5, Integer.MAX_VALUE, 9, "Reason", HASH));
    }

    @Test
    void finalizeRequiresDistinctPersistedGrantAndRevocationAlsoAppliesOnRetries() {
        setup(SeasonStatus.CLOSING);
        var onlyManage =
                new SeasonLifecycleCore(
                        store,
                        (c, actor, grant) ->
                                grant == SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS,
                        new SeasonEvidencePort() {
                            @Override
                            public Evidence unboundMatches(
                                    SeasonLifecycleStore.Context c, State s) {
                                throw new AssertionError("No evidence before authorization");
                            }

                            @Override
                            public TerminalEvidence completion(
                                    SeasonLifecycleStore.Context c, State s) {
                                throw new AssertionError("No evidence before authorization");
                            }

                            @Override
                            public TerminalEvidence emptySeason(
                                    SeasonLifecycleStore.Context c, State s) {
                                throw new AssertionError("No evidence before authorization");
                            }
                        },
                        Clock.fixed(END, ZoneOffset.UTC));
        assertThrows(
                SecurityException.class,
                () -> onlyManage.prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        setup(SeasonStatus.ACTIVE);
        granted = false;
        assertThrows(SecurityException.class, () -> core(NOW).prepareActivation(2, 5, 2, 9));
    }

    @Test
    void terminalStatesCannotTransitionOrResetAgain() {
        for (SeasonStatus s : List.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE)) {
            setup(s);
            assertThrows(ConflictException.class, () -> core(END).prepareVoid(2, 5, 9, "Reason"));
            assertThrows(
                    ConflictException.class,
                    () -> core(END).prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        }
        for (SeasonStatus s : List.of(SeasonStatus.CLOSED, SeasonStatus.VOIDED)) {
            setup(s);
            assertThrows(ConflictException.class, () -> core(END).prepareActivation(2, 5, 3, 9));
            assertThrows(ConflictException.class, () -> core(END).prepareClosing(2, 5, 3, 9));
            assertThrows(
                    ConflictException.class,
                    () -> previewFinalization(store.context(), store.rows.getFirst()));
        }
        setup(SeasonStatus.CLOSED);
        assertInstanceOf(
                NotReady.class,
                core(END).prepareFinalization(2, 5, 3, 9, HASH, "FINALIZE_SEASON_V1"));
        setup(SeasonStatus.VOIDED);
        assertInstanceOf(NotReady.class, core(END).prepareVoid(2, 5, 9, "Reason"));
    }

    @Test
    void authorizationRecheckedAndUnknownInventoryNeverMeansEmpty() {
        setup(SeasonStatus.UPCOMING);
        granted = false;
        assertThrows(SecurityException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        granted = true;
        authChecks = 0;
        revokeOnSecond = true;
        assertThrows(SecurityException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
        assertEquals(2, authChecks);
        store.authoritative = false;
        assertThrows(IllegalStateException.class, () -> core(NOW).prepareActivation(2, 5, 1, 9));
    }

    @Test
    void portFailuresAndNullProgrammerInputsPropagateWithoutReceipt() {
        setup(SeasonStatus.UPCOMING);
        store.failure = new IllegalStateException("missing schema/unknown outcome");
        assertSame(
                store.failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> core(NOW).prepareActivation(2, 5, 1, 9)));
        assertThrows(NullPointerException.class, () -> core(NOW).prepareCreate(null, 9));
        assertThrows(IllegalArgumentException.class, () -> core(NOW).prepareActivation(2, 5, 1, 0));
    }

    static final class Inputs implements SeasonLifecycleStore {
        List<State> rows = List.of();
        List<Rank> ranks = List.of();
        List<Enrollment> enrollments = List.of();
        Set<SeasonStatus> audits = Set.of();
        boolean active = true, authoritative = true;
        RuntimeException failure;

        Context context() {
            return new Context(2, active, authoritative, rows, ranks, enrollments, audits);
        }

        @Override
        public <T> T inspectLocked(long sport, Long season, Function<Context, T> inspection) {
            if (failure != null) throw failure;
            return inspection.apply(context());
        }
    }
}
