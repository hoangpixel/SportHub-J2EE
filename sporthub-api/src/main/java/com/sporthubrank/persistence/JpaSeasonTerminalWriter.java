package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.entity.UserSportRank;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;

final class JpaSeasonTerminalWriter {
    static final String FINALIZE_POLICY = "RANK_SEASON_FINALIZATION_V1",
            VOID_POLICY = "EMPTY_SEASON_VOID_V1";
    private final JpaSeasonLifecycleStore store;
    private final EntityManager em;
    private final SeasonAuthorizationPort grants;
    private final SeasonEvidencePort evidence;
    private final Clock clock;

    JpaSeasonTerminalWriter(
            JpaSeasonLifecycleStore store,
            EntityManager em,
            SeasonAuthorizationPort grants,
            SeasonEvidencePort evidence,
            Clock clock) {
        this.store = store;
        this.em = em;
        this.grants = grants;
        this.evidence = evidence;
        this.clock = clock;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new ConflictException(message);
    }

    private void authorize(SeasonLifecycleStore.Context context, long actor, boolean finalize) {
        if (actor <= 0
                || !grants.hasCurrentGrant(
                        context,
                        actor,
                        finalize
                                ? SeasonAuthorizationPort.Grant.FINALIZE_RANK_SEASONS
                                : SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS))
            throw new SecurityException("Current persisted terminal grant required");
    }

    SeasonEvidencePort.TerminalEvidence preview(
            long sport, long season, long actor, boolean finalize) {
        return inspect(sport, season, actor, finalize, 0, 0).evidence();
    }

    record Inspection(SeasonEvidencePort.TerminalEvidence evidence,
            List<Standing> standings, int total) {}

    Inspection inspect(long sport, long season, long actor, boolean finalize, int page, int size) {
        return store.execute(
                sport,
                season,
                scope -> {
                    var c = store.context(scope, season);
                    authorize(c, actor, finalize);
                    var s =
                            c.history().stream()
                                    .filter(r -> r.season().id() == season)
                                    .findFirst()
                                    .orElseThrow();
                    require(
                            s.season().status() == SeasonStatus.CLOSING,
                            "Terminal evidence requires CLOSING");
                    var standings = previewFinalization(c, s);
                    var result = finalize ? evidence.completion(c, s) : evidence.emptySeason(c, s);
                    authorize(c, actor, finalize);
                    if (!finalize || size == 0 || result.scope().status() != SeasonEvidencePort.Status.VERIFIED)
                        return new Inspection(result, List.of(), 0);
                    int start = (int) Math.min((long) page * size, standings.size());
                    int end = Math.min(start + size, standings.size());
                    return new Inspection(result, List.copyOf(standings.subList(start, end)), standings.size());
                });
    }

    JpaSeasonLifecycleWriter.Receipt execute(
            long sport,
            long season,
            int expected,
            long actor,
            String fingerprint,
            String confirmation,
            String reason) {
        return execute(
                sport,
                season,
                expected,
                actor,
                fingerprint,
                confirmation,
                reason,
                java.util.function.UnaryOperator.identity());
    }

