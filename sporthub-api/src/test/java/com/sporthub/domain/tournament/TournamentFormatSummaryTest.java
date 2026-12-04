package com.sporthub.domain.tournament;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TournamentFormatSummaryTest {
    @ParameterizedTest
    @CsvSource({
        "3,Knockout,ThreeGroups,ROUND_ROBIN,1,3",
        "4,RoundRobin,ThreeGroups,ROUND_ROBIN,1,6",
        "4,Knockout,ThreeGroups,KNOCKOUT,0,3",
        "6,Knockout,ThreeGroups,GROUPS_THEN_KNOCKOUT,2,6",
        "8,Knockout,ThreeGroups,GROUPS_THEN_KNOCKOUT,2,12",
        "12,Knockout,ThreeGroups,GROUPS_THEN_KNOCKOUT,3,18",
        "12,Knockout,FourGroups,GROUPS_THEN_KNOCKOUT,4,12"
    })
    void describesSameShapeAsPlannerPreviewAndStart(
            int n, FourTeams four, TwelveTeams twelve, String kind, int groups, int matches) {
        var options = new Options(four, twelve, false, false, TieBreaker.H2hFirst);
        var summary = TournamentFormatSummary.describe(n, options);
        assertEquals(kind, summary.kind());
        assertEquals(groups, summary.groups());
        assertEquals(matches, summary.initialMatches());
        var entrants = IntStream.range(0, n).mapToObj(i -> new Entrant(i + 1, i, i)).toList();
        var preview = TournamentPlanner.create(entrants, options);
        assertEquals(groups, preview.groups().size());
        assertEquals(
                matches,
                preview.groups().stream().mapToInt(g -> g.matches().size()).sum()
                        + preview.bracket().size());
        var entries =
                IntStream.range(0, n)
                        .mapToObj(
                                i ->
                                        new TournamentStartPlan.Entry(
                                                i + 1, i, i, "A".repeat(64), "original-" + i))
                        .toList();
        var start = TournamentStartPlan.create(entries, options);
        assertEquals(groups, start.groups().size());
        if (!summary.qualificationRequired()) assertEquals(matches, start.fixtures().size());
        else
            assertEquals(matches, start.fixtures().stream().filter(f -> f.group() != null).count());
    }
}
