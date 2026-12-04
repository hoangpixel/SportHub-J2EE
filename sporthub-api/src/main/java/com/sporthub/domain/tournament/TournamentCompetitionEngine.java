package com.sporthub.domain.tournament;

import java.util.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;

public final class TournamentCompetitionEngine {
    private TournamentCompetitionEngine() {}

    public record Fixture(
            int id,
            int round,
            int matchNumber,
            String group,
            Slot home,
            Slot away,
            boolean thirdPlace) {}

    public record Bye(int round, String group, long entrantId) {}

    public record Structure(
            List<Group> groups,
            List<Fixture> fixtures,
            List<Bye> byes,
            boolean qualificationDeferred) {
        public Structure {
            groups = List.copyOf(groups);
            fixtures = List.copyOf(fixtures);
            byes = List.copyOf(byes);
        }
    }

    public static Structure initial(List<Entrant> entrants, Options options) {
        if (entrants != null && entrants.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("INVALID_ENTRANT");
        Plan plan = TournamentPlanner.create(entrants, options);
        var fixtures = new ArrayList<Fixture>();
        var byes = new ArrayList<Bye>();
        var numbers = new HashMap<Integer, Integer>();
        for (Group group : plan.groups()) {
            for (var match : group.matches())
                fixtures.add(
                        new Fixture(
                                match.id(),
                                match.round(),
                                numbers.merge(match.round(), 1, Integer::sum),
                                group.name(),
                                new Slot("Entrant", match.homeTeamId()),
                                new Slot("Entrant", match.awayTeamId()),
                                false));
            if (group.teams().size() % 2 != 0)
                for (int round = 1; round <= group.teams().size(); round++) {
                    int current = round;
                    var playing = new HashSet<Long>();
                    group.matches().stream()
                            .filter(m -> m.round() == current)
                            .forEach(
                                    m -> {
                                        playing.add(m.homeTeamId());
                                        playing.add(m.awayTeamId());
                                    });
                    for (var entrant : group.teams())
                        if (!playing.contains(entrant.id()))
                            byes.add(new Bye(round, group.name(), entrant.id()));
                }
        }
        fixtures.addAll(nodes(plan.bracket(), 0));
        boolean deferred =
                plan.groups().size() > 1
                        || entrants.size() == 5
                                && (plan.options().hasFinal() || plan.options().hasThirdPlace());
        return new Structure(plan.groups(), fixtures, byes, deferred);
    }

    public static List<Fixture> qualification(
            List<Entrant> entrants, Options options, Map<Integer, Score> scores) {
        Plan plan = TournamentPlanner.create(entrants, options);
        Set<Integer> expected = new HashSet<>();
        plan.groups().forEach(g -> g.matches().forEach(m -> expected.add(m.id())));
        if (scores == null
                || !expected.equals(scores.keySet())
                || scores.values().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("EXACT_GROUP_RESULTS_REQUIRED");
        int offset =
                plan.groups().stream()
                        .flatMap(g -> g.matches().stream())
                        .mapToInt(Match::round)
                        .max()
                        .orElse(0);
        return nodes(TournamentPlanner.advance(plan, scores), offset);
    }

    private static List<Fixture> nodes(List<Node> nodes, int offset) {
        var numbers = new HashMap<Integer, Integer>();
        return nodes.stream()
                .map(
                        n ->
                                new Fixture(
                                        n.id(),
                                        n.round() + offset,
                                        numbers.merge(n.round() + offset, 1, Integer::sum),
                                        null,
                                        n.home(),
                                        n.away(),
                                        n.thirdPlace()))
                .toList();
    }

    public static Structure knockout(List<Entrant> entrants) {
        if (entrants == null
                || entrants.size() < 2
                || entrants.size() > 32
                || entrants.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("INVALID_KNOCKOUT_ENTRANTS");
        var teams =
                entrants.stream()
                        .sorted(
                                Comparator.comparingInt(Entrant::seed)
                                        .thenComparingLong(Entrant::id))
                        .toList();
        if (teams.stream().map(Entrant::id).distinct().count() != teams.size()
                || teams.stream().map(Entrant::drawLot).distinct().count() != teams.size())
            throw new IllegalArgumentException("DUPLICATE_ENTRANTS_OR_DRAW_LOTS");
        int size = 2;
        while (size < teams.size()) size *= 2;
        List<Integer> positions = new ArrayList<>(List.of(1, 2));
        for (int width = 4; width <= size; width *= 2) {
            var next = new ArrayList<Integer>();
            for (int seed : positions) {
                next.add(seed);
                next.add(width + 1 - seed);
            }
            positions = next;
        }
        var slots = new ArrayList<Slot>();
        for (int seed : positions)
            slots.add(seed <= teams.size() ? new Slot("Entrant", teams.get(seed - 1).id()) : null);
        var fixtures = new ArrayList<Fixture>();
        var byes = new ArrayList<Bye>();
        int id = 1;
        for (int round = 1; slots.size() > 1; round++) {
            var next = new ArrayList<Slot>();
            int number = 1;
            for (int i = 0; i < slots.size(); i += 2) {
                Slot home = slots.get(i), away = slots.get(i + 1);
                if (home == null || away == null) {
                    Slot existing = home == null ? away : home;
                    if (existing == null) throw new IllegalStateException("EMPTY_KNOCKOUT_PAIR");
                    next.add(existing);
                    byes.add(new Bye(round, null, existing.reference()));
                } else {
                    fixtures.add(new Fixture(id, round, number++, null, home, away, false));
                    next.add(new Slot("Winner", id++));
                }
            }
            slots = next;
        }
        return new Structure(List.of(), fixtures, byes, false);
    }
}
