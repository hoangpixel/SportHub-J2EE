package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.time.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.enums.MatchResult;
import com.sporthub.service.EloPolicy;

class GroupDrawLifecycleTest {
    final CoordinatedCompletionPrerequisitesTest previous =
            new CoordinatedCompletionPrerequisitesTest();
    final ProductionMatchCoordinatorIntegrationTest f = previous.f;
    TournamentStartPlan.Plan plan;
    TournamentStartPlan.Fixture target;
    TournamentStartWriter.Result receipt;
    String command = "00000000-0000-4000-8000-000000000041", digest, intent, stage = "GROUP";
    boolean corruptDigest, missing, corruptMembers, corruptSources;

    @BeforeEach
    void setup() throws Exception {
        previous.setup();
        plan =
                TournamentStartPlan.create(
                        List.of(
                                new TournamentStartPlan.Entry(
                                        901,
                                        1,
                                        1,
                                        "B".repeat(64),
                                        f.receipts.get(901L).commandId()),
                                new TournamentStartPlan.Entry(
                                        902,
                                        2,
                                        2,
                                        "B".repeat(64),
                                        f.receipts.get(902L).commandId()),
                                new TournamentStartPlan.Entry(
                                        903,
                                        3,
                                        3,
                                        "B".repeat(64),
                                        "00000000-0000-4000-8000-000000000043")),
                        new Options(
                                FourTeams.RoundRobin,
                                TwelveTeams.ThreeGroups,
                                false,
                                false,
                                TieBreaker.H2hFirst));
        target =
                plan.fixtures().stream()
                        .filter(x -> x.home().reference() == 901 && x.away().reference() == 902)
                        .findFirst()
                        .orElseThrow();
        f.match.getRound().setId(600L + target.round());
        f.match.getRound().setRoundNumber(target.round());
        f.match.setMatchNumber(target.matchNumber());
        digest = TournamentResultEngine.generationFingerprint(plan);
        intent =
                SeasonRegistrationProtocol.digest(
                        List.of(TournamentStartWriter.PROTOCOL, command, 99L, 4L, 1L));
        var groups =
                plan.groups().stream()
                        .map(
                                g ->
                                        new TournamentStartWriter.GroupRow(
                                                g.number(),
                                                g.name(),
                                                g.entries().stream()
                                                        .map(Object::toString)
                                                        .toList()))
                        .toList();
        var rounds =
                plan.fixtures().stream()
                        .map(x -> x.round())
                        .distinct()
                        .map(r -> new TournamentStartWriter.RoundRow(Long.toString(600L + r), r))
                        .toList();
        var fixtures =
                plan.fixtures().stream()
                        .map(
                                x ->
                                        new TournamentStartWriter.FixtureRow(
                                                x.number() == target.number()
                                                        ? "9"
                                                        : Long.toString(1000L + x.number()),
                                                x.number(),
                                                x.round(),
                                                x.matchNumber(),
                                                x.group(),
                                                x.thirdPlace()))
                        .toList();
        var sources = new ArrayList<TournamentStartWriter.SourceRow>();
        for (var x : plan.fixtures()) {
            sources.add(
                    new TournamentStartWriter.SourceRow(
                            x.number(),
                            "TEAM1",
                            "Entrant",
                            Long.toString(x.home().reference()),
                            null,
                            null));
            sources.add(
                    new TournamentStartWriter.SourceRow(
                            x.number(),
                            "TEAM2",
                            "Entrant",
                            Long.toString(x.away().reference()),
                            null,
                            null));
        }
        receipt =
                new TournamentStartWriter.Result(
                        TournamentStartWriter.PROTOCOL,
                        command,
                        "4",
                        "2",
                        intent,
                        digest,
                        f.now.minusSeconds(30),
                        plan.options(),
                        plan.entrants().stream()
                                .map(
                                        e ->
                                                new TournamentStartWriter.EntrantRow(
                                                        Long.toString(e.id()),
                                                        e.seed(),
                                                        e.drawLot(),
                                                        e.rosterFingerprint(),
                                                        e.materializationCommandId()))
                                .toList(),
                        groups,
                        rounds,
                        fixtures,
                        plan.qualifiers(),
                        sources);
        Query header = mock(Query.class, RETURNS_SELF),
                members = mock(Query.class, RETURNS_SELF),
                slots = mock(Query.class, RETURNS_SELF);
        when(header.getResultList())
                .thenAnswer(
                        i ->
                                missing
                                        ? List.of()
                                        : Collections.singletonList(
                                                new Object[] {
                                                    4L,
                                                    901L,
                                                    902L,
                                                    f.match.getRound().getId(),
                                                    f.match.getMatchNumber(),
                                                    2L,
                                                    5L,
                                                    target.number(),
                                                    target.round(),
                                                    1L,
                                                    stage,
                                                    0L,
                                                    command,
                                                    99L,
                                                    1L,
                                                    2L,
                                                    corruptDigest ? "C".repeat(64) : digest,
                                                    intent,
                                                    "FROZEN",
                                                    TournamentStartWriter.PROTOCOL,
                                                    TournamentStartPlan.ALGORITHM,
                                                    new ObjectMapper()
                                                            .findAndRegisterModules()
                                                            .writeValueAsString(receipt),
                                                    5L,
                                                    java.sql.Timestamp.from(receipt.startedAt()),
                                                    text(f.match.getActualStartAt())
                                                }));
        when(members.getResultList())
                .thenAnswer(i -> corruptMembers ? List.of(901L, 902L) : List.of(901L, 902L, 903L));
        when(slots.getResultList())
                .thenAnswer(
                        i ->
                                List.of(
                                        new Object[] {
                                            "TEAM1",
                                            "Entrant",
                                            corruptSources ? 999L : 901L,
                                            null,
                                            null
                                        },
                                        new Object[] {"TEAM2", "Entrant", 902L, null, null}));
        doReturn(header)
                .when(f.target)
                .createNativeQuery(startsWith("SELECT m.tournament_id,m.tournament_team1_id"));
        doReturn(members)
                .when(f.target)
                .createNativeQuery(
                        startsWith("SELECT entry_id FROM tournament_start_group_members"));
        doReturn(slots).when(f.target).createNativeQuery(startsWith("SELECT slot,kind,entry_id"));
    }