    JpaSeasonLifecycleWriter.Receipt execute(
            long sport,
            long season,
            int expected,
            long actor,
            String fingerprint,
            String confirmation,
            String reason,
            java.util.function.UnaryOperator<JpaSeasonLifecycleWriter.Receipt> seal) {
        boolean finalize = reason == null;
        if (sport <= 0
                || season <= 0
                || actor <= 0
                || expected <= 0
                || !validHash(fingerprint)
                || (finalize && !"FINALIZE_SEASON_V1".equals(confirmation)))
            throw new IllegalArgumentException(
                    "Explicit terminal identity/version/fingerprint/acknowledgement required");
        String normalized = finalize ? null : normalizeVoidReason(reason);
        return store.execute(
                sport,
                season,
                scope -> {
                    var c = store.context(scope, season);
                    authorize(c, actor, finalize);
                    var row =
                            scope.seasons().stream()
                                    .filter(s -> s.getId() == season)
                                    .findFirst()
                                    .orElseThrow();
                    var snapshots =
                            em.createQuery(
                                            "select r from UserSeasonRankResultEntity r where r.seasonId=:season order by r.finalPosition",
                                            UserSeasonRankResultEntity.class)
                                    .setParameter("season", season)
                                    .getResultList();
                    var finals =
                            em.createQuery(
                                            "select a from RankSeasonFinalizationAuditEntity a where a.seasonId=:season",
                                            RankSeasonFinalizationAuditEntity.class)
                                    .setParameter("season", season)
                                    .getResultList();
                    var voids =
                            em.createQuery(
                                            "select a from RankSeasonVoidAuditEntity a where a.seasonId=:season",
                                            RankSeasonVoidAuditEntity.class)
                                    .setParameter("season", season)
                                    .getResultList();
                    if (finalize && row.getStatus() == SeasonStatus.CLOSED) {
                        require(
                                finals.size() == 1 && voids.isEmpty(),
                                "Missing/conflicting original finalization receipt");
                        var audit = finals.getFirst();
                        require(
                                audit.getId() != null
                                        && audit.getId() > 0
                                        && audit.getSportId() == sport
                                        && audit.getActorUserId() == actor
                                        && expected >= 3
                                        && c.auditedTargets().contains(SeasonStatus.ACTIVE)
                                        && c.auditedTargets().contains(SeasonStatus.CLOSING)
                                        && audit.getPreviousVersion() == expected
                                        && audit.getNewVersion() == row.getVersion()
                                        && audit.getNewVersion() == Math.addExact(expected, 1)
                                        && FINALIZE_POLICY.equals(audit.getPolicyId())
                                        && "FINALIZED".equals(audit.getOutcome())
                                        && fingerprint.equalsIgnoreCase(
                                                audit.getEvidenceFingerprint())
                                        && Objects.equals(row.getClosedAt(), audit.getFinalizedAt())
                                        && row.getVoidedAt() == null
                                        && audit.getSnapshotCount() > 0
                                        && snapshots.size() == audit.getSnapshotCount(),
                                "Original finalization command/receipt mismatch");
                        verifySnapshots(c, row, snapshots, audit.getFinalizedAt(), expected);
                        require(
                                snapshotHash(snapshots).equals(audit.getSnapshotFingerprint()),
                                "Original snapshots differ from receipt");
                        authorize(c, actor, true);
                        return seal.apply(
                                new JpaSeasonLifecycleWriter.Receipt(
                                        season,
                                        sport,
                                        row.getStatus(),
                                        row.getVersion(),
                                        false,
                                        audit.getId()));
                    }
                    if (!finalize && row.getStatus() == SeasonStatus.VOIDED) {
                        require(
                                voids.size() == 1 && finals.isEmpty() && snapshots.isEmpty(),
                                "Missing/conflicting original VOID receipt");
                        var audit = voids.getFirst();
                        require(
                                audit.getId() != null
                                        && audit.getId() > 0
                                        && audit.getSportId() == sport
                                        && audit.getActorUserId() == actor
                                        && expected >= 3
                                        && c.auditedTargets().contains(SeasonStatus.ACTIVE)
                                        && c.auditedTargets().contains(SeasonStatus.CLOSING)
                                        && audit.getPreviousVersion() == expected
                                        && row.getVersion() == Math.addExact(expected, 1)
                                        && "CLOSING".equals(audit.getPreviousStatus())
                                        && VOID_POLICY.equals(audit.getPolicyId())
                                        && normalized.equals(audit.getReason())
                                        && fingerprint.equalsIgnoreCase(
                                                audit.getEvidenceFingerprint())
                                        && Objects.equals(row.getVoidedAt(), audit.getVoidedAt())
                                        && Objects.equals(audit.getCreatedAt(), audit.getVoidedAt())
                                        && row.getClosedAt() == null
                                        && row.getResultSequence() == 0,
                                "Original VOID command/receipt mismatch");

                        var originalRanks =
                                c.enrollments().stream()
                                        .map(
                                                e ->
                                                        new Rank(
                                                                e.userSportRankId(),
                                                                e.userId(),
                                                                e.sportId(),
                                                                e.initialRating(),
                                                                e.initialRankTier(),
                                                                e.baselineRankedMatches(),
                                                                e.baselineWins(),
                                                                e.baselineLosses(),
                                                                e.baselineDraws()))
                                        .toList();
                        var closing = asClosing(c, row, expected, originalRanks);
                        previewFinalization(
                                closing,
                                closing.history().stream()
                                        .filter(s -> s.season().id() == season)
                                        .findFirst()
                                        .orElseThrow());
                        requireUnchangedBaselines(closing);
                        require(
                                Objects.equals(
                                        audit.getEmptyClassification(),
                                        c.enrollments().isEmpty() ? "B" : "A"),
                                "Unsupported/corrupt VOID classification");
                        authorize(c, actor, false);
                        return seal.apply(
                                new JpaSeasonLifecycleWriter.Receipt(
                                        season,
                                        sport,
                                        row.getStatus(),
                                        row.getVersion(),
                                        false,
                                        audit.getId()));
                    }
                    require(
                            finals.isEmpty() && voids.isEmpty() && snapshots.isEmpty(),
                            "Existing terminal inventory; no repair or overwrite");
                    SeasonLifecycleStore locked =
                            new SeasonLifecycleStore() {
                                @Override
                                public <T> T inspectLocked(
                                        long requestedSport,
                                        Long requestedSeason,
                                        Function<Context, T> action) {
                                    require(
                                            requestedSport == sport
                                                    && Objects.equals(requestedSeason, season),
                                            "Terminal routing mismatch");
                                    scope.sport();
                                    return action.apply(c);
                                }
                            };
                    var core = new SeasonLifecycleCore(locked, grants, evidence, clock);
                    Decision decision =
                            finalize
                                    ? core.prepareFinalization(
                                            sport,
                                            season,
                                            expected,
                                            actor,
                                            fingerprint,
                                            confirmation)
                                    : core.prepareVoid(
                                            sport,
                                            season,
                                            expected,
                                            actor,
                                            normalized,
                                            fingerprint);
                    if (decision instanceof NotReady blocked)
                        throw new ConflictException(blocked.reason());
                    Long auditId;
                    if (decision instanceof FinalizationPlan plan) {
                        var results = new ArrayList<UserSeasonRankResultEntity>();
                        for (var standing : plan.standings()) {
                            var r = standing.lifetime();
                            var result =
                                    UserSeasonRankResultEntity.from(
                                            new UserSeasonRankResultEntity.Data(
                                                    season,
                                                    r.userId(),
                                                    r.ratingPoints(),
                                                    r.rankTier(),
                                                    standing.position(),
                                                    standing.matches(),
                                                    standing.wins(),
                                                    standing.losses(),
                                                    standing.draws(),
                                                    standing.nextRating(),
                                                    plan.occurredAt()));
                            em.persist(result);
                            results.add(result);
                        }
                        em.flush();
                        for (var standing :
                                plan.standings().stream()
                                        .sorted(
                                                Comparator.comparingLong(
                                                        v -> v.lifetime().userId()))
                                        .toList()) {
                            var r = standing.lifetime();
                            var managed = em.find(UserSportRank.class, r.id());
                            require(
                                    managed != null
                                            && managed.getUser().getId() == r.userId()
                                            && managed.getSport().getId() == sport
                                            && managed.getRatingPoints() == r.ratingPoints()
                                            && managed.getRankedMatches() == r.rankedMatches()
                                            && managed.getWins() == r.wins()
                                            && managed.getLosses() == r.losses()
                                            && managed.getDraws() == r.draws(),
                                    "Locked Rank changed before reset");
                            managed.setRatingPoints(standing.nextRating());
                            managed.setRankTier(standing.nextTier());
                        }
                        row.terminate(SeasonStatus.CLOSED, expected, plan.occurredAt());
                        var audit =
                                RankSeasonFinalizationAuditEntity.from(
                                        new RankSeasonFinalizationAuditEntity.Data(
                                                season,
                                                sport,
                                                actor,
                                                expected,
                                                plan.proposedVersion(),
                                                FINALIZE_POLICY,
                                                "FINALIZED",
                                                plan.evidenceFingerprint(),
                                                snapshotHash(results),
                                                results.size(),
                                                plan.occurredAt()));
                        em.persist(audit);
                        em.flush();
                        auditId = audit.getId();
                    } else if (decision instanceof VoidPlan plan) {
                        row.terminate(SeasonStatus.VOIDED, expected, plan.occurredAt());
                        var audit =
                                RankSeasonVoidAuditEntity.from(
                                        new RankSeasonVoidAuditEntity.Data(
                                                season,
                                                sport,
                                                actor,
                                                "CLOSING",
                                                expected,
                                                VOID_POLICY,
                                                plan.classification().name(),
                                                plan.reason(),
                                                plan.evidenceFingerprint(),
                                                plan.occurredAt(),
                                                plan.occurredAt()));
                        em.persist(audit);
                        em.flush();
                        auditId = audit.getId();
                    } else throw new ConflictException("No executable terminal plan");
                    require(auditId != null && auditId > 0, "No persisted terminal audit identity");
                    authorize(c, actor, finalize);
                    return seal.apply(
                            new JpaSeasonLifecycleWriter.Receipt(
                                    season,
                                    sport,
                                    row.getStatus(),
                                    row.getVersion(),
                                    true,
                                    auditId));
                });
    }

