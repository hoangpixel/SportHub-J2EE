package com.sporthub.domain.tournament;

import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;

class TournamentStartPlanTest {
    Options options =
            new Options(
                    FourTeams.Knockout, TwelveTeams.ThreeGroups, true, true, TieBreaker.H2hFirst);

    List<TournamentStartPlan.Entry> entries(int n) {
        return IntStream.rangeClosed(1, n)
                .mapToObj(
                        i ->
                                new TournamentStartPlan.Entry(
                                        100 + i,
                                        i,
                                        i,
                                        "A".repeat(64),
                                        String.format("00000000-0000-4000-8000-%012d", i)))
                .toList();
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32})
    void fullInitialTopologyIncludesUnresolvedQualificationWithoutFakeEntrants(int n) {
        var plan = TournamentStartPlan.create(entries(n), options);
        assertEquals(plan, TournamentStartPlan.create(entries(n), options));
        assertEquals(n, plan.entrants().size());
        Map<Integer, TournamentStartPlan.Fixture> seen = new HashMap<>();
        Set<Integer> used = new HashSet<>();
        for (var f : plan.fixtures()) {
            assertNull(seen.put(f.number(), f));
            for (var slot : List.of(f.home(), f.away()))
                if (Set.of("Winner", "Loser").contains(slot.kind()))
                    assertTrue(seen.get((int) slot.reference()).round() < f.round());
                else if (slot.kind().equals("Qualification"))
                    assertTrue(used.add((int) slot.reference()));
                else assertTrue(plan.entrants().stream().anyMatch(e -> e.id() == slot.reference()));
        }
        assertEquals(
                new HashSet<>(
                        plan.qualifiers().stream()
                                .map(TournamentStartPlan.Qualifier::number)
                                .toList()),
                used);
        assertEquals(
                n,
                plan.groups().isEmpty()
                        ? n
                        : plan.groups().stream().mapToInt(g -> g.entries().size()).sum());
    }

    @Test
    void bronzeReferencesActualSemifinalLosersAndQualificationRulesRetainGroupIdentity() {
        var four = TournamentStartPlan.create(entries(4), options);
        assertTrue(four.fixtures().getLast().thirdPlace());
        assertEquals("Loser", four.fixtures().getLast().home().kind());
        var six = TournamentStartPlan.create(entries(6), options);
        assertEquals(
                List.of(1, 2, 2, 1),
                six.qualifiers().stream().map(TournamentStartPlan.Qualifier::group).toList());
        assertEquals(
                "ALGORITHM_SLOT",
                TournamentStartPlan.create(entries(24), options).qualifiers().getFirst().kind());
    }

    @Test
    void fiveTeamBronzeWithoutFinalDoesNotCreateUnusedQualifiers() {
        var p =
                TournamentStartPlan.create(
                        entries(5),
                        new Options(
                                FourTeams.Knockout,
                                TwelveTeams.ThreeGroups,
                                false,
                                true,
                                TieBreaker.H2hFirst));
        assertEquals(
                List.of(3, 4),
                p.qualifiers().stream().map(TournamentStartPlan.Qualifier::number).toList());
    }

    @Test
    void noUnfrozenOrDuplicateEntrants() {
        var entries = new ArrayList<>(entries(3));
        entries.set(0, new TournamentStartPlan.Entry(101, 1, 1, "lowercase", "missing"));
        assertThrows(
                IllegalArgumentException.class, () -> TournamentStartPlan.create(entries, options));
    }
}
