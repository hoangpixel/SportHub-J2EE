package com.sporthub.domain.tournament;

import java.util.*;
import java.util.stream.*;

public final class TournamentPlanner {
    private TournamentPlanner() {}

    public enum FourTeams {
        RoundRobin,
        Knockout
    }

    public enum TwelveTeams {
        ThreeGroups,
        FourGroups
    }

    public enum TieBreaker {
        H2hFirst,
        GdFirst
    }

    public record Options(
            FourTeams fourTeams,
            TwelveTeams twelveTeams,
            boolean hasFinal,
            boolean hasThirdPlace,
            TieBreaker tieBreaker) {
        public Options {
            Objects.requireNonNull(fourTeams);
            Objects.requireNonNull(twelveTeams);
            Objects.requireNonNull(tieBreaker);
        }

        public Options forCapacity(int capacity) {
            if (!supports(capacity)) throw new IllegalArgumentException("UNSUPPORTED_TEAM_COUNT");
            return new Options(
                    capacity >= 4 ? fourTeams : FourTeams.Knockout,
                    capacity >= 12 ? twelveTeams : TwelveTeams.ThreeGroups,
                    capacity >= 5 && hasFinal,
                    (capacity >= 5 || capacity == 4 && fourTeams == FourTeams.Knockout)
                            && hasThirdPlace,
                    tieBreaker);
        }

        public Options forTeamCount(int count) {
            if (!supports(count)) throw new IllegalArgumentException("UNSUPPORTED_TEAM_COUNT");
            boolean knockout = count == 4 && fourTeams == FourTeams.Knockout;
            return new Options(
                    count == 4 ? fourTeams : FourTeams.Knockout,
                    count == 12 ? twelveTeams : TwelveTeams.ThreeGroups,
                    count == 5 && hasFinal,
                    (count == 5 || knockout) && hasThirdPlace,
                    knockout ? TieBreaker.H2hFirst : tieBreaker);
        }
    }

    public record Entrant(long id, int seed, int drawLot) {
        public Entrant {
            if (id <= 0 || seed < 0 || drawLot < 0)
                throw new IllegalArgumentException("INVALID_ENTRANT");
        }
    }

    public record Match(int id, int round, long homeTeamId, long awayTeamId, String group) {}

    public record Group(String name, List<Entrant> teams, List<Match> matches) {
        public Group {
            teams = List.copyOf(teams);
            matches = List.copyOf(matches);
        }
    }

    public record Slot(String kind, long reference) {}

    public record Node(int id, int round, Slot home, Slot away, boolean thirdPlace) {}

    public record Plan(List<Group> groups, List<Node> bracket, Options options) {
        public Plan {
            groups = List.copyOf(groups);
            bracket = List.copyOf(bracket);
        }
    }

    public record Score(int home, int away, int homeFairPlay, int awayFairPlay) {
        public Score {
            if (home < 0 || away < 0 || homeFairPlay > 0 || awayFairPlay > 0)
                throw new IllegalArgumentException("INVALID_GROUP_SCORE");
        }
    }

    public record Standing(
            Entrant team,
            int played,
            int wins,
            int draws,
            int losses,
            long goalsFor,
            long goalsAgainst,
            long fairPlay) {
        public int points() {
            return 3 * wins + draws;
        }

        public long goalDifference() {
            return goalsFor - goalsAgainst;
        }
    }

    public static boolean supports(int n) {
        return n >= 3 && n <= 12 || n == 16 || n == 24 || n == 32;
    }

