package com.sporthub.domain.tournament;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TournamentPlannerTest {
    static Options options =
            new Options(
                    FourTeams.Knockout, TwelveTeams.ThreeGroups, false, false, TieBreaker.H2hFirst);

    static List<Entrant> teams(int count) {
        return IntStream.range(0, count).mapToObj(i -> new Entrant(i + 1, i, i)).toList();
    }

    static Map<Integer, Score> draws(Plan p) {
        var s = new HashMap<Integer, Score>();
        p.groups().forEach(g -> g.matches().forEach(m -> s.put(m.id(), new Score(0, 0, 0, 0))));
        return s;
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32})
    void supportedPlansHaveAllTeamsUniquePairsDeterministicQualifiedBrackets(int n) {
        var plan = TournamentPlanner.create(teams(n), options);
        var reversed = new ArrayList<>(teams(n));
        Collections.reverse(reversed);
        assertEquals(plan, TournamentPlanner.create(reversed, options));
        if (n != 4) assertEquals(n, plan.groups().stream().mapToInt(g -> g.teams().size()).sum());
        for (var group : plan.groups()) {
            assertEquals(
                    group.teams().size() * (group.teams().size() - 1) / 2, group.matches().size());
            var pairs = new HashSet<String>();
            for (var m : group.matches()) {
                assertNotEquals(m.homeTeamId(), m.awayTeamId());
                assertTrue(
                        pairs.add(
                                Math.min(m.homeTeamId(), m.awayTeamId())
                                        + ":"
                                        + Math.max(m.homeTeamId(), m.awayTeamId())));
            }
        }
        var knockout = TournamentPlanner.advance(plan, draws(plan));
        int expected = n <= 5 ? (n == 4 ? 3 : 0) : n <= 8 ? 4 : n <= 12 ? 3 : n == 16 ? 7 : 15;
        assertEquals(expected, knockout.size());
        var entrants = new HashSet<Long>();
        for (var node : knockout) {
            assertNotEquals(node.home(), node.away());
            for (var slot : List.of(node.home(), node.away()))
                if (slot.kind().equals("Entrant")) assertTrue(entrants.add(slot.reference()));
        }
    }

    @Test
    void threeTeamsEachPlayTwiceAndFourTeamsCanUseRoundRobin() {
        var p = TournamentPlanner.create(teams(3), options);
        assertEquals(3, p.groups().getFirst().matches().size());
        for (var t : teams(3))
            assertEquals(
                    2,
                    p.groups().getFirst().matches().stream()
                            .filter(m -> m.homeTeamId() == t.id() || m.awayTeamId() == t.id())
                            .count());
        var rr =
                TournamentPlanner.create(
                        teams(4),
                        new Options(
                                FourTeams.RoundRobin,
                                TwelveTeams.ThreeGroups,
                                false,
                                false,
                                TieBreaker.H2hFirst));
        assertEquals(6, rr.groups().getFirst().matches().size());
        assertTrue(TournamentPlanner.advance(rr, draws(rr)).isEmpty());
    }

    @Test
    void optionalFinalThirdAndTwelveFourGroups() {
        var p =
                TournamentPlanner.create(
                        teams(5),
                        new Options(
                                FourTeams.Knockout,
                                TwelveTeams.ThreeGroups,
                                true,
                                true,
                                TieBreaker.H2hFirst));
        assertEquals(10, p.groups().getFirst().matches().size());
        assertEquals(2, TournamentPlanner.advance(p, draws(p)).size());
        var twelve =
                TournamentPlanner.create(
                        teams(12),
                        new Options(
                                FourTeams.Knockout,
                                TwelveTeams.FourGroups,
                                false,
                                false,
                                TieBreaker.H2hFirst));
        assertEquals(4, twelve.groups().size());
        assertEquals(7, TournamentPlanner.advance(twelve, draws(twelve)).size());
    }

    @Test
    void invalidCountsDuplicatesAndIncompleteScoresFailClosed() {
        for (int n : List.of(0, 1, 2, 13, 15, 17, 23, 25, 33))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> TournamentPlanner.create(teams(n), options));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentPlanner.create(
                                List.of(
                                        new Entrant(1, 0, 0),
                                        new Entrant(1, 1, 1),
                                        new Entrant(3, 2, 2)),
                                options));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentPlanner.create(
                                List.of(
                                        new Entrant(1, 0, 0),
                                        new Entrant(2, 1, 0),
                                        new Entrant(3, 2, 2)),
                                options));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentPlanner.advance(
                                TournamentPlanner.create(teams(3), options), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new Score(-1, 0, 0, 0));
    }

    @Test
    void standingsUsePointsHeadToHeadFairPlayAndFixedLots() {
        var p = TournamentPlanner.create(teams(3), options);
        var scores = draws(p);
        assertEquals(
                List.of(1L, 2L, 3L),
                TournamentPlanner.standings(p.groups().getFirst(), scores, TieBreaker.H2hFirst)
                        .stream()
                        .map(r -> r.team().id())
                        .toList());
        for (var m : p.groups().getFirst().matches())
            scores.put(
                    m.id(),
                    new Score(m.homeTeamId() == 3 ? 2 : 0, m.awayTeamId() == 3 ? 2 : 0, 0, 0));
        var ranked = TournamentPlanner.standings(p.groups().getFirst(), scores, TieBreaker.GdFirst);
        assertEquals(3, ranked.getFirst().team().id());
        assertEquals(6, ranked.getFirst().points());
        assertThrows(UnsupportedOperationException.class, () -> p.groups().clear());
    }

    @Test
    void twentyFourKeepsReferenceGroupOrderForTopEightAndRanksBestThirds() {
        var p = TournamentPlanner.create(teams(24), options);
        var scores = draws(p);
        var nodes = TournamentPlanner.advance(p, scores);
        assertEquals(15, nodes.size());
        var firstRound = nodes.stream().filter(n -> n.round() == 1).toList();
        assertEquals(8, firstRound.size());
        var expectedTop = new ArrayList<Long>();
        for (var group : p.groups())
            expectedTop.add(
                    TournamentPlanner.standings(group, scores, TieBreaker.H2hFirst)
                            .getFirst()
                            .team()
                            .id());
        expectedTop.add(
                TournamentPlanner.standings(p.groups().get(0), scores, TieBreaker.H2hFirst)
                        .get(1)
                        .team()
                        .id());
        expectedTop.add(
                TournamentPlanner.standings(p.groups().get(1), scores, TieBreaker.H2hFirst)
                        .get(1)
                        .team()
                        .id());
        assertEquals(expectedTop, firstRound.stream().map(n -> n.home().reference()).toList());
        for (var node : firstRound) {
            var homeGroup =
                    p.groups().stream()
                            .filter(
                                    g ->
                                            g.teams().stream()
                                                    .anyMatch(
                                                            t -> t.id() == node.home().reference()))
                            .findFirst()
                            .orElseThrow();
            assertFalse(
                    homeGroup.teams().stream().anyMatch(t -> t.id() == node.away().reference()));
        }
    }

    @Test
    void ownerThreeTeamContractAlwaysHasExactlyThreeMatches() {
        var p =
                TournamentPlanner.create(
                        teams(3),
                        new Options(
                                FourTeams.Knockout,
                                TwelveTeams.ThreeGroups,
                                true,
                                true,
                                TieBreaker.H2hFirst));
        assertEquals(3, p.groups().getFirst().matches().size());
        assertTrue(TournamentPlanner.advance(p, draws(p)).isEmpty());
    }

    @Test
    void headToHeadAndGoalDifferenceModesActuallyProduceDifferentOrders() {
        var p =
                TournamentPlanner.create(
                        teams(4),
                        new Options(
                                FourTeams.RoundRobin,
                                TwelveTeams.ThreeGroups,
                                false,
                                false,
                                TieBreaker.H2hFirst));
        var g = p.groups().getFirst();
        var scores = new HashMap<Integer, Score>();
        for (var m : g.matches()) {
            long a = Math.min(m.homeTeamId(), m.awayTeamId()),
                    b = Math.max(m.homeTeamId(), m.awayTeamId());
            long winner = a == 1 && b == 3 ? 3 : a == 3 && b == 4 ? 4 : a;
            int goals = (a == 1 && b == 3) || (a == 2 && b >= 3) ? 5 : 1;
            scores.put(
                    m.id(),
                    new Score(
                            m.homeTeamId() == winner ? goals : 0,
                            m.awayTeamId() == winner ? goals : 0,
                            0,
                            0));
        }
        assertEquals(
                1,
                TournamentPlanner.standings(g, scores, TieBreaker.H2hFirst).getFirst().team().id());
        assertEquals(
                2,
                TournamentPlanner.standings(g, scores, TieBreaker.GdFirst).getFirst().team().id());
    }

    @Test
    void fairPlayPrecedesFixedDrawLotsWhenSportResultsAreEqual() {
        var p = TournamentPlanner.create(teams(3), options);
        var g = p.groups().getFirst();
        var scores = new HashMap<Integer, Score>();
        for (var m : g.matches())
            scores.put(
                    m.id(),
                    new Score(0, 0, m.homeTeamId() == 2 ? 0 : -1, m.awayTeamId() == 2 ? 0 : -1));
        assertEquals(
                List.of(2L, 1L, 3L),
                TournamentPlanner.standings(g, scores, TieBreaker.H2hFirst).stream()
                        .map(r -> r.team().id())
                        .toList());
    }

    @Test
    void capacityOptionsPruneOnlyUnreachableSettingsWhileActualCountSelectsEffectivePlan() {
        var source =
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.FourGroups,
                        true,
                        true,
                        TieBreaker.GdFirst);
        assertEquals(
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.ThreeGroups,
                        false,
                        false,
                        TieBreaker.GdFirst),
                source.forCapacity(4));
        assertEquals(
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.ThreeGroups,
                        true,
                        true,
                        TieBreaker.GdFirst),
                source.forCapacity(8));
        assertEquals(source, source.forCapacity(16));
        for (int n : List.of(3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32)) {
            var p = TournamentPlanner.create(teams(n), source);
            assertEquals(n == 5, p.options().hasFinal());
            assertEquals(n == 5, p.options().hasThirdPlace());
            assertEquals(
                    n == 12 ? TwelveTeams.FourGroups : TwelveTeams.ThreeGroups,
                    p.options().twelveTeams());
        }
        for (int n : List.of(0, 2, 13, 14, 15, 17, 33))
            assertThrows(IllegalArgumentException.class, () -> source.forCapacity(n));
    }

    @Test
    void legacyFourAndTwelveModesRemainSupportedAndRelevantChoicesRemainDistinct() {
        var ko =
                TournamentPlanner.create(
                        teams(4),
                        new Options(
                                FourTeams.Knockout,
                                TwelveTeams.FourGroups,
                                true,
                                true,
                                TieBreaker.GdFirst));
        assertEquals(4, ko.bracket().size());
        assertEquals(TieBreaker.H2hFirst, ko.options().tieBreaker());
        var rr =
                TournamentPlanner.create(
                        teams(4),
                        new Options(
                                FourTeams.RoundRobin,
                                TwelveTeams.ThreeGroups,
                                false,
                                false,
                                TieBreaker.GdFirst));
        assertEquals(6, rr.groups().getFirst().matches().size());
        assertEquals(TieBreaker.GdFirst, rr.options().tieBreaker());
        assertEquals(3, TournamentPlanner.create(teams(12), options).groups().size());
        assertEquals(
                4,
                TournamentPlanner.create(
                                teams(12),
                                new Options(
                                        FourTeams.Knockout,
                                        TwelveTeams.FourGroups,
                                        false,
                                        false,
                                        TieBreaker.H2hFirst))
                        .groups()
                        .size());
    }
}
