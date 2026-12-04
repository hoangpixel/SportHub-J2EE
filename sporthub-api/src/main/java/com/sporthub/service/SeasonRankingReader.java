package com.sporthub.service;

import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.service.RankSeasonLifecycleService.Season;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SeasonRankingReader {
    private static final String CURRENT_SORT = "RatingPoints DESC, UserId ASC";
    private final RankSeasonLifecycleService seasons;
    private final JdbcTemplate jdbc;

    public Page<PublicSeason> list(long sportId, int page, int size, String search) {
        long offset = offset(page, size);
        String sport = sportName(sportId);
        if (search != null && search.length() > 150)
            throw new IllegalArgumentException("Tên tìm kiếm tối đa 150 ký tự.");
        String term = search == null ? "" : search.strip();
        var rows =
                seasons.list(sportId).stream()
                        .filter(
                                season ->
                                        term.isEmpty()
                                                || season.name().contains(term)
                                                || Integer.toString(season.seasonNumber())
                                                        .equals(term))
                        .toList();
        return new Page<>(
                rows.size(),
                page,
                size,
                rows.stream()
                        .skip(offset)
                        .limit(size)
                        .map(season -> PublicSeason.of(season, sport))
                        .toList());
    }

    public Leaderboard current(long sportId, int page, int size) {
        offset(page, size);
        String sport = sportName(sportId);
        var active =
                seasons.list(sportId).stream()
                        .filter(
                                season ->
                                        "ACTIVE".equals(season.status())
                                                || "CLOSING".equals(season.status()))
                        .toList();
        if (active.size() != 1) {
            String status = active.isEmpty() ? "NO_CURRENT_SEASON" : "AMBIGUOUS_CURRENT_SEASON";
            return new Leaderboard(null, status, CURRENT_SORT, 0, page, size, List.of());
        }
        return board(active.getFirst(), sport, page, size);
    }

    public Leaderboard leaderboard(long seasonId, int page, int size) {
        offset(page, size);
        var season = seasons.get(seasonId);
        return board(season, sportName(season.sportId()), page, size);
    }

    public Page<OwnRank> mine(String username, Long sportId, int page, int size) {
        long offset = offset(page, size);
        if (sportId != null && sportId <= 0)
            throw new IllegalArgumentException("Môn thể thao không hợp lệ.");
        long userId =
                jdbc
                        .queryForList(
                                "SELECT id FROM users WHERE username=? AND status='ACTIVE'",
                                Long.class,
                                username)
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."));
        String scope =
                """
            FROM rank_seasons s WHERE (? IS NULL OR s.sport_id=?)
            AND (EXISTS(SELECT 1 FROM user_sport_ranks x WHERE x.sport_id=s.sport_id AND x.user_id=?)
              OR EXISTS(SELECT 1 FROM user_season_rank_results x WHERE x.season_id=s.id AND x.user_id=?))
            """;
        long total =
                jdbc.queryForObject(
                        "SELECT COUNT(*) " + scope, Long.class, sportId, sportId, userId, userId);
        var ids =
                jdbc.queryForList(
                        "SELECT s.id "
                                + scope
                                + " ORDER BY s.sport_id,s.season_number DESC,s.id DESC LIMIT ? OFFSET ?",
                        Long.class,
                        sportId,
                        sportId,
                        userId,
                        userId,
                        size,
                        offset);
        var items = ids.stream().map(id -> ownRank(seasons.get(id), userId)).toList();
        return new Page<>(total, page, size, items);
    }

    private OwnRank ownRank(Season season, long userId) {
        var view = PublicSeason.of(season, sportName(season.sportId()));
        if ("CLOSED".equals(season.status())) {
            Standing snapshot =
                    jdbc
                            .query(
                                    """
                SELECT user_id,placement,rating_points,rank_tier,ranked_matches,wins,losses,draws,carryover_points
                FROM user_season_rank_results WHERE season_id=? AND user_id=?
                """,
                                    (row, index) ->
                                            new Standing(
                                                    row.getLong(1),
                                                    row.getLong(2),
                                                    row.getInt(3),
                                                    row.getString(4),
                                                    row.getInt(5),
                                                    row.getInt(6),
                                                    row.getInt(7),
                                                    row.getInt(8),
                                                    row.getInt(9),
                                                    null),
                                    season.id(),
                                    userId)
                            .stream()
                            .findFirst()
                            .orElse(null);
            return new OwnRank(
                    view, snapshot == null ? "NO_SNAPSHOT_FOR_USER" : "FINAL", null, snapshot);
        }
        if (!"ACTIVE".equals(season.status()) && !"CLOSING".equals(season.status())) {
            return new OwnRank(
                    view,
                    "VOIDED".equals(season.status()) ? "VOIDED_NO_ACHIEVEMENT" : "SCHEDULED",
                    null,
                    null);
        }
        Standing current =
                jdbc
                        .query(
                                """
            SELECT r.user_id,1+(SELECT COUNT(*) FROM user_sport_ranks other_rank WHERE other_rank.sport_id=r.sport_id
                AND (other_rank.rating_points>r.rating_points
                    OR (other_rank.rating_points=r.rating_points AND other_rank.user_id<r.user_id))),
                r.rating_points,r.rank_tier,r.ranked_matches-COALESCE(b.ranked_matches,0),
                r.wins-COALESCE(b.wins,0),r.losses-COALESCE(b.losses,0),r.draws-COALESCE(b.draws,0)
            FROM user_sport_ranks r LEFT JOIN rank_season_legacy_baselines b ON b.user_id=r.user_id AND b.season_id=?
            WHERE r.sport_id=? AND r.user_id=?
            """,
                                (row, index) ->
                                        new Standing(
                                                row.getLong(1),
                                                row.getLong(2),
                                                row.getInt(3),
                                                row.getString(4),
                                                row.getInt(5),
                                                row.getInt(6),
                                                row.getInt(7),
                                                row.getInt(8),
                                                null,
                                                null),
                                season.id(),
                                season.sportId(),
                                userId)
                        .stream()
                        .findFirst()
                        .orElse(null);
        String status =
                current == null
                        ? "NOT_ENROLLED"
                        : "CLOSING".equals(season.status()) ? "PROVISIONAL_CLOSING" : "CURRENT";
        return new OwnRank(view, status, current, null);
    }

    private Leaderboard board(Season season, String sport, int page, int size) {
        long offset = offset(page, size);
        var view = PublicSeason.of(season, sport);
        if ("CLOSED".equals(season.status())) {
            long total =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM user_season_rank_results WHERE season_id=?",
                            Long.class,
                            season.id());
            var rows =
                    jdbc.query(
                            """
                SELECT r.user_id,r.placement,r.rating_points,r.rank_tier,r.ranked_matches,r.wins,r.losses,r.draws,
                       r.carryover_points,COALESCE(NULLIF(TRIM(p.full_name),''),u.username)
                FROM user_season_rank_results r JOIN users u ON u.id=r.user_id
                LEFT JOIN user_profiles p ON p.user_id=u.id
                WHERE r.season_id=? ORDER BY r.placement LIMIT ? OFFSET ?
                """,
                            (row, index) ->
                                    new Standing(
                                            row.getLong(1),
                                            row.getLong(2),
                                            row.getInt(3),
                                            row.getString(4),
                                            row.getInt(5),
                                            row.getInt(6),
                                            row.getInt(7),
                                            row.getInt(8),
                                            row.getInt(9),
                                            row.getString(10)),
                            season.id(),
                            size,
                            offset);
            return new Leaderboard(
                    view,
                    total == 0 ? "SNAPSHOT_UNAVAILABLE" : "FINAL",
                    "FinalPosition ASC",
                    total,
                    page,
                    size,
                    rows);
        }
        if (!"ACTIVE".equals(season.status()) && !"CLOSING".equals(season.status())) {
            return new Leaderboard(
                    view,
                    "VOIDED".equals(season.status()) ? "VOIDED_NO_ACHIEVEMENT" : "SCHEDULED",
                    CURRENT_SORT,
                    0,
                    page,
                    size,
                    List.of());
        }
        long total =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM user_sport_ranks WHERE sport_id=?",
                        Long.class,
                        season.sportId());
        var rows =
                jdbc.query(
                        """
            SELECT r.user_id,r.rating_points,r.rank_tier,r.ranked_matches-COALESCE(b.ranked_matches,0),
                   r.wins-COALESCE(b.wins,0),r.losses-COALESCE(b.losses,0),r.draws-COALESCE(b.draws,0),
                   COALESCE(NULLIF(TRIM(p.full_name),''),u.username)
            FROM user_sport_ranks r JOIN users u ON u.id=r.user_id
            LEFT JOIN user_profiles p ON p.user_id=u.id
            LEFT JOIN rank_season_legacy_baselines b ON b.user_id=r.user_id AND b.season_id=?
            WHERE r.sport_id=? ORDER BY r.rating_points DESC,r.user_id LIMIT ? OFFSET ?
            """,
                        (row, index) ->
                                new Standing(
                                        row.getLong(1),
                                        offset + index + 1,
                                        row.getInt(2),
                                        row.getString(3),
                                        row.getInt(4),
                                        row.getInt(5),
                                        row.getInt(6),
                                        row.getInt(7),
                                        null,
                                        row.getString(8)),
                        season.id(),
                        season.sportId(),
                        size,
                        offset);
        return new Leaderboard(
                view,
                "CLOSING".equals(season.status()) ? "PROVISIONAL_CLOSING" : "CURRENT",
                CURRENT_SORT,
                total,
                page,
                size,
                rows);
    }

    private String sportName(long id) {
        return jdbc.queryForList("SELECT name FROM sports WHERE id=?", String.class, id).stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy môn thể thao."));
    }

    private long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100)
            throw new IllegalArgumentException("Trang bắt đầu từ 1 và có tối đa 100 mục.");
        return (long) (page - 1) * size;
    }

    public record Page<T>(long total, int page, int size, List<T> items) {}

    public record PublicSeason(
            long id,
            long sportId,
            String sportName,
            int seasonNumber,
            String name,
            String status,
            Instant startAt,
            Instant endAt,
            Instant closedAt) {
        static PublicSeason of(Season season, String sport) {
            return new PublicSeason(
                    season.id(),
                    season.sportId(),
                    sport,
                    season.seasonNumber(),
                    season.name(),
                    season.status(),
                    season.startAt(),
                    season.endAt(),
                    season.closedAt());
        }
    }

    public record Standing(
            long userId,
            long position,
            int ratingPoints,
            String rankTier,
            int rankedMatches,
            int wins,
            int losses,
            int draws,
            Integer nextSeasonInitialRating,
            String playerName) {}

    public record Leaderboard(
            PublicSeason season,
            String dataStatus,
            String sort,
            long total,
            int page,
            int size,
            List<Standing> items) {}

    public record OwnRank(
            PublicSeason season,
            String dataStatus,
            Standing current,
            @com.fasterxml.jackson.annotation.JsonProperty("final") Standing finalRank) {}
}
