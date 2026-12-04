package com.sporthub.domain.tournament;

import java.util.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;

public final class TournamentResultEngine {
    private TournamentResultEngine() {}

    public static String generationFingerprint(TournamentStartPlan.Plan plan) {
        try {
            return SeasonRegistrationProtocol.digest(
                    List.of(
                            TournamentStartPlan.ALGORITHM,
                            new com.fasterxml.jackson.databind.ObjectMapper()
                                    .findAndRegisterModules()
                                    .writeValueAsString(plan)));
        } catch (Exception rejected) {
            throw new IllegalArgumentException("INVALID_START_GENERATION");
        }
    }

    public record Pair(Long home, Long away) {}

    public record Completed(int fixture, long matchId, long home, long away, Score score) {}

    public record GroupTable(int number, String name, boolean complete, List<Standing> rows) {
        public GroupTable {
            rows = List.copyOf(rows);
        }
    }

    public record FixtureState(
            int fixture,
            long matchId,
            int round,
            Integer group,
            boolean bronze,
            Pair participants,
            Score score,
            Long winner,
            Long loser) {}

    public record Projection(
            List<GroupTable> groups,
            List<FixtureState> fixtures,
            Map<Integer, Long> qualifications) {
        public Projection {
            groups = List.copyOf(groups);
            fixtures = List.copyOf(fixtures);
            qualifications = Map.copyOf(qualifications);
        }
    }

