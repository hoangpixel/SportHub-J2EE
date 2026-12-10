package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class RankSeasonLifecycleService {
    private final JdbcTemplate jdbc;
    private final EloService elo;

    public Season create(long sportId, int number, String name, Instant start, Instant end) {
        LocalDateTime from = utc(start);
        LocalDateTime to = utc(end);
        if (!from.isBefore(to) || !now().isBefore(to)) {
            throw new IllegalArgumentException("Khoảng thời gian mùa giải không hợp lệ.");
        }
        lockSport(sportId);
        if (!"ACTIVE".equals(jdbc.queryForObject("SELECT status FROM sports WHERE id=?", String.class, sportId)))
            throw new ConflictException("SPORT_INACTIVE");
        if (count(
                        """
            SELECT COUNT(*) FROM rank_seasons WHERE sport_id=?
            AND (season_number=? OR (status<>'VOIDED' AND start_at<? AND end_at>?))
            """,
                        sportId,
                        number,
                        to,
                        from)
                > 0) {
            throw new ConflictException("Số mùa bị trùng hoặc thời gian chồng lấn.");
        }
        var key = new GeneratedKeyHolder();
        jdbc.update(
                connection -> {
                    var insert =
                            connection.prepareStatement(
                                    """
                INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status)
                VALUES (?,?,?,?,?,'UPCOMING')
                """,
                                    Statement.RETURN_GENERATED_KEYS);
                    insert.setLong(1, sportId);
                    insert.setInt(2, number);
                    insert.setString(3, name.strip());
                    insert.setObject(4, from);
                    insert.setObject(5, to);
                    return insert;
                },
                key);
        return get(key.getKey().longValue());
    }

    public Season activate(long id) {
        return activate(id, false);
    }

    public Season activate(long id, boolean adoptLegacyRank) {
        var season = locked(id);
        if ("ACTIVE".equals(season.status())) return season;
        if (!"UPCOMING".equals(season.status())
                || !inWindow(season)
                || live(season.sportId()) != null) {
            throw new ConflictException("Không thể kích hoạt mùa vào thời điểm hiện tại.");
        }
        if (count(
                        """
            SELECT COUNT(*) FROM matches m JOIN tournaments t ON t.id=m.tournament_id
            WHERE t.sport_id=? AND t.is_ranked=true AND m.status='IN_PROGRESS'
            """,
                        season.sportId())
                > 0) {
            throw new ConflictException("Cần hoàn tất các trận xếp hạng đang diễn ra.");
        }
        boolean legacy =
                count(
                                        "SELECT COUNT(*) FROM rank_seasons WHERE sport_id=? AND status='CLOSED'",
                                        season.sportId())
                                == 0
                        && count(
                                        "SELECT COUNT(*) FROM user_sport_ranks WHERE sport_id=?",
                                        season.sportId())
                                > 0;
        if (legacy && !adoptLegacyRank) {
            throw new ConflictException(
                    "Cần xác nhận dùng rank cũ làm mốc khi kích hoạt mùa đầu tiên.");
        }
        if (count(
                        """
            SELECT COUNT(*) FROM user_sport_ranks WHERE sport_id=? AND
            (rating_points<0 OR wins<0 OR losses<0 OR draws<0 OR ranked_matches<>wins+losses+draws)
            """,
                        season.sportId())
                > 0) {
            throw new ConflictException(
                    "Dữ liệu rank hiện tại có điểm hoặc thống kê trận không nhất quán.");
        }
        jdbc.update(
                """
            INSERT INTO rank_season_legacy_baselines
                (season_id,user_id,rating_points,rank_tier,ranked_matches,wins,losses,draws)
            SELECT ?,user_id,rating_points,rank_tier,ranked_matches,wins,losses,draws
            FROM user_sport_ranks WHERE sport_id=?
            """,
                id,
                season.sportId());
        jdbc.update("UPDATE rank_seasons SET status='ACTIVE',version=version+1 WHERE id=?", id);
        return get(id);
    }

    public Season close(long id) {
        var season = locked(id);
        if ("CLOSING".equals(season.status())) return season;
        if (!"ACTIVE".equals(season.status()) || now().isBefore(utc(season.endAt()))) {
            throw new ConflictException("Chỉ đóng mùa đã đến hạn kết thúc.");
        }
        jdbc.update("UPDATE rank_seasons SET status='CLOSING',version=version+1 WHERE id=?", id);
        return get(id);
    }

    public VoidResult voidSeason(long id, String username, String reason) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 500) {
            throw new IllegalArgumentException("Nhập lý do hủy mùa từ 1 đến 500 ký tự.");
        }
        var season = locked(id);
        long actor =
                jdbc
                        .queryForList(
                                "SELECT id FROM users WHERE username=? AND status='ACTIVE'",
                                Long.class,
                                username)
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."));
        if ("VOIDED".equals(season.status())) {
            return voidEvidence(id, "AlreadyVoided");
        }
        if (!List.of("UPCOMING", "CLOSING").contains(season.status())
                || now().isBefore(utc(season.endAt()))) {
            throw new ConflictException(
                    "Chỉ hủy mùa đã hết hạn và đang ở trạng thái sắp diễn ra hoặc đang đóng.");
        }
        if (count("SELECT COUNT(*) FROM matches WHERE rank_season_id=?", id) > 0
                || count("SELECT COUNT(*) FROM tournament_team_members WHERE rank_season_id=?", id)
                        > 0
                || count("SELECT COUNT(*) FROM user_season_rank_results WHERE season_id=?", id)
                        > 0) {
            throw new ConflictException(
                    "Không thể hủy mùa đã có trận, đội hình hoặc kết quả gắn với mùa.");
        }
        jdbc.update(
                "INSERT INTO rank_season_voids(season_id,actor_id,reason,previous_status,voided_at) VALUES (?,?,?,?,?)",
                id,
                actor,
                reason.strip(),
                season.status(),
                now());
        jdbc.update("UPDATE rank_seasons SET status='VOIDED',version=version+1 WHERE id=?", id);
        return voidEvidence(id, "Voided");
    }

    private VoidResult voidEvidence(long id, String code) {
        return jdbc
                .query(
                        """
            SELECT voided_at FROM rank_season_voids WHERE season_id=?
            """,
                        (row, index) ->
                                new VoidResult(
                                        true,
                                        code,
                                        id,
                                        row.getObject(1, LocalDateTime.class)
                                                .toInstant(ZoneOffset.UTC)),
                        id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu nhật ký hủy mùa."));
    }

    @Transactional(readOnly = true)
    public List<DueSeason> dueTransitions(int limit) {
        var time = now();
        return jdbc.query(
                """
            SELECT id,status FROM rank_seasons
            WHERE (status='UPCOMING' AND start_at<=? AND end_at>?) OR (status='ACTIVE' AND end_at<=?)
            ORDER BY CASE WHEN status='ACTIVE' THEN 0 ELSE 1 END,start_at,id LIMIT ?
            """,
                (row, index) -> new DueSeason(row.getLong(1), row.getString(2)),
                time,
                time,
                time,
                limit);
    }

    public Season finalizeSeason(long id) {
        var season = locked(id);
        if ("CLOSED".equals(season.status())) return season;
        var readiness = assess(season);
        if (!readiness.ready()) throw new ConflictException(String.join(" ", readiness.blockers()));
        var players =
                jdbc.query(
                        """
            SELECT r.id,r.user_id,r.rating_points,r.rank_tier,
                   r.ranked_matches-COALESCE(b.ranked_matches,0),r.wins-COALESCE(b.wins,0),
                   r.losses-COALESCE(b.losses,0),r.draws-COALESCE(b.draws,0)
            FROM user_sport_ranks r LEFT JOIN rank_season_legacy_baselines b ON b.user_id=r.user_id AND b.season_id=?
            WHERE r.sport_id=? ORDER BY r.rating_points DESC,r.user_id FOR UPDATE
            """,
                        (row, index) ->
                                new RankRow(
                                        row.getLong(1),
                                        row.getLong(2),
                                        row.getInt(3),
                                        row.getString(4),
                                        row.getInt(5),
                                        row.getInt(6),
                                        row.getInt(7),
                                        row.getInt(8)),
                        id,
                        season.sportId());
        if (players.stream()
                .anyMatch(
                        player ->
                                player.matches() < 0
                                        || player.wins() < 0
                                        || player.losses() < 0
                                        || player.draws() < 0
                                        || player.matches()
                                                != player.wins()
                                                        + player.losses()
                                                        + player.draws())) {
            throw new ConflictException("Thống kê hiện tại không khớp với mốc đầu mùa.");
        }
        int placement = 0;
        for (var player : players) {
            int next = player.points() / 2;
            jdbc.update(
                    """
                INSERT INTO user_season_rank_results
                    (season_id,user_id,rating_points,rank_tier,placement,ranked_matches,wins,losses,draws,carryover_points)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """,
                    id,
                    player.userId(),
                    player.points(),
                    player.tier(),
                    ++placement,
                    player.matches(),
                    player.wins(),
                    player.losses(),
                    player.draws(),
                    next);
            jdbc.update(
                    """
                UPDATE user_sport_ranks SET rating_points=?,rank_tier=?,ranked_matches=0,wins=0,losses=0,draws=0,updated_at=?
                WHERE id=?
                """,
                    next,
                    elo.tier(next),
                    now(),
                    player.id());
        }
        jdbc.update(
                "UPDATE rank_seasons SET status='CLOSED',closed_at=?,version=version+1 WHERE id=?",
                now(),
                id);
        return get(id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Readiness readiness(long id) {
        return assess(get(id));
    }

    private Readiness assess(Season season) {
        List<String> blockers = new ArrayList<>();
        long id = season.id();
        if (!"CLOSING".equals(season.status())) blockers.add("Mùa chưa ở trạng thái đang đóng.");
        if (count("SELECT COUNT(*) FROM user_season_rank_results WHERE season_id=?", id) > 0) {
            blockers.add("Mùa đã có dữ liệu xếp hạng cuối mùa.");
        }
        if (count(
                        "SELECT COUNT(*) FROM matches WHERE rank_season_id=? AND (status IS NULL OR status<>'COMPLETED')",
                        id)
                > 0) {
            blockers.add("Mùa còn trận chưa hoàn tất.");
        }
        var events =
                jdbc.query(
                        """
            SELECT m.id,m.rank_season_version,m.result_sequence,m.result_kind,m.rating_policy,m.rating_processed_at,
                   m.result_recorded_at,m.start_roster_locked,m.tournament_team1_id,m.tournament_team2_id,m.winner_tournament_team_id
            FROM matches m WHERE m.rank_season_id=? AND m.status='COMPLETED'
            ORDER BY m.result_sequence,m.id
            """,
                        (row, index) ->
                                new ResultEvidence(
                                        row.getLong(1),
                                        row.getObject(2, Integer.class),
                                        row.getObject(3, Long.class),
                                        row.getString(4),
                                        row.getString(5),
                                        row.getTimestamp(6) != null,
                                        row.getTimestamp(7) != null,
                                        row.getBoolean(8),
                                        row.getObject(9, Long.class),
                                        row.getObject(10, Long.class),
                                        row.getObject(11, Long.class)),
                        id);
        if (events.size() != season.resultSequence())
            blockers.add("Số thứ tự kết quả không khớp với số trận đã ghi.");
        Map<Long, Replay> replay = new HashMap<>();
        jdbc.query(
                """
            SELECT user_id,rating_points,rank_tier,ranked_matches,wins,losses,draws
            FROM rank_season_legacy_baselines WHERE season_id=?
            """,
                row -> {
                    replay.put(
                            row.getLong(1),
                            new Replay(
                                    row.getInt(2),
                                    row.getString(3),
                                    row.getInt(4),
                                    row.getInt(5),
                                    row.getInt(6),
                                    row.getInt(7)));
                },
                id);
        for (int index = 0; index < events.size(); index++) {
            var event = events.get(index);
            if (!Objects.equals(event.sequence(), index + 1L)
                    || !Objects.equals(event.version(), season.version() - 1)
                    || !event.recorded()
                    || !event.rosterLocked()
                    || !validPolicy(event)) {
                blockers.add(
                        "Thiếu bằng chứng hoặc sai thứ tự kết quả ở trận #" + event.id() + ".");
                continue;
            }
            if (!replayEvent(event, replay)) {
                blockers.add(
                        "Đội hình hoặc lịch sử điểm không nhất quán ở trận #" + event.id() + ".");
            }
        }
        jdbc.query(
                """
            SELECT user_id,rating_points,rank_tier,ranked_matches,wins,losses,draws
            FROM user_sport_ranks WHERE sport_id=?
            """,
                row -> {
                    long userId = row.getLong(1);
                    var expected = replay.remove(userId);
                    if (expected == null) expected = Replay.NEW_PLAYER;
                    var actual =
                            new Replay(
                                    row.getInt(2),
                                    row.getString(3),
                                    row.getInt(4),
                                    row.getInt(5),
                                    row.getInt(6),
                                    row.getInt(7));
                    if (!expected.equals(actual))
                        blockers.add(
                                "Điểm hoặc thống kê không khớp lịch sử của người chơi #"
                                        + userId
                                        + ".");
                },
                season.sportId());
        if (!replay.isEmpty())
            blockers.add("Có người chơi trong lịch sử mùa nhưng thiếu dữ liệu rank hiện tại.");
        return new Readiness(
                id,
                season.status(),
                blockers.isEmpty(),
                season.version(),
                season.resultSequence(),
                blockers);
    }

    private boolean validPolicy(ResultEvidence event) {
        if ("FORFEIT".equals(event.kind()))
            return !event.rated() && "ADMIN_NO_RATING_V1".equals(event.policy());
        return event.kind() != null
                && List.of("DRAW", "DRAW_WITH_TIEBREAK", "NORMAL_WIN_LOSS").contains(event.kind())
                && event.rated()
                && "TEAM_ELO_V1".equals(event.policy());
    }

    private boolean replayEvent(ResultEvidence event, Map<Long, Replay> replay) {
        var participants =
                jdbc.query(
                        """
            SELECT p.user_id,p.tournament_team_id,p.result,p.rating_before,p.rating_change,p.rating_after,
                   p.rank_tier_before,p.rank_tier_after,r.tournament_team_id AS started_team
            FROM match_participants p LEFT JOIN match_start_roster r ON r.match_id=p.match_id AND r.user_id=p.user_id
            WHERE p.match_id=? ORDER BY p.user_id
            """,
                        (row, index) ->
                                new ParticipantEvidence(
                                        row.getLong(1),
                                        row.getObject(2, Long.class),
                                        row.getString(3),
                                        row.getObject(4, Integer.class),
                                        row.getInt(5),
                                        row.getObject(6, Integer.class),
                                        row.getString(7),
                                        row.getString(8),
                                        row.getObject(9, Long.class)),
                        event.id());
        if (event.home() == null
                || event.away() == null
                || event.home().equals(event.away())
                || ("DRAW".equals(event.kind())
                        ? event.winner() != null
                        : !event.home().equals(event.winner())
                                && !event.away().equals(event.winner()))
                || participants.stream().noneMatch(p -> event.home().equals(p.team()))
                || participants.stream().noneMatch(p -> event.away().equals(p.team()))
                || participants.size()
                        != count(
                                "SELECT COUNT(*) FROM match_start_roster WHERE match_id=?",
                                event.id())) return false;
        boolean valid = true;
        double homeAverage = average(event.home(), participants, replay);
        double awayAverage = average(event.away(), participants, replay);
        for (var player : participants) {
            var before = replay.getOrDefault(player.user(), Replay.NEW_PLAYER);
            String outcome =
                    switch (event.kind()) {
                        case "FORFEIT" -> "FORFEIT";
                        case "DRAW", "DRAW_WITH_TIEBREAK" -> "DRAW";
                        default -> Objects.equals(player.team(), event.winner()) ? "WIN" : "LOSS";
                    };
            boolean home = event.home().equals(player.team());
            double score =
                    switch (outcome) {
                        case "WIN" -> 1.0;
                        case "DRAW" -> 0.5;
                        default -> 0.0;
                    };
            int expectedDelta =
                    "FORFEIT".equals(outcome)
                            ? 0
                            : Math.max(
                                            0,
                                            before.points()
                                                    + elo.delta(
                                                            home ? homeAverage : awayAverage,
                                                            home ? awayAverage : homeAverage,
                                                            score))
                                    - before.points();
            if (player.team() == null
                    || !player.team().equals(player.startedTeam())
                    || (!player.team().equals(event.home()) && !player.team().equals(event.away()))
                    || !outcome.equals(player.result())
                    || !Objects.equals(before.points(), player.before())
                    || !before.tier().equals(player.beforeTier())
                    || player.after() == null
                    || player.after() < 0
                    || (long) before.points() + player.delta() != player.after()
                    || !elo.tier(player.after()).equals(player.afterTier())
                    || player.delta() != expectedDelta) {
                valid = false;
                continue;
            }
            replay.put(player.user(), before.apply(player.after(), player.afterTier(), outcome));
        }
        return valid;
    }

    private double average(Long team, List<ParticipantEvidence> rows, Map<Long, Replay> replay) {
        return rows.stream()
                .filter(player -> team.equals(player.team()))
                .mapToInt(player -> replay.getOrDefault(player.user(), Replay.NEW_PLAYER).points())
                .average()
                .orElseThrow();
    }

    public void lockSport(long sportId) {
        if (jdbc.queryForList("SELECT id FROM sports WHERE id=? FOR UPDATE", Long.class, sportId)
                .isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy môn thể thao.");
        }
    }

    public Long admission(long sportId) {
        Season season = live(sportId);
        if (season != null && "ACTIVE".equals(season.status()) && inWindow(season))
            return season.id();
        if (season != null
                || count(
                                "SELECT COUNT(*) FROM rank_seasons WHERE sport_id=? AND status='CLOSED'",
                                sportId)
                        > 0) {
            throw new ConflictException("Môn này không có mùa xếp hạng đang mở.");
        }
        return null;
    }

    public long allocateResultSequence(long sportId, long seasonId, Integer startVersion) {
        validateResult(sportId, seasonId);
        var season = get(seasonId);
        int activeVersion =
                "CLOSING".equals(season.status()) ? season.version() - 1 : season.version();
        if (startVersion == null || startVersion != activeVersion) {
            throw new ConflictException("Phiên bản mùa của trận không khớp với lúc bắt đầu.");
        }
        jdbc.update(
                "UPDATE rank_seasons SET result_sequence=result_sequence+1 WHERE id=?", seasonId);
        return get(seasonId).resultSequence();
    }

    public void validateResult(long sportId, Long seasonId) {
        if (seasonId == null) {
            if (live(sportId) != null)
                throw new ConflictException("Trận xếp hạng chưa được gắn mùa.");
            return;
        }
        var season = get(seasonId);
        if (season.sportId() != sportId
                || (!"ACTIVE".equals(season.status()) && !"CLOSING".equals(season.status()))) {
            throw new ConflictException("Mùa của trận không còn nhận kết quả.");
        }
    }

    @Transactional(readOnly = true)
    public Season get(long id) {
        return read("WHERE id=?", id).stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mùa xếp hạng."));
    }

    @Transactional(readOnly = true)
    public List<Season> list(long sportId) {
        return read("WHERE sport_id=? ORDER BY season_number DESC", sportId);
    }

    private Season live(long sportId) {
        var seasons = read("WHERE sport_id=? AND status IN ('ACTIVE','CLOSING')", sportId);
        return seasons.isEmpty() ? null : seasons.getFirst();
    }

    private Season locked(long id) {
        var season = get(id);
        lockSport(season.sportId());
        return get(id);
    }

    private List<Season> read(String filter, long key) {
        return jdbc.query(
                "SELECT id,sport_id,season_number,name,start_at,end_at,status,closed_at,version,result_sequence FROM rank_seasons "
                        + filter,
                (row, index) ->
                        new Season(
                                row.getLong(1),
                                row.getLong(2),
                                row.getInt(3),
                                row.getString(4),
                                row.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC),
                                row.getObject(6, LocalDateTime.class).toInstant(ZoneOffset.UTC),
                                row.getString(7),
                                row.getTimestamp(8) == null
                                        ? null
                                        : row.getObject(8, LocalDateTime.class)
                                                .toInstant(ZoneOffset.UTC),
                                row.getInt(9),
                                row.getLong(10)),
                key);
    }

    private long count(String query, Object... args) {
        return jdbc.queryForObject(query, Long.class, args);
    }

    private boolean inWindow(Season season) {
        LocalDateTime now = now();
        return !now.isBefore(utc(season.startAt())) && now.isBefore(utc(season.endAt()));
    }

    private LocalDateTime now() {
        return utc(Instant.now());
    }

    private LocalDateTime utc(Instant value) {
        return LocalDateTime.ofInstant(value.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }

    private record RankRow(
            long id,
            long userId,
            int points,
            String tier,
            int matches,
            int wins,
            int losses,
            int draws) {}

    public record Season(
            long id,
            long sportId,
            int seasonNumber,
            String name,
            Instant startAt,
            Instant endAt,
            String status,
            Instant closedAt,
            int version,
            long resultSequence) {}

    public record DueSeason(long id, String status) {}

    public record VoidResult(boolean success, String code, long seasonId, Instant voidedAt) {}

    public record Readiness(
            long seasonId,
            String status,
            boolean ready,
            int version,
            long resultSequence,
            List<String> blockers) {}

    private record ResultEvidence(
            long id,
            Integer version,
            Long sequence,
            String kind,
            String policy,
            boolean rated,
            boolean recorded,
            boolean rosterLocked,
            Long home,
            Long away,
            Long winner) {}

    private record ParticipantEvidence(
            long user,
            Long team,
            String result,
            Integer before,
            int delta,
            Integer after,
            String beforeTier,
            String afterTier,
            Long startedTeam) {}

    private record Replay(int points, String tier, int games, int wins, int losses, int draws) {
        static final Replay NEW_PLAYER = new Replay(0, "IRON", 0, 0, 0, 0);

        Replay apply(int points, String tier, String outcome) {
            return new Replay(
                    points,
                    tier,
                    games + ("FORFEIT".equals(outcome) ? 0 : 1),
                    wins + ("WIN".equals(outcome) ? 1 : 0),
                    losses + ("LOSS".equals(outcome) ? 1 : 0),
                    draws + ("DRAW".equals(outcome) ? 1 : 0));
        }
    }
}
