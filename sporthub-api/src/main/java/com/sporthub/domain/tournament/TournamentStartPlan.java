package com.sporthub.domain.tournament;

import java.util.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;

public final class TournamentStartPlan {
    public static final String ALGORITHM = "COMPETITION_V1";

    public record Entry(
            long id,
            int seed,
            int drawLot,
            String rosterFingerprint,
            String materializationCommandId) {}

    public record Group(int number, String name, List<Long> entries) {
        public Group {
            entries = List.copyOf(entries);
        }
    }

    public record Qualifier(
            int number, String kind, Integer group, Integer placement, Integer algorithmSlot) {}

    public record Fixture(
            int number,
            int round,
            int matchNumber,
            Integer group,
            boolean thirdPlace,
            Slot home,
            Slot away) {}

    public record Plan(
            String algorithm,
            Options options,
            List<Entry> entrants,
            List<Group> groups,
            List<Fixture> fixtures,
            List<Qualifier> qualifiers,
            List<TournamentCompetitionEngine.Bye> byes) {
        public Plan {
            entrants = List.copyOf(entrants);
            groups = List.copyOf(groups);
            fixtures = List.copyOf(fixtures);
            qualifiers = List.copyOf(qualifiers);
            byes = List.copyOf(byes);
        }
    }

    private TournamentStartPlan() {}

    public static Plan create(List<Entry> input, Options options) {
        var entries =
                input.stream()
                        .sorted(Comparator.comparingInt(Entry::seed).thenComparingLong(Entry::id))
                        .toList();
        if (entries.stream()
                .anyMatch(
                        e ->
                                e.rosterFingerprint() == null
                                        || !e.rosterFingerprint().matches("[0-9A-F]{64}")
                                        || e.materializationCommandId() == null))
            throw new IllegalArgumentException("FROZEN_ENTRY_REQUIRED");
        var actual = entries.stream().map(e -> new Entrant(e.id(), e.seed(), e.drawLot())).toList();
        var initial = TournamentCompetitionEngine.initial(actual, options);
        var groups = new ArrayList<Group>();
        for (var g : initial.groups())
            groups.add(
                    new Group(
                            groups.size() + 1,
                            g.name(),
                            g.teams().stream().map(Entrant::id).toList()));
        var fixtures = new ArrayList<Fixture>();
        for (var f : initial.fixtures())
            fixtures.add(
                    new Fixture(
                            f.id(),
                            f.round(),
                            f.matchNumber(),
                            f.group() == null
                                    ? null
                                    : groups.stream()
                                            .filter(g -> g.name().equals(f.group()))
                                            .findFirst()
                                            .orElseThrow()
                                            .number(),
                            f.thirdPlace(),
                            f.home(),
                            f.away()));
        var qualifiers = new ArrayList<Qualifier>();
        int id = fixtures.stream().mapToInt(Fixture::number).max().orElse(0) + 1,
                offset = fixtures.stream().mapToInt(Fixture::round).max().orElse(0);
        Options resolved = options.forTeamCount(entries.size());
        if (initial.qualificationDeferred()) {
            if (groups.size() == 1) {
                if (resolved.hasFinal())
                    qualifiers.addAll(
                            List.of(
                                    new Qualifier(1, "GROUP_PLACE", 1, 1, null),
                                    new Qualifier(2, "GROUP_PLACE", 1, 2, null)));
                if (resolved.hasThirdPlace())
                    qualifiers.addAll(
                            List.of(
                                    new Qualifier(3, "GROUP_PLACE", 1, 3, null),
                                    new Qualifier(4, "GROUP_PLACE", 1, 4, null)));
                int number = 1;
                if (resolved.hasFinal())
                    fixtures.add(
                            new Fixture(
                                    id++,
                                    offset + 1,
                                    number++,
                                    null,
                                    false,
                                    new Slot("Qualification", 1),
                                    new Slot("Qualification", 2)));
                if (resolved.hasThirdPlace())
                    fixtures.add(
                            new Fixture(
                                    id,
                                    offset + 1,
                                    number,
                                    null,
                                    true,
                                    new Slot("Qualification", 3),
                                    new Slot("Qualification", 4)));
            } else {
                int count = groups.size() <= 3 ? 4 : groups.size() == 4 ? 8 : 16;
                if (groups.size() == 2) {
                    qualifiers.addAll(
                            List.of(
                                    new Qualifier(1, "GROUP_PLACE", 1, 1, null),
                                    new Qualifier(2, "GROUP_PLACE", 2, 2, null),
                                    new Qualifier(3, "GROUP_PLACE", 2, 1, null),
                                    new Qualifier(4, "GROUP_PLACE", 1, 2, null)));
                } else
                    for (int i = 1; i <= count; i++)
                        qualifiers.add(new Qualifier(i, "ALGORITHM_SLOT", null, null, i));
                List<Slot> slots =
                        qualifiers.stream()
                                .map(q -> new Slot("Qualification", q.number()))
                                .toList();
                for (int round = 1; slots.size() > 1; round++) {
                    var next = new ArrayList<Slot>();
                    int number = 1;
                    for (int i = 0; i < slots.size(); i += 2) {
                        fixtures.add(
                                new Fixture(
                                        id,
                                        offset + round,
                                        number++,
                                        null,
                                        false,
                                        slots.get(i),
                                        slots.get(i + 1)));
                        next.add(new Slot("Winner", id++));
                    }
                    if (groups.size() == 2 && slots.size() == 2)
                        fixtures.add(
                                new Fixture(
                                        id++,
                                        offset + round,
                                        number,
                                        null,
                                        true,
                                        new Slot("Loser", slots.get(0).reference()),
                                        new Slot("Loser", slots.get(1).reference())));
                    slots = next;
                }
            }
        }
        return new Plan(ALGORITHM, resolved, entries, groups, fixtures, qualifiers, initial.byes());
    }
}
