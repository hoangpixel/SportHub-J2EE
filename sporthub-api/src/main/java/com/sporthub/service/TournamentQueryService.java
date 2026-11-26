package com.sporthub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.dto.request.TournamentWriteRequest.Options;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TournamentQueryService {
    private static final String SELECT = """
        SELECT t.id, t.name, t.description, t.sport_id, COALESCE(s.name, 'Thể thao') AS sport_name,
               t.venue_id, v.name AS venue_name, t.start_date, t.end_date,
               COALESCE(t.status, 'UPCOMING') AS status,
               COALESCE(t.bracket_type, 'SINGLE_ELIMINATION') AS bracket_type,
               COALESCE(t.match_duration_minutes, 90) AS duration,
               COALESCE(t.entry_fee, 0) AS entry_fee, COALESCE(t.max_teams, 8) AS max_teams,
               (SELECT COUNT(*) FROM tournament_teams tt WHERE tt.tournament_id = t.id) AS registered,
               (SELECT COUNT(*) FROM tournament_teams tt WHERE tt.tournament_id = t.id
                   AND tt.registration_status = 'APPROVED') AS approved,
               (SELECT COUNT(*) FROM matches m WHERE m.tournament_id = t.id) AS matches,
               t.registration_start, t.registration_end, t.is_ranked, t.format_options, t.cancellation_reason
        FROM tournaments t
        LEFT JOIN sports s ON s.id = t.sport_id
        LEFT JOIN venues v ON v.id = t.venue_id
        """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final CompetitiveScoreCodec competitiveScores;

    private RowMapper<TournamentView> mapper() {
        return (row, index) -> new TournamentView(
        row.getLong("id"), row.getString("name"), row.getString("description"),
        row.getLong("sport_id"), row.getString("sport_name"), row.getObject("venue_id", Long.class),
        row.getString("venue_name"), atMidnight(row.getObject("start_date", LocalDate.class)),
        atMidnight(row.getObject("end_date", LocalDate.class)), row.getString("status"),
        row.getString("bracket_type"), row.getInt("duration"), row.getBigDecimal("entry_fee"),
        row.getInt("max_teams"), row.getLong("registered"), row.getLong("matches"),
        atMidnight(row.getObject("registration_start", LocalDate.class)),
        atMidnight(row.getObject("registration_end", LocalDate.class)), row.getLong("approved"),
        row.getBoolean("is_ranked"), row.getString("cancellation_reason"),
        readOptions(row.getString("format_options")), 0, false, false, null, null, "ALL_MEMBERS", 0, false);
    }

    public List<TournamentView> list() {
        return jdbc.query(SELECT + " ORDER BY t.id DESC", mapper());
    }

    public Optional<TournamentView> find(long id) {
        return jdbc.query(SELECT + " WHERE t.id = ?", mapper(), id).stream().findFirst();
    }

    Options readOptions(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return json.readValue(raw, Options.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not read tournament options.", exception);
        }
    }

    public List<RoundView> bracket(long tournamentId) {
        Map<Long, List<Map<String, Object>>> matches = jdbc.queryForList("""
            SELECT m.id, m.tournament_id AS tournamentId, m.round_id AS roundId,
                   COALESCE(r.name, CONCAT('Vòng ', r.round_number)) AS roundName,
                   m.match_number AS matchNumber, m.court_id AS courtId, c.name AS courtName,
                   m.tournament_team1_id AS team1Id, team1.name AS team1Name,
                   m.tournament_team2_id AS team2Id, team2.name AS team2Name,
                   m.team1_score AS team1Score, m.team2_score AS team2Score,
                   m.winner_tournament_team_id AS winnerTeamId, winner.name AS winnerTeamName,
                   m.next_match_id AS nextMatchId, m.next_match_slot AS nextMatchSlot,
                   m.is_third_place AS isThirdPlace, m.competitive_score AS competitiveScore,
                   m.rank_season_id AS rankSeasonId,
                   m.result_sequence AS resultSequence,
                   m.result_kind AS resultKind, m.result_reason AS reason,
                   m.forfeiting_team_id AS forfeitingTeamId, m.rating_policy AS ratingPolicy,
                   COALESCE(m.status, 'SCHEDULED') AS status,
                   m.scheduled_start_at AS scheduledStartAt, m.scheduled_end_at AS scheduledEndAt,
                   m.actual_start_at AS actualStartAt, m.actual_end_at AS actualEndAt
            FROM matches m
            JOIN tournament_rounds r ON r.id = m.round_id
            LEFT JOIN courts c ON c.id = m.court_id
            LEFT JOIN tournament_teams tt1 ON tt1.id = m.tournament_team1_id
            LEFT JOIN teams team1 ON team1.id = tt1.team_id
            LEFT JOIN tournament_teams tt2 ON tt2.id = m.tournament_team2_id
            LEFT JOIN teams team2 ON team2.id = tt2.team_id
            LEFT JOIN tournament_teams ttw ON ttw.id = m.winner_tournament_team_id
            LEFT JOIN teams winner ON winner.id = ttw.team_id
            WHERE r.tournament_id = ?
            ORDER BY m.match_number
            """, tournamentId).stream()
            .map(match -> {
                match.put("competitiveScore", competitiveScores.read((String) match.get("competitiveScore")));
                for (String field : List.of("scheduledStartAt", "scheduledEndAt", "actualStartAt", "actualEndAt")) {
                    if (match.get(field) instanceof java.sql.Timestamp timestamp) {
                        match.put(field, timestamp.toLocalDateTime());
                    }
                }
                return match;
            })
            .collect(Collectors.groupingBy(match -> ((Number) match.get("roundId")).longValue()));

        return jdbc.query("""
            SELECT id, round_number, name, group_name, COALESCE(status, 'PENDING') AS status
            FROM tournament_rounds
            WHERE tournament_id = ?
            ORDER BY round_number
            """, (row, index) -> {
                long roundId = row.getLong("id");
                int number = row.getInt("round_number");
                String name = row.getString("name");
                return new RoundView(roundId, tournamentId, row.getString("group_name"), number,
                    name == null ? "Vòng " + number : name,
                    row.getString("status"), matches.getOrDefault(roundId, List.of()));
            }, tournamentId);
    }

    private static LocalDateTime atMidnight(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    public record TournamentView(
        long id, String name, String description, long sportId, String sportName,
        Long venueId, String venueName, LocalDateTime startDate, LocalDateTime endDate,
        String status, String bracketType, int matchDurationMinutes, BigDecimal entryFee,
        int maxTeams, long registeredTeamsCount, long matchesCount, LocalDateTime registrationStart,
        LocalDateTime registrationEnd, long approvedTeamsCount, boolean isRanked,
        String cancellationReason, Options options, long createdBy, boolean canManage,
        boolean registrationLocked, Integer minRatingPoints, Integer maxRatingPoints,
        String rankEligibilityRule, int breakDurationMinutes, boolean autoGenerateBracket
    ) {}

    public record RoundView(long id, long tournamentId, String groupName, int roundNumber,
                            String name, String status, List<Map<String, Object>> matches) {}
}
