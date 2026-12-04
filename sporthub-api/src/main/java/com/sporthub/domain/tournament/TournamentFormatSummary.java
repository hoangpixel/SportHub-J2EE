package com.sporthub.domain.tournament;

import java.util.stream.IntStream;
import com.sporthub.domain.tournament.TournamentPlanner.*;

public record TournamentFormatSummary(
        String kind, int teamCount, int groups, int initialMatches, boolean qualificationRequired) {
    public static TournamentFormatSummary describe(int count, Options options) {
        var indices = IntStream.range(0, count).mapToObj(i -> new Entrant(i + 1L, i, i)).toList();
        var structure = TournamentCompetitionEngine.initial(indices, options);
        String kind =
                structure.groups().isEmpty()
                        ? "KNOCKOUT"
                        : structure.groups().size() > 1
                                ? "GROUPS_THEN_KNOCKOUT"
                                : structure.qualificationDeferred()
                                        ? "ROUND_ROBIN_WITH_PLAYOFFS"
                                        : "ROUND_ROBIN";
        return new TournamentFormatSummary(
                kind,
                count,
                structure.groups().size(),
                structure.fixtures().size(),
                structure.qualificationDeferred());
    }
}
