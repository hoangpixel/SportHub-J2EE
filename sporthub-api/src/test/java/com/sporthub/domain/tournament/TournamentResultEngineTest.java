package com.sporthub.domain.tournament;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.domain.tournament.TournamentResultEngine.*;

class TournamentResultEngineTest {
    static final Options OPTIONS =
            new Options(
                    FourTeams.Knockout, TwelveTeams.ThreeGroups, true, true, TieBreaker.H2hFirst);

    static TournamentStartPlan.Plan plan(int count) {
        return TournamentStartPlan.create(
                java.util.stream.IntStream.rangeClosed(1, count)
                        .mapToObj(
                                i ->
                                        new TournamentStartPlan.Entry(
                                                i, i, i, "A".repeat(64), new UUID(0, i).toString()))
                        .toList(),
                OPTIONS);
    }

    static final class State {
        final TournamentStartPlan.Plan plan;
        final Map<Integer, Long> ids = new LinkedHashMap<>();
        final Map<Integer, Pair> occupied = new HashMap<>();
        final List<Completed> completed = new ArrayList<>();

        State(int n) {
            this(plan(n));
        }

        State(TournamentStartPlan.Plan initial) {
            plan = initial;
            for (var f : plan.fixtures()) {
                ids.put(f.number(), 1000L + f.number());
                occupied.put(
                        f.number(),
                        new Pair(
                                f.home().kind().equals("Entrant") ? f.home().reference() : null,
                                f.away().kind().equals("Entrant") ? f.away().reference() : null));
            }
        }

        Projection view() {
            return TournamentResultEngine.evaluate(plan, ids, completed, occupied);
        }

        void score(int fixture, int home, int away) {
            var row =
                    view().fixtures().stream()
                            .filter(f -> f.fixture() == fixture)
                            .findFirst()
                            .orElseThrow();
            occupied.put(fixture, row.participants());
            completed.add(
                    new Completed(
                            fixture,
                            ids.get(fixture),
                            row.participants().home(),
                            row.participants().away(),
                            new Score(home, away, 0, 0)));
            var after = view();
            after.fixtures().forEach(f -> occupied.put(f.fixture(), f.participants()));
        }

        void groups() {
            for (var f : plan.fixtures())
                if (f.group() != null)
                    score(
                            f.number(),
                            (int) (f.home().reference() % 3),
                            (int) (f.away().reference() % 3));
        }
    }

    @Test
    void generationDigestMatchesActualUnchangedStartWriterEncoding() {
        var writer =
                org.mockito.Mockito.mock(
                        com.sporthubrank.persistence.TournamentStartWriter.class,
                        org.mockito.Mockito.CALLS_REAL_METHODS);
        org.springframework.test.util.ReflectionTestUtils.setField(
                writer,
                "json",
                new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        String existing =
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                        writer, "generation", plan(6));
        assertEquals(existing, TournamentResultEngine.generationFingerprint(plan(6)));
    }

