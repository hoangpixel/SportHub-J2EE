package com.sporthub.service;

import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.service.SeasonRankingReader.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class GuardedSeasonRankingReader {
    private final SeasonRankReadService reads;
    private final JdbcTemplate jdbc;

    public Page<PublicSeason> list(String actor, long sport, int page, int size, String search) {
        var result = reads.seasons(actor, sport, search, page, size);
        String name = sportName(sport);
        return new Page<>(
                result.total(),
                page,
                size,
                result.items().stream().map(s -> view(s, name)).toList());
    }

    public Leaderboard current(String actor, long sport, int page, int size) {
        bounds(page, size);
        var current = reads.current(actor, sport);
        var season = (SeasonRankReadService.SeasonView) current.get("season");
        if (season == null) {
            return new Leaderboard(
                    null,
                    (String) current.get("dataStatus"),
                    "RatingPoints DESC, UserId ASC",
                    0,
                    page,
                    size,
                    List.of());
        }
        return board(actor, sport, season.id(), page, size);
    }

    public Leaderboard leaderboard(String actor, long season, int page, int size) {
        reads.requireActiveReader(actor);
        long sport =
                jdbc
                        .queryForList(
                                "SELECT sport_id FROM rank_seasons WHERE id=?", Long.class, season)
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Season not found"));
        return board(actor, sport, season, page, size);
    }

    private Leaderboard board(String actor, long sport, long season, int page, int size) {
        var board = reads.leaderboard(actor, sport, season, page, size);
        return new Leaderboard(
                view(board.season(), sportName(sport)),
                board.dataStatus(),
                "FINAL".equals(board.dataStatus())
                        ? "FinalPosition ASC"
                        : "RatingPoints DESC, UserId ASC",
                board.total(),
                page,
                size,
                board.items().stream().map(GuardedSeasonRankingReader::standing).toList());
    }

    public Page<OwnRank> mine(String actor, Long sport, int page, int size) {
        bounds(page, size);
        if (sport != null && sport <= 0) throw new IllegalArgumentException("Invalid sport");
        reads.requireActiveReader(actor);
        String scope =
                """
            FROM rank_seasons s JOIN sports sp ON sp.id=s.sport_id
            WHERE (? IS NULL OR s.sport_id=?) AND EXISTS (
                SELECT 1 FROM user_season_enrollments e JOIN users u ON u.id=e.user_id
                WHERE e.season_id=s.id AND u.username=? AND u.status='ACTIVE')
            """;
        long total =
                jdbc.queryForObject("SELECT COUNT(*) " + scope, Long.class, sport, sport, actor);
        var items =
                jdbc.query(
                        "SELECT s.id,s.sport_id,sp.name "
                                + scope
                                + " ORDER BY s.sport_id,s.season_number DESC,s.id DESC LIMIT ? OFFSET ?",
                        (row, index) -> {
                            var own = reads.own(actor, row.getLong(2), row.getLong(1));
                            return new OwnRank(
                                    view(own.season(), row.getString(3)),
                                    own.dataStatus(),
                                    standing(own.current()),
                                    standing(own.finalResult()));
                        },
                        sport,
                        sport,
                        actor,
                        size,
                        (long) (page - 1) * size);
        return new Page<>(total, page, size, items);
    }

    private static void bounds(int page, int size) {
        if (page < 1 || size < 1 || size > 100)
            throw new IllegalArgumentException("Invalid pagination");
    }

    private String sportName(long sport) {
        return jdbc.queryForObject("SELECT name FROM sports WHERE id=?", String.class, sport);
    }

    private static PublicSeason view(SeasonRankReadService.SeasonView s, String sport) {
        return new PublicSeason(
                s.id(),
                s.sportId(),
                sport,
                s.seasonNumber(),
                s.name(),
                s.status(),
                s.startAt(),
                s.endAt(),
                s.closedAt());
    }

    private static Standing standing(SeasonRankReadService.Standing s) {
        if (s == null) return null;
        return new Standing(
                s.userId(),
                s.position(),
                s.ratingPoints(),
                s.rankTier(),
                s.rankedMatches(),
                s.wins(),
                s.losses(),
                s.draws(),
                s.nextSeasonInitialRating(),
                s.fullName() == null || s.fullName().isBlank() ? s.username() : s.fullName());
    }
}
