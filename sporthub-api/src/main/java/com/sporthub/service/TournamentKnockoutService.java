package com.sporthub.service;

import com.sporthub.dto.request.TournamentWriteRequest.Options;
import com.sporthub.entity.Match;
import com.sporthub.entity.Tournament;
import com.sporthub.entity.TournamentRound;
import com.sporthub.entity.TournamentTeam;
import com.sporthub.service.TournamentStandingsService.Fixture;
import com.sporthub.service.TournamentStandingsService.Totals;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TournamentKnockoutService {
    private final TournamentQueryService queries;
    private final TournamentStandingsService standings;
    private final JdbcTemplate jdbc;
    private final EntityManager entities;

    public void advanceGroups(Tournament tournament) {
        if (jdbc.queryForObject(
                        """
            SELECT COUNT(*) FROM tournament_rounds WHERE tournament_id = ? AND group_name IS NULL
            """,
                        Long.class,
                        tournament.getId())
                > 0) {
            return;
        }
        var groups =
                new ArrayList<>(
                        standings.groups(tournament.getId(), tournament.getBracketType()).values());
        if (groups.isEmpty()
                || groups.stream().flatMap(List::stream).anyMatch(game -> !game.completed())) {
            return;
        }
        Options options = queries.readOptions(tournament.getFormatOptions());
        if (options == null) {
            options = Options.DEFAULT;
        }
        boolean goalDifferenceFirst = options.tieBreaker() == 1;
        var tables =
                groups.stream()
                        .map(group -> TournamentStandingsService.rank(group, goalDifferenceFirst))
                        .toList();
        int groupCount = tables.size();
        int teams = tables.stream().mapToInt(List::size).sum();
        if (groupCount == 1) {
            List<Totals> table = tables.getFirst();
            boolean finalMatch = (teams == 3 || teams == 5) && options.hasFinal();
            boolean thirdPlace = teams == 5 && options.hasThirdPlace();
            if (finalMatch || thirdPlace) {
                var round = round(tournament, 2, "Chung kết");
                if (finalMatch) {
                    match(round, 1, id(table, 0), id(table, 1), false);
                }
                if (thirdPlace) {
                    match(round, finalMatch ? 2 : 1, id(table, 2), id(table, 3), true);
                }
            }
        } else if (groupCount == 2) {
            var a = tables.getFirst();
            var b = tables.get(1);
            build(tournament, groupCount, List.of(id(a, 0), id(b, 1), id(b, 0), id(a, 1)), true);
        } else if (groupCount == 3) {
            long runnerUp = bestPlaced(groups, tables, 1, 1).getFirst();
            int group = 0;
            while (id(tables.get(group), 1) != runnerUp) {
                group++;
            }
            int opponent = (group + 1) % groupCount;
            var seeds = new ArrayList<>(List.of(id(tables.get(opponent), 0), runnerUp));
            for (int index = 0; index < groupCount; index++) {
                if (index != opponent) {
                    seeds.add(id(tables.get(index), 0));
                }
            }
            build(tournament, groupCount, seeds, false);
        } else {
            var top = new ArrayList<>(tables.stream().map(table -> id(table, 0)).toList());
            var opponents = new ArrayList<>(tables.stream().map(table -> id(table, 1)).toList());
            if (teams == 24) {
                opponents.addAll(bestPlaced(groups, tables, 2, 4));
                top.addAll(opponents.subList(0, 2));
                opponents.subList(0, 2).clear();
            }
            var groupOf = new HashMap<Long, Integer>();
            for (int index = 0; index < groupCount; index++) {
                for (var standing : tables.get(index)) {
                    groupOf.put(standing.team().id(), index);
                }
            }
            List<Long> seeds = new ArrayList<>();
            if (!pair(top, opponents, groupOf, new boolean[opponents.size()], seeds)) {
                throw new IllegalStateException("Could not pair qualifiers from different groups.");
            }
            build(tournament, groupCount, seeds, false);
        }
    }

    private List<Long> bestPlaced(
            List<List<Fixture>> groups, List<List<Totals>> tables, int position, int count) {
        int comparableSize = tables.stream().mapToInt(List::size).min().orElseThrow();
        List<Totals> candidates = new ArrayList<>();
        for (int index = 0; index < groups.size(); index++) {
            var table = tables.get(index);
            var comparable =
                    table.stream()
                            .limit(comparableSize)
                            .map(row -> row.team().id())
                            .collect(Collectors.toSet());
            var games =
                    groups.get(index).stream()
                            .filter(
                                    game ->
                                            comparable.contains(game.home().id())
                                                    && comparable.contains(game.away().id()))
                            .toList();
            candidates.add(TournamentStandingsService.calculate(table.get(position).team(), games));
        }
        return candidates.stream()
                .sorted(
                        Comparator.comparingInt(Totals::points)
                                .reversed()
                                .thenComparing(
                                        Comparator.comparingInt(Totals::goalDifference).reversed())
                                .thenComparing(Comparator.comparingInt(Totals::goalsFor).reversed())
                                .thenComparing(Comparator.comparingInt(Totals::fairPlay).reversed())
                                .thenComparing(
                                        row -> row.team().drawLot(),
                                        Comparator.nullsLast(Integer::compareTo))
                                .thenComparingLong(row -> row.team().id()))
                .limit(count)
                .map(row -> row.team().id())
                .toList();
    }

    private boolean pair(
            List<Long> top,
            List<Long> opponents,
            HashMap<Long, Integer> groupOf,
            boolean[] used,
            List<Long> seeds) {
        int index = seeds.size() / 2;
        if (index == top.size()) {
            return true;
        }
        long home = top.get(index);
        for (int offset = 1; offset <= opponents.size(); offset++) {
            int candidate = (index + offset) % opponents.size();
            long away = opponents.get(candidate);
            if (used[candidate] || groupOf.get(home).equals(groupOf.get(away))) {
                continue;
            }
            used[candidate] = true;
            seeds.add(home);
            seeds.add(away);
            if (pair(top, opponents, groupOf, used, seeds)) {
                return true;
            }
            seeds.removeLast();
            seeds.removeLast();
            used[candidate] = false;
        }
        return false;
    }

    void build(Tournament tournament, int previousRounds, List<Long> seeds, boolean thirdPlace) {
        int stages = Integer.numberOfTrailingZeros(seeds.size());
        List<Match> next = List.of();
        Match bronze = null;
        for (int stage = stages; stage > 0; stage--) {
            int remaining = stages - stage;
            String name =
                    switch (remaining) {
                        case 0 -> "Chung kết";
                        case 1 -> "Bán kết";
                        case 2 -> "Tứ kết";
                        default -> "Vòng 16";
                    };
            var round = round(tournament, previousRounds + stage, name);
            List<Match> current = new ArrayList<>();
            int count = seeds.size() >> stage;
            for (int index = 0; index < count; index++) {
                Long home = stage == 1 ? seeds.get(2 * index) : null;
                Long away = stage == 1 ? seeds.get(2 * index + 1) : null;
                Match match = match(round, index + 1, home, away, false);
                String slot = index % 2 == 0 ? "TEAM1" : "TEAM2";
                if (!next.isEmpty()) {
                    match.setNextMatch(next.get(index / 2));
                    match.setNextMatchSlot(slot);
                }
                if (remaining == 1 && bronze != null) {
                    match.setLoserNextMatch(bronze);
                    match.setLoserNextMatchSlot(slot);
                }
                current.add(match);
            }
            if (remaining == 0 && thirdPlace) {
                bronze = match(round, 2, null, null, true);
            }
            next = current;
        }
    }

    private TournamentRound round(Tournament tournament, int number, String name) {
        var round = new TournamentRound();
        round.setTournament(tournament);
        round.setRoundNumber(number);
        round.setName(name);
        entities.persist(round);
        return round;
    }

    private Match match(
            TournamentRound round, int number, Long home, Long away, boolean thirdPlace) {
        var match = new Match();
        match.setTournament(round.getTournament());
        match.setRound(round);
        match.setMatchNumber(number);
        match.setStatus("SCHEDULED");
        match.setTeam1Score(null);
        match.setTeam2Score(null);
        match.setThirdPlace(thirdPlace);
        if (home != null) {
            match.setTeam1TournamentTeam(entities.getReference(TournamentTeam.class, home));
        }
        if (away != null) {
            match.setTeam2TournamentTeam(entities.getReference(TournamentTeam.class, away));
        }
        entities.persist(match);
        return match;
    }

    private long id(List<Totals> table, int position) {
        return table.get(position).team().id();
    }
}