    @AfterEach
    void cleanup() {
        previous.cleanup();
    }

    MatchResultRequest draw() {
        return new MatchResultRequest(1, 1, List.of(7L), List.of(8L));
    }

    Object settle() {
        return previous.execute(draw(), () -> {}, () -> {});
    }

    <T> T owned(java.util.function.Supplier<T> work) {
        var tx = new TransactionTemplate(f.manager);
        tx.setIsolationLevel(2);
        return tx.execute(status -> work.get());
    }

    @Test
    void equalGroupDrawRecordsNoWinnerAndExactlyOneDrawPerActualPlayer() {
        settle();
        assertNull(f.match.getWinnerTournamentTeam());
        assertEquals("COMPLETED", f.match.getStatus());
        assertEquals(2, f.persistedParticipants.size());
        for (var r : f.currentRanks.values()) {
            assertEquals(1, r.getRankedMatches());
            assertEquals(1, r.getDraws());
            assertEquals(0, r.getWins());
            assertEquals(0, r.getLosses());
            assertEquals(0, r.getRatingPoints());
        }
        assertTrue(
                f.persistedParticipants.stream()
                        .allMatch(
                                p ->
                                        p.getResult() == MatchResult.DRAW
                                                && p.getRatingChange() == 0));
        verify(f.jpaTx, times(1)).commit();
        assertThrows(RuntimeException.class, this::settle);
        assertEquals(2, f.persistedParticipants.size());
        assertEquals(1, f.currentRanks.get(7L).getDraws());
    }

    @Test
    void unequalLiveRatingsUseExistingNonzeroDrawFormula() {
        f.currentRanks.get(7L).setRatingPoints(300);
        f.currentRanks.get(7L).setRankTier(EloPolicy.tier(300));
        f.currentRanks.get(8L).setRatingPoints(500);
        f.currentRanks.get(8L).setRankTier(EloPolicy.tier(500));
        settle();
        assertEquals(308, f.currentRanks.get(7L).getRatingPoints());
        assertEquals(492, f.currentRanks.get(8L).getRatingPoints());
        assertEquals(
                Set.of(8, -8),
                new HashSet<>(
                        f.persistedParticipants.stream().map(p -> p.getRatingChange()).toList()));
    }

