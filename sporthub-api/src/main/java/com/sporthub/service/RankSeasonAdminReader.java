package com.sporthub.service;

import com.sporthub.exception.ResourceNotFoundException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class RankSeasonAdminReader {
    private static final Set<String> STATUSES =
            Set.of("UPCOMING", "ACTIVE", "CLOSING", "CLOSED", "VOIDED");
    private static final String SEASON_FROM =
            " FROM rank_seasons s JOIN sports sp ON sp.id=s.sport_id ";
    private static final String SEASON_COLUMNS =
            """
SELECT s.id,s.sport_id,s.season_number,s.name,s.status,s.version,s.start_at,s.end_at,
    s.enrollment_activated_at,s.closed_at,s.voided_at,s.reset_ratio,s.result_sequence,sp.name sport_name,
    (SELECT COUNT(*) FROM user_season_enrollments e WHERE e.season_id=s.id) enrollments,
    (SELECT COUNT(*) FROM matches m WHERE m.rank_season_id=s.id) matches,
    (SELECT COUNT(*) FROM matches m WHERE m.rank_season_id=s.id AND m.status='COMPLETED') completed,
    (SELECT COUNT(*) FROM matches m WHERE m.rank_season_id=s.id AND m.status NOT IN ('COMPLETED','CANCELLED')) pending,
    (SELECT COUNT(*) FROM user_season_rank_results rs WHERE rs.season_id=s.id) snapshots
""";

    private static final String INVALID_SEASON = "(s.start_at>=s.end_at OR s.version<1)";
    private static final String INVALID_ACTIVATION =
            """
            ((s.status IN ('ACTIVE','CLOSING','CLOSED') OR s.enrollment_activated_at IS NOT NULL)
                AND (s.enrollment_activated_at IS NULL OR s.enrollment_activated_at<s.start_at
                    OR s.enrollment_activated_at>=s.end_at))
            """;
    private static final String ENROLLMENT_FROM =
            """
            FROM user_season_enrollments e JOIN rank_seasons s ON s.id=e.season_id
            LEFT JOIN user_sport_ranks r ON r.id=e.user_sport_rank_id
            """;
    private static final String INVALID_ENROLLMENT =
            """
(e.sport_id<>s.sport_id OR r.id IS NULL OR r.user_id<>e.user_id OR r.sport_id<>e.sport_id
    OR e.activation_version<=0
    OR (s.status='ACTIVE' AND e.activation_version<>s.version)
    OR (s.status<>'ACTIVE' AND e.activation_version>=s.version)
    OR s.enrollment_activated_at IS NULL OR e.enrolled_at<s.enrollment_activated_at
    OR e.enrolled_at<>e.created_at OR e.enrolled_at<s.start_at OR e.enrolled_at>=s.end_at)
""";
    private static final String MATCH_FROM =
            """
            FROM matches m JOIN rank_seasons s ON s.id=m.rank_season_id
            LEFT JOIN tournaments t ON t.id=m.tournament_id
            """;
    private static final String INVALID_MATCH =
            "(t.id IS NULL OR t.sport_id<>s.sport_id OR m.start_version IS NULL OR m.policy_id IS"
                + " NULL)";
    private static final String SPORT_DIAGNOSTICS =
            """
WITH checks AS (
    SELECT sp.id,sp.name,
        (SELECT COUNT(*) FROM rank_seasons s WHERE s.sport_id=sp.id) season_count,
        (SELECT COUNT(*) FROM user_sport_ranks r WHERE r.sport_id=sp.id) rank_count,
        (SELECT COUNT(*) FROM matches m JOIN rank_seasons s ON s.id=m.rank_season_id
            WHERE s.sport_id=sp.id) match_count,
        EXISTS(SELECT 1 FROM rank_seasons s WHERE s.sport_id=sp.id AND %s) invalid_season,
        EXISTS(SELECT 1 FROM rank_seasons s WHERE s.sport_id=sp.id AND %s) invalid_activation,
        EXISTS(SELECT 1 %s WHERE s.sport_id=sp.id AND %s) invalid_enrollment,
        EXISTS(SELECT 1 %s WHERE s.sport_id=sp.id AND %s) invalid_match
    FROM sports sp %s
)
""";
    private final JdbcTemplate jdbc;

    public RankSeasonAdminReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Page<T>(List<T> items, int page, int size, long total) {}

    public record Season(
            String id,
            String sportId,
            String sportName,
            int seasonNumber,
            String name,
            String status,
            int version,
            Instant startAt,
            Instant endAt,
            Instant activatedAt,
            Instant closedAt,
            Instant voidedAt,
            BigDecimal resetRatio,
            String resultSequence,
            long enrollmentCount,
            long boundMatchCount,
            long completedMatchCount,
            long pendingMatchCount,
            long snapshotCount) {}

    public record Audit(
            String id,
            String source,
            String actorUserId,
            String previousStatus,
            String newStatus,
            int previousVersion,
            int newVersion,
            Instant occurredAt,
            String reason,
            Integer snapshotCount) {}

    public record Detail(Season season, Page<Audit> audits, Audit finalization, Audit voidAudit) {}

    public record Finding(
            String code,
            String description,
            String scope,
            String relatedId,
            boolean blocksEvidence) {}

    public record RankRow(
            String id,
            String userId,
            String rankId,
            Integer currentRating,
            String rankTier,
            Integer activationVersion,
            String enrollmentSource,
            List<Finding> findings) {}

    public record MatchRow(
            String id,
            String tournamentId,
            String status,
            String resultSequence,
            String policy,
            List<Finding> findings) {}

    public record Readiness(
            String seasonId,
            String status,
            String lifecycle,
            Instant activationProof,
            String dataReadiness,
            Instant capturedAtUtc,
            boolean evidenceConsistent,
            boolean candidateGateEligible,
            String finalizationEvidence,
            String voidEvidence,
            long enrollmentCount,
            long boundMatchCount,
            long completedMatchCount,
            long pendingMatchCount,
            List<Finding> findings,
            Page<RankRow> ranks,
            Page<MatchRow> matches) {
        public Readiness withTerminalEvidence(String finalize, String empty) {
            boolean verified =
                    ("VERIFIED".equals(finalize) || "VERIFIED".equals(empty))
                            && findings.stream().noneMatch(Finding::blocksEvidence);
            return new Readiness(
                    seasonId,
                    status,
                    lifecycle,
                    activationProof,
                    verified ? "EVIDENCE_CONSISTENT" : dataReadiness,
                    capturedAtUtc,
                    verified,
                    verified && "VERIFIED".equals(finalize),
                    finalize,
                    empty,
                    enrollmentCount,
                    boundMatchCount,
                    completedMatchCount,
                    pendingMatchCount,
                    verified ? List.of() : findings,
                    ranks,
                    matches);
        }
    }

    public record SportCheck(
            String id,
            String name,
            long seasonCount,
            long rankCount,
            long matchCount,
            String dataReadiness,
            List<Finding> findings) {}

    public record Overview(
            List<SportCheck> items,
            int page,
            int size,
            long total,
            long needsReviewCount,
            long consistentCount,
            long conflictCount,
            Instant capturedAtUtc,
            String dataReadiness) {}

    public Page<Season> list(
            Long sport, String status, String category, String search, int page, int size) {
        long offset = offset(page, size);
        var where = new StringBuilder(" WHERE 1=1 ");
        var args = new ArrayList<Object>();
        if (sport != null) {
            requireSport(sport);
            where.append("AND s.sport_id=? ");
            args.add(sport);
        }
        if (status != null && !status.isBlank()) {
            if (!STATUSES.contains(status))
                throw new IllegalArgumentException("INVALID_SEASON_STATUS");
            where.append("AND s.status=? ");
            args.add(status);
        }
        if (category != null && !category.isBlank()) {
            where.append(
                    switch (category) {
                        case "current" -> "AND s.status IN ('ACTIVE','CLOSING') ";
                        case "upcoming" -> "AND s.status='UPCOMING' ";
                        case "history" -> "AND s.status IN ('CLOSED','VOIDED') ";
                        default -> throw new IllegalArgumentException("INVALID_SEASON_CATEGORY");
                    });
        }
        if (search != null && !search.isBlank()) {
            String term = search.strip();
            if (term.length() > 150) throw new IllegalArgumentException("INVALID_SEASON_SEARCH");
            where.append(
                    "AND (LOCATE(LOWER(?), LOWER(s.name))>0 OR CAST(s.season_number AS CHAR)=?) ");
            args.add(term);
            args.add(term);
        }
        long total = count("SELECT COUNT(*)" + SEASON_FROM + where, args.toArray());
        args.add(size);
        args.add(offset);
        return new Page<>(
                jdbc.query(
                        SEASON_COLUMNS
                                + SEASON_FROM
                                + where
                                + " ORDER BY s.sport_id,s.season_number DESC,s.id DESC LIMIT ?"
                                + " OFFSET ?",
                        (rs, row) -> season(rs),
                        args.toArray()),
                page,
                size,
                total);
    }

    public Detail detail(long id, Long sport, int auditPage, int auditSize) {
        long offset = offset(auditPage, auditSize);
        Season season = requiredSeason(id, sport);
        long total =
                count("SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=?", id);
        var history =
                jdbc.query(
                        """
SELECT id,source,actor_user_id,previous_status,new_status,previous_version,new_version,occurred_at
FROM rank_season_lifecycle_audits WHERE season_id=?
ORDER BY new_version DESC,id DESC LIMIT ? OFFSET ?
""",
                        (rs, row) ->
                                new Audit(
                                        rs.getString("id"),
                                        rs.getString("source"),
                                        rs.getString("actor_user_id"),
                                        rs.getString("previous_status"),
                                        rs.getString("new_status"),
                                        rs.getInt("previous_version"),
                                        rs.getInt("new_version"),
                                        utc(rs, "occurred_at"),
                                        null,
                                        null),
                        id,
                        auditSize,
                        offset);
        var finals =
                jdbc.query(
                        """
SELECT id,actor_user_id,previous_version,new_version,finalized_at,snapshot_count
FROM rank_season_finalization_audits WHERE season_id=? AND sport_id=?
""",
                        (rs, row) ->
                                new Audit(
                                        rs.getString("id"),
                                        "MANUAL",
                                        rs.getString("actor_user_id"),
                                        "CLOSING",
                                        "CLOSED",
                                        rs.getInt("previous_version"),
                                        rs.getInt("new_version"),
                                        utc(rs, "finalized_at"),
                                        null,
                                        rs.getInt("snapshot_count")),
                        id,
                        season.sportId());
        var voids =
                jdbc.query(
                        """
SELECT a.id,a.actor_user_id,a.previous_status,a.previous_version,a.voided_at,a.reason,
       s.version AS current_version
FROM rank_season_void_audits a JOIN rank_seasons s ON s.id=a.season_id AND s.sport_id=a.sport_id
WHERE a.season_id=? AND a.sport_id=?
""",
                        (rs, row) ->
                                new Audit(
                                        rs.getString("id"),
                                        "MANUAL",
                                        rs.getString("actor_user_id"),
                                        rs.getString("previous_status"),
                                        "VOIDED",
                                        rs.getInt("previous_version"),
                                        rs.getInt("current_version"),
                                        utc(rs, "voided_at"),
                                        rs.getString("reason"),
                                        null),
                        id,
                        season.sportId());
        return new Detail(
                season,
                new Page<>(history, auditPage, auditSize, total),
                finals.stream().findFirst().orElse(null),
                voids.stream().findFirst().orElse(null));
    }

    public Readiness readiness(long id, Long sport, int page, int size) {
        long offset = offset(page, size);
        Season season = requiredSeason(id, sport);
        var findings = new ArrayList<Finding>();
        if (!season.startAt().isBefore(season.endAt()) || season.version() < 1) {
            findings.add(
                    finding(
                            "SEASON_WINDOW_INVALID",
                            "Khoảng thời gian hoặc phiên bản mùa không hợp lệ.",
                            "SEASON",
                            season.id()));
        }
        if (count("SELECT COUNT(*) FROM rank_seasons s WHERE s.id=? AND " + INVALID_ACTIVATION, id)
                > 0) {
            findings.add(
                    finding(
                            "ACTIVATION_PROOF_INVALID",
                            "Thiếu minh chứng kích hoạt nằm trong khoảng thời gian mùa.",
                            "SEASON",
                            season.id()));
        }
        String enrollmentScope = ENROLLMENT_FROM + " WHERE e.season_id=? ";
        if (count("SELECT COUNT(*) " + enrollmentScope + "AND " + INVALID_ENROLLMENT, id) > 0) {
            findings.add(
                    finding(
                            "ENROLLMENT_SCOPE_INVALID",
                            "Có Enrollment sai phạm vi, phiên bản hoặc thời gian.",
                            "SEASON",
                            season.id()));
        }
        if (count(
                        "SELECT COUNT(*) "
                                + MATCH_FROM
                                + " WHERE m.rank_season_id=? AND "
                                + INVALID_MATCH,
                        id)
                > 0) {
            findings.add(
                    finding(
                            "MATCH_SCOPE_INVALID",
                            "Có trận gắn mùa thiếu phạm vi hoặc thông tin bắt đầu.",
                            "SEASON",
                            season.id()));
        }
        if (season.pendingMatchCount() > 0) {
            findings.add(
                    finding(
                            "PENDING_MATCHES",
                            "Mùa còn trận chưa hoàn tất cần đối soát.",
                            "SEASON",
                            season.id()));
        }
        var ranks =
                jdbc.query(
                        """
SELECT e.id,e.user_id,e.user_sport_rank_id,e.activation_version,e.enrollment_source,
       r.rating_points,r.rank_tier,
"""
                                + INVALID_ENROLLMENT
                                + " AS invalid_scope "
                                + enrollmentScope
                                + " ORDER BY e.id LIMIT ? OFFSET ?",
                        (rs, row) ->
                                new RankRow(
                                        rs.getString("id"),
                                        rs.getString("user_id"),
                                        rs.getString("user_sport_rank_id"),
                                        rs.getObject("rating_points", Integer.class),
                                        rs.getString("rank_tier"),
                                        rs.getObject("activation_version", Integer.class),
                                        rs.getString("enrollment_source"),
                                        rs.getBoolean("invalid_scope")
                                                ? List.of(
                                                        finding(
                                                                "ENROLLMENT_SCOPE_INVALID",
                                                                "Enrollment sai phạm vi, phiên bản"
                                                                    + " hoặc thời gian.",
                                                                "ENROLLMENT",
                                                                rs.getString("id")))
                                                : List.of()),
                        id,
                        size,
                        offset);
        var matches =
                jdbc.query(
                        """
                        SELECT m.id,m.tournament_id,m.status,m.result_sequence,m.policy_id,
                        """
                                + INVALID_MATCH
                                + " AS invalid_scope "
                                + MATCH_FROM
                                + " WHERE m.rank_season_id=? ORDER BY m.id LIMIT ? OFFSET ?",
                        (rs, row) ->
                                new MatchRow(
                                        rs.getString("id"),
                                        rs.getString("tournament_id"),
                                        rs.getString("status"),
                                        rs.getString("result_sequence"),
                                        rs.getString("policy_id"),
                                        rs.getBoolean("invalid_scope")
                                                ? List.of(
                                                        finding(
                                                                "MATCH_SCOPE_INVALID",
                                                                "Trận đấu thiếu phạm vi hoặc thông"
                                                                    + " tin bắt đầu.",
                                                                "MATCH",
                                                                rs.getString("id")))
                                                : List.of()),
                        id,
                        size,
                        offset);
        String state =
                findings.isEmpty() ? "UNKNOWN_OR_UNVERIFIABLE" : "BLOCKED_LEGACY_OR_INCONSISTENT";
        if (findings.isEmpty()) {
            findings.add(
                    new Finding(
                            "WORKFLOW_EVIDENCE_NOT_CHECKED",
                            "Đối chiếu cấu trúc không thay cho xác minh toàn bộ minh chứng kết"
                                + " quả.",
                            "SEASON",
                            season.id(),
                            false));
        }
        return new Readiness(
                season.id(),
                season.status(),
                season.status(),
                season.activatedAt(),
                state,
                Instant.now(),
                false,
                false,
                "NOT_VERIFIED",
                "NOT_VERIFIED",
                season.enrollmentCount(),
                season.boundMatchCount(),
                season.completedMatchCount(),
                season.pendingMatchCount(),
                List.copyOf(findings),
                new Page<>(ranks, page, size, season.enrollmentCount()),
                new Page<>(matches, page, size, season.boundMatchCount()));
    }

    public Overview overview(Long sport, int page, int size) {
        long offset = offset(page, size);
        if (sport != null) requireSport(sport);
        String filter = sport == null ? "" : " WHERE sp.id=?";
        Object[] whereArgs = sport == null ? new Object[0] : new Object[] {sport};
        String diagnostics =
                SPORT_DIAGNOSTICS.formatted(
                        INVALID_SEASON,
                        INVALID_ACTIVATION,
                        ENROLLMENT_FROM,
                        INVALID_ENROLLMENT,
                        MATCH_FROM,
                        INVALID_MATCH,
                        filter);
        var totals =
                jdbc.queryForObject(
                        diagnostics
                                + """
SELECT COUNT(*) total, COALESCE(SUM(season_count>0),0) needs_review,
    COALESCE(SUM(invalid_season OR invalid_activation OR invalid_enrollment OR invalid_match),0) conflicts
FROM checks
""",
                        (rs, row) ->
                                new long[] {
                                    rs.getLong("total"),
                                    rs.getLong("needs_review"),
                                    rs.getLong("conflicts")
                                },
                        whereArgs);
        var args = new ArrayList<>(Arrays.asList(whereArgs));
        args.add(size);
        args.add(offset);
        var items =
                jdbc.query(
                        diagnostics + "SELECT * FROM checks ORDER BY id LIMIT ? OFFSET ?",
                        (rs, row) -> sportCheck(rs),
                        args.toArray());
        return new Overview(
                items,
                page,
                size,
                totals[0],
                totals[1],
                0,
                totals[2],
                Instant.now(),
                totals[2] > 0
                        ? "BLOCKED_LEGACY_OR_INCONSISTENT"
                        : totals[1] > 0 ? "UNKNOWN_OR_UNVERIFIABLE" : "NOT_ESTABLISHED_NO_DATA");
    }

    private static SportCheck sportCheck(ResultSet rs) throws SQLException {
        long seasons = rs.getLong("season_count");
        String id = rs.getString("id");
        var findings = new ArrayList<Finding>();
        if (rs.getBoolean("invalid_season")) {
            findings.add(
                    finding(
                            "SEASON_WINDOW_INVALID",
                            "Có mùa sai khoảng thời gian hoặc phiên bản.",
                            "SPORT",
                            id));
        }
        if (rs.getBoolean("invalid_activation")) {
            findings.add(
                    finding(
                            "ACTIVATION_PROOF_INVALID",
                            "Có mùa thiếu hoặc sai minh chứng kích hoạt.",
                            "SPORT",
                            id));
        }
        if (rs.getBoolean("invalid_enrollment")) {
            findings.add(
                    finding(
                            "ENROLLMENT_SCOPE_INVALID",
                            "Có Enrollment sai phạm vi, phiên bản hoặc thời gian.",
                            "SPORT",
                            id));
        }
        if (rs.getBoolean("invalid_match")) {
            findings.add(
                    finding(
                            "MATCH_SCOPE_INVALID",
                            "Có trận gắn mùa thiếu phạm vi hoặc thông tin bắt đầu.",
                            "SPORT",
                            id));
        }
        String status = "BLOCKED_LEGACY_OR_INCONSISTENT";
        if (findings.isEmpty()) {
            status = seasons == 0 ? "NOT_ESTABLISHED_NO_DATA" : "UNKNOWN_OR_UNVERIFIABLE";
            if (seasons > 0) {
                findings.add(
                        new Finding(
                                "WORKFLOW_EVIDENCE_NOT_CHECKED",
                                "Mở một mùa để kiểm tra minh chứng theo phạm vi mùa.",
                                "SPORT",
                                id,
                                false));
            }
        }
        return new SportCheck(
                id,
                rs.getString("name"),
                seasons,
                rs.getLong("rank_count"),
                rs.getLong("match_count"),
                status,
                List.copyOf(findings));
    }

    public Season requiredSeason(long id, Long sport) {
        if (id <= 0 || sport != null && sport <= 0)
            throw new IllegalArgumentException("INVALID_SEASON_SCOPE");
        return jdbc
                .query(SEASON_COLUMNS + SEASON_FROM + " WHERE s.id=?", (rs, row) -> season(rs), id)
                .stream()
                .filter(row -> sport == null || row.sportId().equals(sport.toString()))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("SEASON_NOT_FOUND"));
    }

    private static Season season(ResultSet rs) throws SQLException {
        return new Season(
                rs.getString("id"),
                rs.getString("sport_id"),
                rs.getString("sport_name"),
                rs.getInt("season_number"),
                rs.getString("name"),
                rs.getString("status"),
                rs.getInt("version"),
                utc(rs, "start_at"),
                utc(rs, "end_at"),
                utc(rs, "enrollment_activated_at"),
                utc(rs, "closed_at"),
                utc(rs, "voided_at"),
                rs.getBigDecimal("reset_ratio"),
                rs.getString("result_sequence"),
                rs.getLong("enrollments"),
                rs.getLong("matches"),
                rs.getLong("completed"),
                rs.getLong("pending"),
                rs.getLong("snapshots"));
    }

    private void requireSport(long sport) {
        if (sport <= 0) throw new IllegalArgumentException("INVALID_SPORT_SCOPE");
        if (count("SELECT COUNT(*) FROM sports WHERE id=?", sport) == 0)
            throw new ResourceNotFoundException("SPORT_NOT_FOUND");
    }

    private long count(String sql, Object... args) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, args));
    }

    private static long offset(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new IllegalArgumentException("INVALID_PAGE");
        return (long) page * size;
    }

    private static Instant utc(ResultSet row, String column) throws SQLException {
        var time = row.getObject(column, LocalDateTime.class);
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    private static Finding finding(String code, String message, String scope, String id) {
        return new Finding(code, message, scope, id, true);
    }
}
