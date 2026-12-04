package com.sporthub.domain.tournament;

import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;

class TournamentCompetitionEngineTest {
    static final Options OPTIONS =
            new Options(
                    FourTeams.Knockout, TwelveTeams.ThreeGroups, true, true, TieBreaker.H2hFirst);

    List<Entrant> teams(int n) {
        return IntStream.rangeClosed(1, n).mapToObj(i -> new Entrant(100 + i, i, i)).toList();
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32})
    void supportedFormatsAreDeterministicAndHaveExactGroupPairs(int n) {
        var input = teams(n);
        var plan = TournamentCompetitionEngine.initial(input, OPTIONS);
        var reverse = new ArrayList<>(input);
        Collections.reverse(reverse);
        assertEquals(plan, TournamentCompetitionEngine.initial(reverse, OPTIONS));
        Set<String> numbers = new HashSet<>();
        for (var f : plan.fixtures()) assertTrue(numbers.add(f.round() + ":" + f.matchNumber()));
        for (var group : plan.groups()) {
            assertEquals(
                    group.teams().size() * (group.teams().size() - 1) / 2, group.matches().size());
            Set<String> pairs = new HashSet<>();
            for (var m : group.matches()) {
                assertNotEquals(m.homeTeamId(), m.awayTeamId());
                assertTrue(
                        pairs.add(
                                Math.min(m.homeTeamId(), m.awayTeamId())
                                        + ":"
                                        + Math.max(m.homeTeamId(), m.awayTeamId())));
            }
        }
        if (plan.qualificationDeferred()) {
            var scores = new HashMap<Integer, Score>();
            plan.groups()
                    .forEach(
                            g ->
                                    g.matches()
                                            .forEach(
                                                    m ->
                                                            scores.put(
                                                                    m.id(),
                                                                    new Score(1, 0, 0, 0))));
            var next = TournamentCompetitionEngine.qualification(input, OPTIONS, scores);
            int lastGroupRound =
                    plan.fixtures().stream()
                            .mapToInt(TournamentCompetitionEngine.Fixture::round)
                            .max()
                            .orElse(0);
            assertFalse(next.isEmpty());
            assertTrue(next.stream().allMatch(f -> f.round() > lastGroupRound));
            assertTrue(
                    Collections.disjoint(
                            plan.fixtures().stream()
                                    .map(TournamentCompetitionEngine.Fixture::id)
                                    .toList(),
                            next.stream().map(TournamentCompetitionEngine.Fixture::id).toList()));
        }
    }

    @Test
    void threeTeamsPlayThreeRealMatchesWithOneRestPerTeam() {
        var s = TournamentCompetitionEngine.initial(teams(3), OPTIONS);
        assertEquals(3, s.fixtures().size());
        assertEquals(3, s.byes().size());
        assertEquals(
                3,
                s.byes().stream()
                        .map(TournamentCompetitionEngine.Bye::entrantId)
                        .distinct()
                        .count());
        assertFalse(s.qualificationDeferred());
        assertTrue(
                s.fixtures().stream()
                        .allMatch(f -> f.home().reference() > 0 && f.away().reference() > 0));
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32})
    void knockoutByesNeverCreatePhantomMatchesAndProgressionIsForward(int n) {
        var s = TournamentCompetitionEngine.knockout(teams(n));
        assertEquals(n - 1, s.fixtures().size());
        int width = Integer.highestOneBit(n - 1) * 2;
        assertEquals(width - n, s.byes().size());
        assertEquals(Integer.numberOfTrailingZeros(width), s.fixtures().getLast().round());
        Set<Long> refs = new HashSet<>();
        for (var f : s.fixtures()) {
            for (var slot : List.of(f.home(), f.away())) {
                assertTrue(slot.reference() > 0);
                if (slot.kind().equals("Winner")) assertTrue(refs.contains(slot.reference()));
                else assertTrue(teams(n).stream().anyMatch(t -> t.id() == slot.reference()));
            }
            refs.add((long) f.id());
        }
        assertEquals(s, TournamentCompetitionEngine.knockout(teams(n)));
    }

    @Test
    void qualificationRequiresActualCompleteScoresAndRejectsUnknownMatch() {
        assertThrows(
                IllegalArgumentException.class,
                () -> TournamentCompetitionEngine.qualification(teams(8), OPTIONS, Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentCompetitionEngine.qualification(
                                teams(3), OPTIONS, Map.of(999, new Score(1, 0, 0, 0))));
    }

    @Test
    void fourGroupOptionAndBronzeUseExistingContract() {
        var four =
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.FourGroups,
                        false,
                        false,
                        TieBreaker.GdFirst);
        assertEquals(4, TournamentCompetitionEngine.initial(teams(12), four).groups().size());
        assertEquals(6, TournamentCompetitionEngine.initial(teams(4), four).fixtures().size());
        var knockout = TournamentCompetitionEngine.initial(teams(4), OPTIONS);
        assertEquals(4, knockout.fixtures().size());
        assertTrue(knockout.fixtures().getLast().thirdPlace());
        assertEquals("Loser", knockout.fixtures().getLast().home().kind());
    }

    @Test
    void unsupportedAndDuplicateEntrantsReject() {
        assertThrows(
                IllegalArgumentException.class,
                () -> TournamentCompetitionEngine.initial(teams(13), OPTIONS));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentCompetitionEngine.knockout(
                                List.of(new Entrant(1, 1, 1), new Entrant(1, 2, 2))));
    }
}