    public static Plan create(List<Entrant> input, Options options) {
        if (input == null || options == null || !supports(input.size()))
            throw new IllegalArgumentException("UNSUPPORTED_TEAM_COUNT");
        options = options.forTeamCount(input.size());
        var teams =
                input.stream()
                        .sorted(
                                Comparator.comparingInt(Entrant::seed)
                                        .thenComparingLong(Entrant::id))
                        .toList();
        if (teams.stream().map(Entrant::id).distinct().count() != teams.size()
                || teams.stream().map(Entrant::drawLot).distinct().count() != teams.size())
            throw new IllegalArgumentException("DUPLICATE_ENTRANTS_OR_DRAW_LOTS");
        if (teams.size() == 4 && options.fourTeams() == FourTeams.Knockout)
            return new Plan(
                    List.of(),
                    bracket(
                            List.of(teams.get(0), teams.get(3), teams.get(1), teams.get(2)),
                            1,
                            options.hasThirdPlace()),
                    options);
        int count =
                teams.size() <= 5
                        ? 1
                        : teams.size() <= 8
                                ? 2
                                : teams.size() == 12
                                                && options.twelveTeams() == TwelveTeams.FourGroups
                                        ? 4
                                        : teams.size() <= 12 ? 3 : teams.size() / 4;
        var buckets = new ArrayList<List<Entrant>>();
        for (int i = 0; i < count; i++) buckets.add(new ArrayList<>());
        for (int i = 0; i < teams.size(); i++) {
            int group = i % count;
            if (i / count % 2 != 0) group = count - 1 - group;
            buckets.get(group).add(teams.get(i));
        }
        var groups = new ArrayList<Group>();
        int id = 1;
        for (int i = 0; i < count; i++) {
            String name = "Group " + (char) ('A' + i);
            var roster = buckets.get(i);
            var rotation = new ArrayList<Long>(roster.stream().map(Entrant::id).toList());
            if (rotation.size() % 2 != 0) rotation.add(null);
            var matches = new ArrayList<Match>();
            for (int round = 1; round < rotation.size(); round++) {
                for (int j = 0; j < rotation.size() / 2; j++) {
                    Long home = rotation.get(j), away = rotation.get(rotation.size() - 1 - j);
                    if (home != null && away != null)
                        matches.add(new Match(id++, round, home, away, name));
                }
                rotation.add(1, rotation.removeLast());
            }
            groups.add(new Group(name, roster, matches));
        }
        return new Plan(groups, List.of(), options);
    }

    public static List<Standing> standings(
            Group group, Map<Integer, Score> scores, TieBreaker mode) {
        var played = group.matches().stream().filter(m -> scores.containsKey(m.id())).toList();
        var all = group.teams().stream().map(t -> calculate(t, played, scores)).toList();
        var result = new ArrayList<Standing>();
        for (int points :
                all.stream()
                        .map(Standing::points)
                        .distinct()
                        .sorted(Comparator.reverseOrder())
                        .toList()) {
            var tied = all.stream().filter(s -> s.points() == points).toList();
            var ids = tied.stream().map(s -> s.team().id()).collect(Collectors.toSet());
            var hMatches =
                    played.stream()
                            .filter(
                                    m ->
                                            ids.contains(m.homeTeamId())
                                                    && ids.contains(m.awayTeamId()))
                            .toList();
            var h = new HashMap<Long, Standing>();
            for (var s : tied) h.put(s.team().id(), calculate(s.team(), hMatches, scores));
            Comparator<Standing> compare =
                    mode == TieBreaker.GdFirst
                            ? Comparator.comparingLong(Standing::goalDifference).reversed()
                            : Comparator.comparingInt((Standing s) -> h.get(s.team().id()).points())
                                    .reversed();
            if (mode == TieBreaker.GdFirst)
                compare =
                        compare.thenComparing(
                                Comparator.comparingInt(
                                                (Standing s) -> h.get(s.team().id()).points())
                                        .reversed());
            compare =
                    compare.thenComparing(
                                    Comparator.comparingLong(
                                                    (Standing s) ->
                                                            h.get(s.team().id()).goalDifference())
                                            .reversed())
                            .thenComparing(
                                    Comparator.comparingLong(
                                                    (Standing s) -> h.get(s.team().id()).goalsFor())
                                            .reversed());
            if (mode == TieBreaker.H2hFirst)
                compare =
                        compare.thenComparing(
                                Comparator.comparingLong(Standing::goalDifference).reversed());
            result.addAll(
                    tied.stream()
                            .sorted(
                                    compare.thenComparing(
                                                    Comparator.comparingLong(Standing::goalsFor)
                                                            .reversed())
                                            .thenComparing(
                                                    Comparator.comparingLong(Standing::fairPlay)
                                                            .reversed())
                                            .thenComparingInt(s -> s.team().drawLot())
                                            .thenComparingLong(s -> s.team().id()))
                            .toList());
        }
        return List.copyOf(result);
    }