    @Test
    void winDrawLossAndGoalsUseExistingScoringRules() {
        var s = new State(3);
        var fixtures = s.plan.fixtures();
        s.score(fixtures.get(0).number(), 2, 1);
        s.score(fixtures.get(1).number(), 0, 0);
        s.score(fixtures.get(2).number(), 1, 3);
        var group = s.view().groups().getFirst();
        assertTrue(group.complete());
        assertEquals(6, group.rows().stream().mapToInt(Standing::played).sum());
        assertEquals(8, group.rows().stream().mapToInt(Standing::points).sum());
        assertEquals(7, group.rows().stream().mapToLong(Standing::goalsFor).sum());
        assertEquals(7, group.rows().stream().mapToLong(Standing::goalsAgainst).sum());
        assertEquals(2, group.rows().stream().mapToInt(Standing::draws).sum());
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32})
    void actualSupportedFormatsCompleteWithoutInventingQualifiers(int n) {
        var s = new State(n);
        s.groups();
        var p = s.view();
        assertTrue(p.groups().stream().allMatch(GroupTable::complete));
        assertEquals(s.plan.qualifiers().size(), p.qualifications().size());
        assertEquals(p.qualifications().size(), new HashSet<>(p.qualifications().values()).size());
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 12})
    void alternateRoundRobinAndFourGroupOptionsUseRealQualification(int count) {
        var base = plan(count);
        var options =
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.FourGroups,
                        false,
                        false,
                        TieBreaker.GdFirst);
        var state = new State(TournamentStartPlan.create(base.entrants(), options));
        state.groups();
        assertEquals(count == 4 ? 1 : 4, state.view().groups().size());
        assertEquals(count == 4 ? 0 : 8, state.view().qualifications().size());
    }

    @Test
    void oddGroupSchedulesEveryPairOnceAndNoByeScore() {
        var s = new State(3);
        assertEquals(3, s.plan.fixtures().size());
        assertEquals(3, s.plan.byes().size());
        assertEquals(
                0, s.view().groups().getFirst().rows().stream().mapToInt(Standing::played).sum());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentResultEngine.evaluate(
                                s.plan,
                                s.ids,
                                List.of(new Completed(999, 999, 1, 2, new Score(0, 0, 0, 0))),
                                s.occupied));
    }

    @Test
    void incompleteOtherGroupPreventsAllQualification() {
        var s = new State(6);
        for (var f : s.plan.fixtures())
            if (Integer.valueOf(1).equals(f.group())) s.score(f.number(), 1, 0);
        assertTrue(s.view().groups().getFirst().complete());
        assertFalse(s.view().groups().get(1).complete());
        assertTrue(s.view().qualifications().isEmpty());
        assertTrue(
                s.view().fixtures().stream()
                        .filter(f -> f.group() == null)
                        .allMatch(
                                f ->
                                        f.participants().home() == null
                                                && f.participants().away() == null));
    }

    @Test
    void fairnessAndDrawLotRemainActualPlannerTieBreakers() {
        var s = new State(3);
        for (var f : s.plan.fixtures())
            s.completed.add(
                    new Completed(
                            f.number(),
                            s.ids.get(f.number()),
                            f.home().reference(),
                            f.away().reference(),
                            new Score(
                                    0,
                                    0,
                                    f.home().reference() == 1 ? -2 : 0,
                                    f.away().reference() == 1 ? -2 : 0)));
        var rows = s.view().groups().getFirst().rows();
        assertEquals(2, rows.getFirst().team().id());
        assertEquals(1, rows.getLast().team().id());
        for (var mode : TieBreaker.values()) {
            var existing =
                    TournamentPlanner.create(
                            s.plan.entrants().stream()
                                    .map(e -> new Entrant(e.id(), e.seed(), e.drawLot()))
                                    .toList(),
                            s.plan.options());
            var scores = new HashMap<Integer, Score>();
            s.completed.forEach(r -> scores.put(r.fixture(), r.score()));
            assertEquals(
                    TournamentPlanner.standings(existing.groups().getFirst(), scores, mode).stream()
                            .map(r -> r.team().id())
                            .toList(),
                    rows.stream().map(r -> r.team().id()).toList());
        }
    }

    @Test
    void knockoutWinnersAndLosersReachFinalAndBronze() {
        var s = new State(4);
        s.score(1, 2, 0);
        s.score(2, 0, 1);
        var rows = s.view().fixtures();
        var finalMatch =
                rows.stream().filter(f -> f.round() == 2 && !f.bronze()).findFirst().orElseThrow();
        var bronze = rows.stream().filter(FixtureState::bronze).findFirst().orElseThrow();
        assertEquals(
                Set.of(rows.get(0).winner(), rows.get(1).winner()),
                Set.of(finalMatch.participants().home(), finalMatch.participants().away()));
        assertEquals(
                Set.of(rows.get(0).loser(), rows.get(1).loser()),
                Set.of(bronze.participants().home(), bronze.participants().away()));
        s.score(finalMatch.fixture(), 1, 0);
        s.score(bronze.fixture(), 0, 1);
        assertEquals(4, s.view().fixtures().stream().filter(f -> f.score() != null).count());
    }

    @Test
    void knockoutTieRejectsWithoutWinnerGuess() {
        var s = new State(4);
        s.completed.add(
                new Completed(
                        1,
                        s.ids.get(1),
                        s.occupied.get(1).home(),
                        s.occupied.get(1).away(),
                        new Score(1, 1, 0, 0)));
        assertThrows(IllegalArgumentException.class, s::view);
    }

    @Test
    void duplicateResultForeignMatchAndCorruptStartReject() {
        var s = new State(3);
        s.score(1, 1, 0);
        s.completed.add(s.completed.getFirst());
        assertThrows(IllegalArgumentException.class, s::view);
        s.completed.removeLast();
        var old = s.completed.getFirst();
        s.completed.set(0, new Completed(old.fixture(), 999, old.home(), old.away(), old.score()));
        assertThrows(IllegalArgumentException.class, s::view);
        var bad =
                new TournamentStartPlan.Plan(
                        "FORGED",
                        s.plan.options(),
                        s.plan.entrants(),
                        s.plan.groups(),
                        s.plan.fixtures(),
                        s.plan.qualifiers(),
                        s.plan.byes());
        assertThrows(
                IllegalArgumentException.class,
                () -> TournamentResultEngine.evaluate(bad, s.ids, List.of(), s.occupied));
        assertThrows(
                IllegalArgumentException.class,
                () -> TournamentResultEngine.evaluate(null, s.ids, List.of(), s.occupied));
    }

    @Test
    void occupiedProgressionAndCompletedParticipantOverwriteReject() {
        var s = new State(4);
        s.score(1, 2, 0);
        s.score(2, 1, 0);
        int finalId =
                s.view().fixtures().stream()
                        .filter(f -> f.round() == 2 && !f.bronze())
                        .findFirst()
                        .orElseThrow()
                        .fixture();
        s.occupied.put(finalId, new Pair(999L, null));
        assertThrows(IllegalArgumentException.class, s::view);
    }
}
