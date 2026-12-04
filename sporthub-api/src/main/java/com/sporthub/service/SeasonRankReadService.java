package com.sporthub.service;

import com.sporthub.config.WorkflowRuntimeReady;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.UserRepository;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SeasonRankReadService {
    private final MatchLifecycleService matches;
    private final ObjectProvider<WorkflowRuntimeReady> readiness;
    private final UserRepository users;

    public record SeasonView(
            long id,
            long sportId,
            int seasonNumber,
            String name,
            String status,
            Instant startAt,
            Instant endAt,
            Instant closedAt) {}

    public record Standing(
            long userId,
            String username,
            String fullName,
            String avatarUrl,
            int position,
            int ratingPoints,
            String rankTier,
            int rankedMatches,
            int wins,
            int losses,
            int draws,
            Integer nextSeasonInitialRating) {}

    public record Board(
            SeasonView season,
            String dataStatus,
            List<Standing> items,
            long total,
            int page,
            int size) {}

    public record Own(
            SeasonView season, String dataStatus, Standing current, Standing finalResult) {}

    public record Page<T>(List<T> items, long total, int page, int size) {}

    private EntityManager unit(String username) {
        var user =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        if (user.getStatus() != UserStatus.ACTIVE)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var ready = readiness.getIfAvailable();
        if (ready == null)
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "SEASON_READ_NOT_READY");
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return em;
    }

    void requireActiveReader(String username) {
        unit(username);
    }

    private List<RankSeasonEntity> catalog(EntityManager em, long sport) {
        if (sport <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (em.find(Sport.class, sport) == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return em.createQuery(
                        "select s from RankSeasonEntity s where s.sportId=:sport order by s.seasonNumber desc",
                        RankSeasonEntity.class)
                .setParameter("sport", sport)
                .getResultList();
    }

    public Page<SeasonView> seasons(
            String username, long sport, String search, int page, int size) {
        bounds(page, size);
        var all =
                catalog(unit(username), sport).stream()
                        .filter(
                                s ->
                                        search == null
                                                || s.getName()
                                                        .toLowerCase(Locale.ROOT)
                                                        .contains(search.toLowerCase(Locale.ROOT))
                                                || Integer.toString(s.getSeasonNumber())
                                                        .equals(search))
                        .map(SeasonRankReadService::view)
                        .toList();
        return new Page<>(slice(all, page, size), all.size(), page, size);
    }

    public Map<String, Object> current(String username, long sport) {
        var all =
                catalog(unit(username), sport).stream()
                        .filter(
                                s ->
                                        s.getStatus() == SeasonStatus.ACTIVE
                                                || s.getStatus() == SeasonStatus.CLOSING)
                        .toList();
        var result = new HashMap<String, Object>();
        result.put("season", all.size() == 1 ? view(all.getFirst()) : null);
        result.put(
                "dataStatus",
                all.size() > 1
                        ? "AMBIGUOUS_CURRENT_SEASON"
                        : all.isEmpty() ? "NO_CURRENT_SEASON" : "CURRENT");
        return result;
    }

    public Board leaderboard(String username, long sport, long season, int page, int size) {
        bounds(page, size);
        var em = unit(username);
        var s = selected(em, sport, season);
        var result = project(em, s);
        return new Board(
                view(s),
                result.status,
                slice(result.rows, page, size),
                result.rows.size(),
                page,
                size);
    }

    public Own own(String username, long sport, long season) {
        var em = unit(username);
        var user = users.findByUsername(username).orElseThrow();
        var s = selected(em, sport, season);
        var result = project(em, s);
        var standing =
                result.rows.stream()
                        .filter(r -> r.userId() == user.getId())
                        .findFirst()
                        .orElse(null);
        String status =
                standing != null
                        ? result.status
                        : result.status.equals("FINAL")
                                ? "NO_SNAPSHOT_FOR_USER"
                                : Set.of("CURRENT", "PROVISIONAL_CLOSING").contains(result.status)
                                        ? "NOT_ENROLLED"
                                        : result.status;
        return new Own(
                view(s),
                status,
                s.getStatus() == SeasonStatus.CLOSED ? null : standing,
                s.getStatus() == SeasonStatus.CLOSED ? standing : null);
    }

    public Page<Own> history(String username, Long sport, Long season, int page, int size) {
        if (page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size
                || sport != null && sport <= 0
                || season != null && season <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var em = unit(username);
        long user = users.findByUsername(username).orElseThrow().getId();
        String where =
                " where (:sport is null or s.sportId=:sport) and (:season is null or s.id=:season) and (exists(select e.id from UserSeasonEnrollmentEntity e where e.seasonId=s.id and e.userId=:user) or exists(select r.id from UserSeasonRankResultEntity r where r.seasonId=s.id and r.userId=:user))";
        long total =
                em.createQuery("select count(s) from RankSeasonEntity s" + where, Long.class)
                        .setParameter("sport", sport)
                        .setParameter("season", season)
                        .setParameter("user", user)
                        .getSingleResult();
        var selected =
                em.createQuery(
                                "select s from RankSeasonEntity s"
                                        + where
                                        + " order by s.startAt desc,s.id desc",
                                RankSeasonEntity.class)
                        .setParameter("sport", sport)
                        .setParameter("season", season)
                        .setParameter("user", user)
                        .setFirstResult(page * size)
                        .setMaxResults(size)
                        .getResultList();
        var items = new ArrayList<Own>();
        for (var s : selected) {
            var projection = project(em, s);
            var standing =
                    projection.rows.stream()
                            .filter(r -> r.userId() == user)
                            .findFirst()
                            .orElse(null);
            if (standing == null && !projection.status.equals("VOIDED_NO_ACHIEVEMENT"))
                throw unavailable();
            items.add(
                    new Own(
                            view(s),
                            projection.status,
                            s.getStatus() == SeasonStatus.CLOSED ? null : standing,
                            s.getStatus() == SeasonStatus.CLOSED ? standing : null));
        }
        return new Page<>(List.copyOf(items), total, page, size);
    }

    private RankSeasonEntity selected(EntityManager em, long sport, long season) {
        return catalog(em, sport).stream()
                .filter(s -> s.getId() == season)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private record Projection(String status, List<Standing> rows) {}

    private Projection project(EntityManager em, RankSeasonEntity season) {
        if (season.getStatus() == SeasonStatus.UPCOMING)
            return new Projection("SCHEDULED", List.of());
        if (season.getStatus() == SeasonStatus.VOIDED)
            return new Projection("VOIDED_NO_ACHIEVEMENT", List.of());
        if (season.getStatus() == SeasonStatus.CLOSED) {
            var rows =
                    em.createQuery(
                                    "select r from UserSeasonRankResultEntity r where r.seasonId=:s order by r.finalPosition",
                                    UserSeasonRankResultEntity.class)
                            .setParameter("s", season.getId())
                            .getResultList();
            var audits =
                    em.createQuery(
                                    "select a from RankSeasonFinalizationAuditEntity a where a.seasonId=:s",
                                    RankSeasonFinalizationAuditEntity.class)
                            .setParameter("s", season.getId())
                            .getResultList();
            verifyFinal(season, rows, audits);
            return new Projection(
                    "FINAL",
                    rows.stream()
                            .map(
                                    r ->
                                            standing(
                                                    em,
                                                    r.getUserId(),
                                                    r.getFinalPosition(),
                                                    r.getFinalRating(),
                                                    r.getFinalTier(),
                                                    r.getRankedMatches(),
                                                    r.getWins(),
                                                    r.getLosses(),
                                                    r.getDraws(),
                                                    r.getNextSeasonInitialRating()))
                            .toList());
        }
        var audits =
                em.createQuery(
                                "select a from RankSeasonLifecycleAuditEntity a where a.seasonId=:s and a.newStatus='ACTIVE'",
                                RankSeasonLifecycleAuditEntity.class)
                        .setParameter("s", season.getId())
                        .getResultList();
        if (audits.size() != 1
                || season.getEnrollmentActivatedAt() == null
                || !Objects.equals(
                        audits.getFirst().getOccurredAt(), season.getEnrollmentActivatedAt())
                || audits.getFirst().getSportId() != season.getSportId()) throw unavailable();
        var activation = audits.getFirst();
        if (activation.getSeasonId() != season.getId()
                || !"UPCOMING".equals(activation.getPreviousStatus())
                || !"ACTIVE".equals(activation.getNewStatus())
                || activation.getPreviousVersion() + 1 != activation.getNewVersion()
                || season.getEnrollmentActivatedAt().isBefore(season.getStartAt())
                || !season.getEnrollmentActivatedAt().isBefore(season.getEndAt())
                || (season.getStatus() == SeasonStatus.ACTIVE
                        ? activation.getNewVersion() != season.getVersion()
                        : activation.getNewVersion() >= season.getVersion())) throw unavailable();
        var enrollments =
                em.createQuery(
                                "select e from UserSeasonEnrollmentEntity e where e.seasonId=:s",
                                UserSeasonEnrollmentEntity.class)
                        .setParameter("s", season.getId())
                        .getResultList();
        var ranks =
                em.createQuery(
                                "select r from UserSportRank r where r.sport.id=:sport order by r.ratingPoints desc,r.user.id",
                                UserSportRank.class)
                        .setParameter("sport", season.getSportId())
                        .getResultList();
        var baseline = new HashMap<Long, UserSeasonEnrollmentEntity>();
        for (var e : enrollments) if (baseline.put(e.getUserId(), e) != null) throw unavailable();
        var rows = new ArrayList<Standing>();
        for (var rank : ranks) {
            var e = baseline.remove(rank.getUser().getId());
            if (e == null) continue;
            var data =
                    new Rank(
                            rank.getId(),
                            rank.getUser().getId(),
                            rank.getSport().getId(),
                            rank.getRatingPoints(),
                            rank.getRankTier(),
                            rank.getRankedMatches(),
                            rank.getWins(),
                            rank.getLosses(),
                            rank.getDraws());
            try {
                RankCreationPolicy.requireMatchingEnrollment(season.snapshot(), data, e.snapshot());
            } catch (RuntimeException corrupt) {
                throw unavailable();
            }
            if (e.getActivationVersion() != audits.getFirst().getNewVersion()) throw unavailable();
            rows.add(
                    standing(
                            em,
                            data.userId(),
                            rows.size() + 1,
                            data.ratingPoints(),
                            data.rankTier(),
                            data.rankedMatches() - e.getBaselineRankedMatches(),
                            data.wins() - e.getBaselineWins(),
                            data.losses() - e.getBaselineLosses(),
                            data.draws() - e.getBaselineDraws(),
                            null));
        }
        if (!baseline.isEmpty()) throw unavailable();
        return new Projection(
                season.getStatus() == SeasonStatus.ACTIVE ? "CURRENT" : "PROVISIONAL_CLOSING",
                List.copyOf(rows));
    }

    static void verifyFinal(
            RankSeasonEntity season,
            List<UserSeasonRankResultEntity> rows,
            List<RankSeasonFinalizationAuditEntity> audits) {
        if (audits.size() != 1) throw unavailable();
        var audit = audits.getFirst();
        if (audit.getSeasonId() != season.getId()
                || audit.getSportId() != season.getSportId()
                || audit.getNewVersion() != season.getVersion()
                || audit.getPreviousVersion() + 1 != audit.getNewVersion()
                || !"FINALIZED".equals(audit.getOutcome())
                || !"RANK_SEASON_FINALIZATION_V1".equals(audit.getPolicyId())
                || !Objects.equals(audit.getFinalizedAt(), season.getClosedAt())
                || rows.isEmpty()
                || audit.getSnapshotCount() != rows.size()) throw unavailable();
        var fields = new ArrayList<Object>(List.of("JAVA_SEASON_SNAPSHOT_V1"));
        var ids = new HashSet<Long>();
        for (var r : rows) {
            if (r.getSeasonId() != season.getId()
                    || !ids.add(r.getUserId())
                    || r.getFinalPosition() <= 0
                    || !RankCreationPolicy.validCounters(
                            r.getRankedMatches(), r.getWins(), r.getLosses(), r.getDraws())
                    || !Objects.equals(r.getArchivedAt(), audit.getFinalizedAt())
                    || !EloPolicy.tier(r.getFinalRating()).equals(r.getFinalTier())
                    || r.getNextSeasonInitialRating() != EloPolicy.resetRating(r.getFinalRating()))
                throw unavailable();
            fields.add(
                    new UserSeasonRankResultEntity.Data(
                            r.getSeasonId(),
                            r.getUserId(),
                            r.getFinalRating(),
                            r.getFinalTier(),
                            r.getFinalPosition(),
                            r.getRankedMatches(),
                            r.getWins(),
                            r.getLosses(),
                            r.getDraws(),
                            r.getNextSeasonInitialRating(),
                            r.getArchivedAt()));
        }
        if (!SeasonFingerprint.hash(fields).equals(audit.getSnapshotFingerprint()))
            throw unavailable();
    }

    private Standing standing(
            EntityManager em,
            long id,
            int position,
            int elo,
            String tier,
            int games,
            int wins,
            int losses,
            int draws,
            Integer next) {
        var u = em.find(User.class, id);
        if (u == null) throw unavailable();
        var p = u.getProfile();
        return new Standing(
                id,
                u.getUsername(),
                p == null ? null : p.getFullName(),
                p == null ? null : p.getAvatarUrl(),
                position,
                elo,
                tier,
                games,
                wins,
                losses,
                draws,
                next);
    }

    private static SeasonView view(RankSeasonEntity s) {
        return new SeasonView(
                s.getId(),
                s.getSportId(),
                s.getSeasonNumber(),
                s.getName(),
                s.getStatus().name(),
                s.getStartAt(),
                s.getEndAt(),
                s.getClosedAt());
    }

    private static void bounds(int page, int size) {
        if (page < 1 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static <T> List<T> slice(List<T> rows, int page, int size) {
        int from = (int) Math.min(rows.size(), (long) (page - 1) * size);
        return rows.subList(from, Math.min(rows.size(), from + size));
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "SEASON_EVIDENCE_UNAVAILABLE");
    }
}