    private static Standing calculate(Entrant t, List<Match> matches, Map<Integer, Score> scores) {
        int w = 0, d = 0, l = 0;
        long gf = 0, ga = 0, fp = 0;
        for (var m : matches) {
            boolean home = m.homeTeamId() == t.id();
            if (!home && m.awayTeamId() != t.id()) continue;
            var s = Objects.requireNonNull(scores.get(m.id()));
            int a = home ? s.home() : s.away(), b = home ? s.away() : s.home();
            if (a > b) w++;
            else if (a == b) d++;
            else l++;
            gf += a;
            ga += b;
            fp += home ? s.homeFairPlay() : s.awayFairPlay();
        }
        return new Standing(t, w + d + l, w, d, l, gf, ga, fp);
    }

    public static List<Node> advance(Plan plan, Map<Integer, Score> scores) {
        if (plan.groups().isEmpty()) return plan.bracket();
        if (plan.groups().stream()
                .flatMap(g -> g.matches().stream())
                .anyMatch(m -> !scores.containsKey(m.id())))
            throw new IllegalArgumentException("ALL_GROUP_RESULTS_REQUIRED");
        var ranked =
                plan.groups().stream()
                        .map(g -> standings(g, scores, plan.options().tieBreaker()))
                        .toList();
        int size = ranked.stream().mapToInt(List::size).sum(),
                next =
                        plan.groups().stream()
                                        .flatMap(g -> g.matches().stream())
                                        .mapToInt(Match::id)
                                        .max()
                                        .orElse(0)
                                + 1;
        if (ranked.size() == 1) {
            var nodes = new ArrayList<Node>();
            var r = ranked.getFirst();
            if (size == 5 && plan.options().hasFinal())
                nodes.add(
                        new Node(
                                next++,
                                1,
                                entrant(r.get(0).team()),
                                entrant(r.get(1).team()),
                                false));
            if (size == 5 && plan.options().hasThirdPlace())
                nodes.add(
                        new Node(
                                next, 1, entrant(r.get(2).team()), entrant(r.get(3).team()), true));
            return List.copyOf(nodes);
        }
        if (ranked.size() == 2)
            return bracket(
                    List.of(
                            ranked.get(0).get(0).team(),
                            ranked.get(1).get(1).team(),
                            ranked.get(1).get(0).team(),
                            ranked.get(0).get(1).team()),
                    next,
                    true);
        var winners = new ArrayList<>(ranked.stream().map(r -> r.get(0).team()).toList());
        if (ranked.size() == 3) {
            var runner = bestPlaced(plan, ranked, scores, 2, 1).getFirst();
            int
                    same =
                            IntStream.range(0, ranked.size())
                                    .filter(i -> ranked.get(i).get(1).team().id() == runner.id())
                                    .findFirst()
                                    .orElseThrow(),
                    opponent = (same + 1) % winners.size();
            var pairing = new ArrayList<Entrant>();
            pairing.add(winners.get(opponent));
            pairing.add(runner);
            for (int i = 0; i < winners.size(); i++) if (i != opponent) pairing.add(winners.get(i));
            return bracket(pairing, next, false);
        }
        var opponents = new ArrayList<>(ranked.stream().map(r -> r.get(1).team()).toList());
        if (size == 24) {
            opponents.addAll(bestPlaced(plan, ranked, scores, 3, 4));
            winners.addAll(opponents.subList(0, 2));
            opponents = new ArrayList<>(opponents.subList(2, opponents.size()));
        }
        var groupByTeam = new HashMap<Long, String>();
        for (var g : plan.groups()) for (var t : g.teams()) groupByTeam.put(t.id(), g.name());
        var pairs = new ArrayList<Entrant>();
        if (!pair(0, winners, opponents, new boolean[opponents.size()], pairs, groupByTeam))
            throw new IllegalArgumentException("QUALIFIERS_CANNOT_PAIR");
        return bracket(pairs, next, false);
    }

