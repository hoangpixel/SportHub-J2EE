package com.sporthub.service;

import com.sporthub.dto.response.CompetitiveMatchScore;
import com.sporthub.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class TournamentStandingsService {
    private final JdbcTemplate jdbc;
    private final TournamentQueryService tournaments;
    private final CompetitiveScoreCodec competitiveScores;

    @Transactional(readOnly = true)
    public List<Standing> standings(long tournamentId) {
        var tournament =
                tournaments
                        .find(tournamentId)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
        boolean goalDifferenceFirst =
                tournament.options() != null && tournament.options().tieBreaker() == 1;
        var groups = groups(tournamentId, tournament.bracketType());
        List<Standing> result = new ArrayList<>();
        groups.forEach(
                (name, group) -> {
                    var ordered = rank(group, goalDifferenceFirst);
                    for (int index = 0; index < ordered.size(); index++) {
                        var row = ordered.get(index);
                        result.add(
                                new Standing(
                                        row.team().id(),
                                        row.team().name(),
                                        row.played(),
                                        row.wins(),
                                        row.draws(),
                                        row.losses(),
                                        row.goalDifference(),
                                        row.points(),
                                        index + 1,
                                        row.goalsFor(),
                                        row.goalsAgainst(),
                                        row.fairPlay(),
                                        name,
                                        row.team().drawLot()));
                    }
                });
        return result;
    }

    java.util.Map<String, List<Fixture>> groups(long tournamentId, String bracketType) {
        var fixtures =
                jdbc.query(
                        """
            SELECT COALESCE(g.name,r.group_name,'Group A') AS group_name,
                   h.id AS home_id, ht.name AS home_name, COALESCE(he.draw_lot,h.draw_lot) AS home_lot,
                   a.id AS away_id, away_team.name AS away_name, COALESCE(ae.draw_lot,a.draw_lot) AS away_lot,
                   m.team1_score, m.team2_score, m.winner_tournament_team_id, m.status, m.competitive_score, fp.home_fair_play, fp.away_fair_play
            FROM tournament_rounds r
            JOIN matches m ON m.round_id = r.id
            JOIN tournament_teams h ON h.id = m.tournament_team1_id
            JOIN teams ht ON ht.id = h.team_id
            JOIN tournament_teams a ON a.id = m.tournament_team2_id
            JOIN teams away_team ON away_team.id = a.team_id
            LEFT JOIN tournament_start_fixtures f ON f.match_id=m.id
            LEFT JOIN tournament_start_groups g ON g.tournament_id=f.tournament_id AND g.group_number=f.group_number
            LEFT JOIN tournament_start_entrants he ON he.tournament_id=f.tournament_id AND he.entry_id=h.id
            LEFT JOIN tournament_start_entrants ae ON ae.tournament_id=f.tournament_id AND ae.entry_id=a.id
            LEFT JOIN tournament_fair_play_reports fp ON fp.match_id=f.match_id
            WHERE r.tournament_id = ? AND (f.stage='GROUP' OR
                (f.match_id IS NULL AND (r.group_name IS NOT NULL OR ? = 'ROUND_ROBIN')))
            ORDER BY r.round_number, m.match_number
            """,
                        (row, index) ->
                                new Fixture(
                                        row.getString("group_name"),
                                        new Entrant(
                                                row.getLong("home_id"),
                                                row.getString("home_name"),
                                                row.getObject("home_lot", Integer.class)),
                                        new Entrant(
                                                row.getLong("away_id"),
                                                row.getString("away_name"),
                                                row.getObject("away_lot", Integer.class)),
                                        row.getObject("team1_score", Integer.class),
                                        row.getObject("team2_score", Integer.class),
                                        row.getObject("winner_tournament_team_id", Long.class),
                                        "COMPLETED".equals(row.getString("status")),
                                        competitiveScores.read(row.getString("competitive_score")),
                                        row.getObject("home_fair_play", Integer.class),
                                        row.getObject("away_fair_play", Integer.class)),
                        tournamentId,
                        bracketType);
        return fixtures.stream()
                .collect(
                        Collectors.groupingBy(
                                Fixture::group, LinkedHashMap::new, Collectors.toList()));
    }

    static List<Totals> rank(List<Fixture> group, boolean goalDifferenceFirst) {
        var played = group.stream().filter(Fixture::completed).toList();
        var byPoints =
                group.stream()
                        .flatMap(fixture -> Stream.of(fixture.home(), fixture.away()))
                        .distinct()
                        .map(team -> calculate(team, played))
                        .collect(
                                Collectors.groupingBy(
                                        Totals::points,
                                        () ->
                                                new TreeMap<Integer, List<Totals>>(
                                                        Comparator.reverseOrder()),
                                        Collectors.toList()));
        List<Totals> result = new ArrayList<>();
        for (var tied : byPoints.values()) {
            Set<Long> ids = tied.stream().map(row -> row.team().id()).collect(Collectors.toSet());
            var headToHead =
                    played.stream()
                            .filter(
                                    match ->
                                            ids.contains(match.home().id())
                                                    && ids.contains(match.away().id()))
                            .toList();
            var mini =
                    tied.stream()
                            .collect(
                                    Collectors.toMap(
                                            Totals::team,
                                            row -> calculate(row.team(), headToHead)));
            Comparator<Totals> order =
                    Comparator.comparingInt(row -> -mini.get(row.team()).points());
            if (goalDifferenceFirst) {
                order =
                        Comparator.comparingInt(Totals::goalDifference)
                                .reversed()
                                .thenComparing(order);
            }
            order =
                    order.thenComparingInt(row -> -mini.get(row.team()).goalDifference())
                            .thenComparingInt(row -> -mini.get(row.team()).goalsFor());
            if (!goalDifferenceFirst) {
                order =
                        order.thenComparing(
                                Comparator.comparingInt(Totals::goalDifference).reversed());
            }
            tied.sort(
                    order.thenComparing(Comparator.comparingInt(Totals::goalsFor).reversed())
                            .thenComparing(Comparator.comparingInt(Totals::fairPlay).reversed())
                            .thenComparing(
                                    row -> row.team().drawLot(),
                                    Comparator.nullsLast(Integer::compareTo))
                            .thenComparingLong(row -> row.team().id()));
            result.addAll(tied);
        }
        return result;
    }

    static Totals calculate(Entrant team, List<Fixture> matches) {
        int wins = 0, draws = 0, losses = 0, goalsFor = 0, goalsAgainst = 0, fairPlay = 0;
        for (var match : matches) {
            boolean home = match.home().id() == team.id();
            if (!home && match.away().id() != team.id()) {
                continue;
            }
            int homeGoals =
                    match.homeScore() == null
                            ? match.defaultScore(match.home())
                            : match.homeScore();
            int awayGoals =
                    match.awayScore() == null
                            ? match.defaultScore(match.away())
                            : match.awayScore();
            int scored = home ? homeGoals : awayGoals;
            int conceded = home ? awayGoals : homeGoals;
            if (scored > conceded) {
                wins++;
            } else if (scored == conceded) {
                draws++;
            } else {
                losses++;
            }
            goalsFor += scored;
            goalsAgainst += conceded;
            Integer finalFairPlay = home ? match.homeFairPlay() : match.awayFairPlay();
            if (finalFairPlay != null) {
                fairPlay += finalFairPlay;
            } else if (match.competitiveScore() != null) {
                var cards =
                        home
                                ? match.competitiveScore().homeCards()
                                : match.competitiveScore().awayCards();
                if (cards != null) {
                    fairPlay += cards.fairPlay();
                }
            }
        }
        return new Totals(team, wins, draws, losses, goalsFor, goalsAgainst, fairPlay);
    }

    record Entrant(long id, String name, Integer drawLot) {}

    record Fixture(
            String group,
            Entrant home,
            Entrant away,
            Integer homeScore,
            Integer awayScore,
            Long winnerId,
            boolean completed,
            CompetitiveMatchScore competitiveScore,
            Integer homeFairPlay,
            Integer awayFairPlay) {
        Fixture(
                String group,
                Entrant home,
                Entrant away,
                Integer homeScore,
                Integer awayScore,
                Long winnerId,
                boolean completed,
                CompetitiveMatchScore competitiveScore) {
            this(
                    group,
                    home,
                    away,
                    homeScore,
                    awayScore,
                    winnerId,
                    completed,
                    competitiveScore,
                    null,
                    null);
        }

        int defaultScore(Entrant team) {
            return winnerId != null && winnerId == team.id() ? 1 : 0;
        }
    }

    record Totals(
            Entrant team,
            int wins,
            int draws,
            int losses,
            int goalsFor,
            int goalsAgainst,
            int fairPlay) {
        int played() {
            return wins + draws + losses;
        }

        int points() {
            return 3 * wins + draws;
        }

        int goalDifference() {
            return goalsFor - goalsAgainst;
        }
    }

    public record Standing(
            long teamId,
            String teamName,
            int played,
            int wins,
            int draws,
            int losses,
            int goalDifference,
            int points,
            int rank,
            int goalsFor,
            int goalsAgainst,
            int fairPlay,
            String group,
            Integer drawLot) {}
}