    private static SeasonLifecycleStore.Context asClosing(
            SeasonLifecycleStore.Context c, RankSeasonEntity row, int version, List<Rank> ranks) {
        var season =
                new Season(
                        row.getId(),
                        c.sportId(),
                        SeasonStatus.CLOSING,
                        version,
                        row.getStartAt(),
                        row.getEndAt(),
                        row.getEnrollmentActivatedAt());
        var history =
                c.history().stream()
                        .map(
                                s ->
                                        s.season().id() == row.getId()
                                                ? new State(
                                                        season,
                                                        s.number(),
                                                        s.name(),
                                                        row.getResultSequence())
                                                : s)
                        .toList();
        return new SeasonLifecycleStore.Context(
                c.sportId(),
                c.sportActive(),
                c.authoritative(),
                history,
                ranks,
                c.enrollments(),
                c.auditedTargets());
    }

    private static void verifySnapshots(
            SeasonLifecycleStore.Context c,
            RankSeasonEntity row,
            List<UserSeasonRankResultEntity> rows,
            Instant archived,
            int version) {
        require(
                archived != null
                        && archived.getNano() % 1000 == 0
                        && !archived.isBefore(row.getEndAt()),
                "Invalid original archive time");
        var originals = new ArrayList<Rank>();
        var seen = new HashSet<Long>();
        int position = 0;
        for (var r : rows) {
            require(
                    r.getId() != null
                            && r.getId() > 0
                            && r.getSeasonId() == row.getId()
                            && seen.add(r.getUserId())
                            && r.getFinalPosition() == ++position
                            && Objects.equals(r.getArchivedAt(), archived)
                            && r.getNextSeasonInitialRating()
                                    == com.sporthub.service.EloPolicy.resetRating(
                                            r.getFinalRating()),
                    "Corrupt original snapshot identity/reset");
            var e = c.enrollments().stream().filter(v -> v.userId() == r.getUserId()).toList();
            require(e.size() == 1, "Original snapshot baseline missing");
            var b = e.getFirst();
            originals.add(
                    new Rank(
                            b.userSportRankId(),
                            r.getUserId(),
                            c.sportId(),
                            r.getFinalRating(),
                            r.getFinalTier(),
                            Math.addExact(b.baselineRankedMatches(), r.getRankedMatches()),
                            Math.addExact(b.baselineWins(), r.getWins()),
                            Math.addExact(b.baselineLosses(), r.getLosses()),
                            Math.addExact(b.baselineDraws(), r.getDraws())));
            require(
                    validCounters(r.getRankedMatches(), r.getWins(), r.getLosses(), r.getDraws()),
                    "Corrupt snapshot Season counters");
        }
        var closing = asClosing(c, row, version, originals);
        var plan =
                previewFinalization(
                        closing,
                        closing.history().stream()
                                .filter(s -> s.season().id() == row.getId())
                                .findFirst()
                                .orElseThrow());
        for (int i = 0; i < plan.size(); i++)
            require(
                    plan.get(i).lifetime().userId() == rows.get(i).getUserId(),
                    "Original standings order mismatch");
    }

    static String snapshotHash(List<UserSeasonRankResultEntity> rows) {
        var fields = new ArrayList<Object>(List.of("JAVA_SEASON_SNAPSHOT_V1"));
        for (var r : rows)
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
        return SeasonFingerprint.hash(fields);
    }
}