    public static Projection evaluate(
            TournamentStartPlan.Plan frozen,
            Map<Integer, Long> identities,
            List<Completed> completed,
            Map<Integer, Pair> occupied) {
        require(
                frozen != null && identities != null && completed != null && occupied != null,
                "START_PROVENANCE_REQUIRED");
        require(
                frozen.equals(TournamentStartPlan.create(frozen.entrants(), frozen.options())),
                "ALTERED_START_STRUCTURE");
        require(
                frozen.entrants().stream().allMatch(e -> canonical(e.materializationCommandId())),
                "MATERIALIZATION_RECEIPT_REQUIRED");
        var fixtures = new HashMap<Integer, TournamentStartPlan.Fixture>();
        for (var f : frozen.fixtures())
            require(fixtures.put(f.number(), f) == null, "DUPLICATE_FIXTURE");
        require(
                identities.keySet().equals(fixtures.keySet())
                        && occupied.keySet().equals(fixtures.keySet())
                        && identities.values().stream().allMatch(n -> n != null && n > 0)
                        && new HashSet<>(identities.values()).size() == identities.size()
                        && occupied.values().stream().allMatch(Objects::nonNull),
                "EXACT_PERSISTED_MATCH_IDENTITIES_REQUIRED");
        var results = new HashMap<Integer, Completed>();
        for (var r : completed)
            require(
                    r != null
                            && r.score() != null
                            && identities.containsKey(r.fixture())
                            && identities.get(r.fixture()) == r.matchId()
                            && results.putIfAbsent(r.fixture(), r) == null,
                    "DUPLICATE_OR_FOREIGN_RESULT");
        var initial =
                TournamentPlanner.create(
                        frozen.entrants().stream()
                                .map(e -> new Entrant(e.id(), e.seed(), e.drawLot()))
                                .toList(),
                        frozen.options());
        var scores = new HashMap<Integer, Score>();
        for (var f : frozen.fixtures())
            if (f.group() != null && results.containsKey(f.number())) {
                var r = results.get(f.number());
                require(
                        f.home().kind().equals("Entrant")
                                && f.away().kind().equals("Entrant")
                                && r.home() == f.home().reference()
                                && r.away() == f.away().reference(),
                        "GROUP_PARTICIPANT_MISMATCH");
                scores.put(f.number(), r.score());
            }
        var tables = new ArrayList<GroupTable>();
        boolean complete = true;
        for (int i = 0; i < initial.groups().size(); i++) {
            var g = initial.groups().get(i);
            boolean done = g.matches().stream().allMatch(m -> scores.containsKey(m.id()));
            complete &= done;
            tables.add(
                    new GroupTable(
                            i + 1,
                            g.name(),
                            done,
                            TournamentPlanner.standings(
                                    g, scores, initial.options().tieBreaker())));
        }
        var qualifications = new HashMap<Integer, Long>();
        if (complete && !frozen.qualifiers().isEmpty()) {
            var firstRound =
                    TournamentPlanner.advance(initial, scores).stream()
                            .filter(n -> n.round() == 1 && !n.thirdPlace())
                            .toList();
            var slots = new ArrayList<Long>();
            for (var n : firstRound) {
                require(
                        n.home().kind().equals("Entrant") && n.away().kind().equals("Entrant"),
                        "QUALIFICATION_NOT_RESOLVED");
                slots.add(n.home().reference());
                slots.add(n.away().reference());
            }
            for (var q : frozen.qualifiers()) {
                long entry;
                if (q.kind().equals("GROUP_PLACE"))
                    entry =
                            tables.stream()
                                    .filter(t -> t.number() == q.group())
                                    .findFirst()
                                    .orElseThrow()
                                    .rows()
                                    .get(q.placement() - 1)
                                    .team()
                                    .id();
                else {
                    require(
                            q.kind().equals("ALGORITHM_SLOT")
                                    && q.algorithmSlot() > 0
                                    && q.algorithmSlot() <= slots.size(),
                            "INVALID_QUALIFICATION_SLOT");
                    entry = slots.get(q.algorithmSlot() - 1);
                }
                require(qualifications.put(q.number(), entry) == null, "DUPLICATE_QUALIFICATION");
            }
            require(
                    new HashSet<>(qualifications.values()).size() == qualifications.size(),
                    "DUPLICATE_QUALIFIED_ENTRANT");
        }
        var states = new LinkedHashMap<Integer, FixtureState>();
        var seenRound = new HashSet<String>();
        for (var f :
                frozen.fixtures().stream()
                        .sorted(
                                Comparator.comparingInt(TournamentStartPlan.Fixture::round)
                                        .thenComparingInt(TournamentStartPlan.Fixture::number))
                        .toList()) {
            var pair =
                    new Pair(
                            resolve(f.home(), states, qualifications),
                            resolve(f.away(), states, qualifications));
            var actual = occupied.get(f.number());
            require(
                    pair.home() == null || !pair.home().equals(pair.away()),
                    "SAME_ENTRANT_BOTH_SLOTS");
            require(
                    (actual.home() == null || actual.home().equals(pair.home()))
                            && (actual.away() == null || actual.away().equals(pair.away())),
                    "OCCUPIED_SLOT_CONFLICT");
            for (Long entrant : Arrays.asList(pair.home(), pair.away()))
                if (entrant != null)
                    require(
                            seenRound.add(f.round() + ":" + entrant),
                            "DUPLICATE_ROUND_PARTICIPANT");
            var r = results.get(f.number());
            Long winner = null, loser = null;
            if (r != null) {
                require(
                        pair.home() != null
                                && pair.away() != null
                                && pair.equals(actual)
                                && pair.home() == r.home()
                                && pair.away() == r.away(),
                        "UNRESOLVED_OR_CHANGED_RESULT_PARTICIPANTS");
                if (r.score().home() == r.score().away())
                    require(f.group() != null, "KNOCKOUT_TIE_UNRESOLVED");
                else {
                    winner = r.score().home() > r.score().away() ? pair.home() : pair.away();
                    loser = winner.equals(pair.home()) ? pair.away() : pair.home();
                }
            }
            states.put(
                    f.number(),
                    new FixtureState(
                            f.number(),
                            identities.get(f.number()),
                            f.round(),
                            f.group(),
                            f.thirdPlace(),
                            pair,
                            r == null ? null : r.score(),
                            winner,
                            loser));
        }
        return new Projection(tables, List.copyOf(states.values()), qualifications);
    }

    private static Long resolve(
            Slot source, Map<Integer, FixtureState> states, Map<Integer, Long> qualified) {
        return switch (source.kind()) {
            case "Entrant" -> source.reference();
            case "Qualification" -> qualified.get(Math.toIntExact(source.reference()));
            case "Winner", "Loser" -> {
                var previous = states.get(Math.toIntExact(source.reference()));
                require(previous != null, "NON_FORWARD_SOURCE");
                yield source.kind().equals("Winner") ? previous.winner() : previous.loser();
            }
            default -> throw new IllegalArgumentException("UNKNOWN_START_SOURCE");
        };
    }

    private static boolean canonical(String id) {
        try {
            return id != null && UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
}