    private static List<Entrant> bestPlaced(
            Plan plan,
            List<List<Standing>> ranked,
            Map<Integer, Score> scores,
            int position,
            int count) {
        int comparable = plan.groups().stream().mapToInt(g -> g.teams().size()).min().orElseThrow();
        var rows = new ArrayList<Standing>();
        for (int i = 0; i < ranked.size(); i++) {
            var ids =
                    ranked.get(i).subList(0, comparable).stream()
                            .map(s -> s.team().id())
                            .collect(Collectors.toSet());
            rows.add(
                    calculate(
                            ranked.get(i).get(position - 1).team(),
                            plan.groups().get(i).matches().stream()
                                    .filter(
                                            m ->
                                                    ids.contains(m.homeTeamId())
                                                            && ids.contains(m.awayTeamId()))
                                    .toList(),
                            scores));
        }
        return rows.stream()
                .sorted(
                        Comparator.comparingInt(Standing::points)
                                .reversed()
                                .thenComparing(
                                        Comparator.comparingLong(Standing::goalDifference)
                                                .reversed())
                                .thenComparing(
                                        Comparator.comparingLong(Standing::goalsFor).reversed())
                                .thenComparing(
                                        Comparator.comparingLong(Standing::fairPlay).reversed())
                                .thenComparingInt(s -> s.team().drawLot())
                                .thenComparingLong(s -> s.team().id()))
                .limit(count)
                .map(Standing::team)
                .toList();
    }

    private static boolean pair(
            int i,
            List<Entrant> top,
            List<Entrant> opponents,
            boolean[] used,
            List<Entrant> pairs,
            Map<Long, String> group) {
        if (i == top.size()) return true;
        for (int offset = 1; offset <= opponents.size(); offset++) {
            int j = (i + offset) % opponents.size();
            if (used[j] || group.get(top.get(i).id()).equals(group.get(opponents.get(j).id())))
                continue;
            used[j] = true;
            pairs.add(top.get(i));
            pairs.add(opponents.get(j));
            if (pair(i + 1, top, opponents, used, pairs, group)) return true;
            pairs.removeLast();
            pairs.removeLast();
            used[j] = false;
        }
        return false;
    }

    private static Slot entrant(Entrant t) {
        return new Slot("Entrant", t.id());
    }

    private static List<Node> bracket(List<Entrant> teams, int id, boolean third) {
        var nodes = new ArrayList<Node>();
        List<Slot> slots = teams.stream().map(TournamentPlanner::entrant).toList();
        for (int round = 1; slots.size() > 1; round++) {
            var winners = new ArrayList<Slot>();
            for (int i = 0; i < slots.size() / 2; i++) {
                var n = new Node(id++, round, slots.get(2 * i), slots.get(2 * i + 1), false);
                nodes.add(n);
                winners.add(new Slot("Winner", n.id()));
            }
            if (third && winners.size() == 1)
                nodes.add(
                        new Node(
                                id++,
                                round,
                                new Slot("Loser", slots.get(0).reference()),
                                new Slot("Loser", slots.get(1).reference()),
                                true));
            slots = winners;
        }
        return List.copyOf(nodes);
    }
}