    @Test
    void knockoutStageOrMissingImmutableStartDoesNotAuthorizeTie() {
        stage = "KNOCKOUT";
        assertThrows(RuntimeException.class, this::settle);
        stage = "GROUP";
        missing = true;
        assertThrows(RuntimeException.class, this::settle);
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void matchCannotPredateItsImmutableStartCapture() {
        f.match.setActualStartAt(
                java.time.LocalDateTime.ofInstant(
                        receipt.startedAt().minusSeconds(1), java.time.ZoneOffset.UTC));
        assertThrows(RuntimeException.class, this::settle);
        assertTrue(f.persistedParticipants.isEmpty());
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void alteredGenerationMembersAndSourcesRejectBeforeSettlement() {
        corruptDigest = true;
        assertThrows(RuntimeException.class, this::settle);
        corruptDigest = false;
        corruptMembers = true;
        assertThrows(RuntimeException.class, this::settle);
        corruptMembers = false;
        corruptSources = true;
        assertThrows(RuntimeException.class, this::settle);
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void corruptDrawCountersAndOutcomeCannotEscapeOwningCommit() {
        assertThrows(
                RuntimeException.class,
                () -> previous.execute(draw(), () -> {}, () -> f.currentRanks.get(7L).setDraws(0)));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void drawHistoryTamperAndCallbackErrorPropagate() {
        assertThrows(
                RuntimeException.class,
                () ->
                        previous.execute(
                                draw(),
                                () -> {},
                                () ->
                                        f.persistedParticipants
                                                .getFirst()
                                                .setResult(MatchResult.LOSS)));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void invalidActualPlayerStillCannotDraw() {
        assertThrows(
                RuntimeException.class,
                () ->
                        previous.execute(
                                new MatchResultRequest(1, 1, List.of(8L), List.of(7L)),
                                () -> {},
                                () -> {}));
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void callbackFailureAfterDrawSettlementNeverCommits() {
        assertThrows(
                RuntimeException.class,
                () ->
                        previous.execute(
                                draw(),
                                () -> {},
                                () -> {
                                    throw new IllegalStateException(
                                            "injected draw command failure");
                                }));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void actualInventoryQueryIsBalancedAndDrawRequiresProofNotJustNullWinner() {
        settle();
        var captured = new ArrayList<String>();
        Query q = mock(Query.class, RETURNS_SELF);
        when(q.getResultList())
                .thenAnswer(
                        i ->
                                Collections.singletonList(
                                        new Object[] {
                                            9L,
                                            2L,
                                            5L,
                                            2,
                                            1L,
                                            JpaMatchSeasonCoordinator.POLICY,
                                            "COMPLETED",
                                            f.match.getResultEnteredAt(),
                                            f.match.getRatingProcessedAt(),
                                            f.match.getActualStartAt(),
                                            1,
                                            1,
                                            null,
                                            2L,
                                            0L,
                                            1L,
                                            1L
                                        }));
        doAnswer(
                        i -> {
                            captured.add(i.getArgument(0));
                            return q;
                        })
                .when(f.target)
                .createNativeQuery(startsWith("SELECT m.id,t.sport_id"));
        owned(
                () -> {
                    var state =
                            new SeasonLifecyclePolicy.State(
                                    new Season(
                                            5,
                                            2,
                                            SeasonStatus.ACTIVE,
                                            2,
                                            f.now.minusSeconds(1800),
                                            f.now.plusSeconds(1800),
                                            f.now.minusSeconds(1800)),
                                    1,
                                    "Season",
                                    1);
                    assertEquals(
                            SeasonEvidencePort.Status.VERIFIED,
                            f.evidence.unboundMatches(context(state, 0), state).status());
                    return null;
                });
        String sql = captured.getFirst();
        int depth = 0;
        boolean quoted = false;
        for (char c : sql.toCharArray()) {
            if (c == 39) quoted = !quoted;
            else if (!quoted && c == '(') depth++;
            else if (!quoted && c == ')') {
                depth--;
                assertTrue(depth >= 0);
            }
        }
        assertEquals(0, depth);
        assertTrue(sql.contains("BINARY p.result<>'DRAW'"));
        assertTrue(sql.contains("BINARY p.result NOT IN ('WIN','LOSS')"));
        assertTrue(sql.contains("m.winner_tournament_team_id IS NULL"));
    }

    @Test
    void originalPublicMatchPathStillRejectsTieEvenWhenGroupStorageExists() {
        assertThrows(
                IllegalArgumentException.class, () -> f.service.complete(9L, draw(), "recorder"));
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void groupDrawReplayNeedsProofAndRejectsForgedWinnerDeltaOrCounters() {
        settle();
        owned(
                () -> {
                    var proof = new GroupMatchEvidence(f.em).verify(9, 2, 5);
                    var season =
                            new Season(
                                    5,
                                    2,
                                    SeasonStatus.CLOSING,
                                    3,
                                    f.now.minusSeconds(1800),
                                    f.now.plusSeconds(1800),
                                    f.now.minusSeconds(1800));
                    var state = new SeasonLifecyclePolicy.State(season, 1, "Season", 1);
                    var context = context(state, 0);
                    var matches = Collections.singletonList(canonical());
                    var participants = participants();
                    assertTrue(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context, state, matches, participants, Map.of(9L, proof)));
                    assertFalse(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context, state, matches, participants, Map.of()));
                    Object[] forged = canonical();
                    forged[14] = 0L;
                    assertFalse(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context,
                                    state,
                                    Collections.singletonList(forged),
                                    participants,
                                    Map.of(9L, proof)));
                    var bad = new ArrayList<>(participants);
                    bad.getFirst()[4] = "WIN";
                    assertFalse(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context, state, matches, bad, Map.of(9L, proof)));
                    var wrongDelta = participants();
                    wrongDelta.getFirst()[6] = 1;
                    wrongDelta.getFirst()[7] = 1;
                    assertFalse(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context, state, matches, wrongDelta, Map.of(9L, proof)));
                    assertFalse(
                            JpaSeasonMatchEvidence.replaysRatedPolicy(
                                    context(state, 1),
                                    state,
                                    matches,
                                    participants(),
                                    Map.of(9L, proof)));
                    return null;
                });
    }

    @Test
    void inventoryAllowsOnlyVerifiedGroupDrawAndRetainsOriginalFailClosedDefault() {
        settle();
        owned(
                () -> {
                    var proof = new GroupMatchEvidence(f.em).verify(9, 2, 5);
                    var season =
                            new Season(
                                    5,
                                    2,
                                    SeasonStatus.ACTIVE,
                                    2,
                                    f.now.minusSeconds(1800),
                                    f.now.plusSeconds(1800),
                                    f.now.minusSeconds(1800));
                    var state = new SeasonLifecyclePolicy.State(season, 1, "Season", 1);
                    var rows =
                            Collections.singletonList(
                                    new Object[] {
                                        9L,
                                        2L,
                                        5L,
                                        2,
                                        1L,
                                        JpaMatchSeasonCoordinator.POLICY,
                                        "COMPLETED",
                                        f.match.getResultEnteredAt(),
                                        f.match.getRatingProcessedAt(),
                                        f.match.getActualStartAt(),
                                        1,
                                        1,
                                        null,
                                        2L,
                                        0L,
                                        1L,
                                        1L
                                    });
                    assertEquals(
                            SeasonEvidencePort.Status.BLOCKED,
                            JpaSeasonMatchEvidence.inventory(context(state, 0), state, rows));
                    assertEquals(
                            SeasonEvidencePort.Status.VERIFIED,
                            JpaSeasonMatchEvidence.inventory(
                                    context(state, 0), state, rows, Map.of(9L, proof)));
                    return null;
                });
    }

    @Test
    void actualSeasonCompletionPortRecognizesDrawAndRejectsCorruptCounters() {
        settle();
        doAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Query q = mock(Query.class, RETURNS_SELF);
                            when(q.getResultList())
                                    .thenAnswer(
                                            i ->
                                                    sql.contains("DATE_FORMAT")
                                                            ? Collections.singletonList(canonical())
                                                            : Collections.singletonList(
                                                                    new Object[] {
                                                                        9L,
                                                                        2L,
                                                                        5L,
                                                                        2,
                                                                        1L,
                                                                        JpaMatchSeasonCoordinator
                                                                                .POLICY,
                                                                        "COMPLETED",
                                                                        f.match
                                                                                .getResultEnteredAt(),
                                                                        f.match
                                                                                .getRatingProcessedAt(),
                                                                        f.match.getActualStartAt(),
                                                                        1,
                                                                        1,
                                                                        null,
                                                                        2L,
                                                                        0L,
                                                                        1L,
                                                                        1L
                                                                    }));
                            return q;
                        })
                .when(f.target)
                .createNativeQuery(startsWith("SELECT m.id,t.sport_id"));
        rows(
                "SELECT p.user_id,COUNT",
                () ->
                        List.of(
                                new Object[] {7L, 1L, 0L, 0L, 1L, 0L},
                                new Object[] {8L, 1L, 0L, 0L, 1L, 0L}));
        rows(
                "SELECT p.user_id,p.rating_before",
                () ->
                        f.persistedParticipants.stream()
                                .map(
                                        p ->
                                                new Object[] {
                                                    p.getUser().getId(),
                                                    p.getRatingBefore(),
                                                    p.getRatingChange(),
                                                    p.getRatingAfter(),
                                                    p.getRankTierBefore(),
                                                    p.getRankTierAfter()
                                                })
                                .toList());
        rows("SELECT p.id,p.match_id", this::participants);
        Query audits = mock(Query.class, RETURNS_SELF);
        when(audits.getSingleResult()).thenReturn(2L);
        doReturn(audits)
                .when(f.target)
                .createNativeQuery(startsWith("SELECT COUNT(*) FROM rank_season_lifecycle_audits"));
        owned(
                () -> {
                    var state =
                            new SeasonLifecyclePolicy.State(
                                    new Season(
                                            5,
                                            2,
                                            SeasonStatus.CLOSING,
                                            3,
                                            f.now.minusSeconds(1800),
                                            f.now.plusSeconds(1800),
                                            f.now.minusSeconds(1800)),
                                    1,
                                    "Season",
                                    1);
                    var accepted = f.evidence.completion(context(state, 0), state);
                    assertEquals(SeasonEvidencePort.Status.VERIFIED, accepted.scope().status());
                    assertNotNull(accepted.fingerprint());
                    assertEquals(
                            SeasonEvidencePort.Status.BLOCKED,
                            f.evidence.completion(context(state, 1), state).scope().status());
                    return null;
                });
    }

    void rows(String prefix, java.util.function.Supplier<List<Object[]>> data) {
        Query q = mock(Query.class, RETURNS_SELF);
        when(q.getResultList()).thenAnswer(i -> data.get());
        doReturn(q).when(f.target).createNativeQuery(startsWith(prefix));
    }

    Object[] canonical() {
        return new Object[] {
            9L,
            2L,
            5L,
            2,
            1L,
            JpaMatchSeasonCoordinator.POLICY,
            "COMPLETED",
            text(f.match.getActualStartAt()),
            text(f.match.getActualEndAt()),
            text(f.match.getResultEnteredAt()),
            text(f.match.getRatingProcessedAt()),
            99L,
            1,
            1,
            null,
            901L,
            902L
        };
    }

    static String text(java.time.LocalDateTime t) {
        return t.toString().replace('T', ' ');
    }

    List<Object[]> participants() {
        return f.persistedParticipants.stream()
                .map(
                        p ->
                                new Object[] {
                                    p.getId(),
                                    9L,
                                    p.getUser().getId(),
                                    p.getTournamentTeamId(),
                                    p.getResult().name(),
                                    p.getRatingBefore(),
                                    p.getRatingChange(),
                                    p.getRatingAfter(),
                                    p.getRankTierBefore(),
                                    p.getRankTierAfter()
                                })
                .toList();
    }

    SeasonLifecycleStore.Context context(SeasonLifecyclePolicy.State state, int corrupt) {
        return new SeasonLifecycleStore.Context(
                2,
                true,
                true,
                List.of(state),
                f.currentRanks.values().stream()
                        .map(
                                r ->
                                        new Rank(
                                                r.getId(),
                                                r.getUser().getId(),
                                                2,
                                                r.getRatingPoints(),
                                                r.getRankTier(),
                                                r.getRankedMatches(),
                                                r.getWins(),
                                                r.getLosses(),
                                                r.getDraws() + corrupt))
                        .toList(),
                f.currentRanks.values().stream()
                        .map(
                                r ->
                                        new Enrollment(
                                                5,
                                                2,
                                                r.getUser().getId(),
                                                r.getId(),
                                                2,
                                                0,
                                                "IRON",
                                                0,
                                                0,
                                                0,
                                                0,
                                                EnrollmentSource.FRESH_START,
                                                f.now.minusSeconds(1800),
                                                f.now.minusSeconds(1800)))
                        .toList(),
                Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE, SeasonStatus.CLOSING));
    }
}
