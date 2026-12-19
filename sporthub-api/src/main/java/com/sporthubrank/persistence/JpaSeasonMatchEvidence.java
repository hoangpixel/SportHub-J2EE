package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import com.sporthub.service.EloPolicy;
import jakarta.persistence.EntityManager;
import java.util.*;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;

public final class JpaSeasonMatchEvidence implements SeasonEvidencePort {
    private final EntityManager em;
    private final JpaMatchSeasonCoordinator coordinator;

    public JpaSeasonMatchEvidence(EntityManager em) {
        this(em, null);
    }

    public JpaSeasonMatchEvidence(EntityManager em, JpaMatchSeasonCoordinator coordinator) {
        this.em = em;
        this.coordinator = coordinator;
    }

    @Override
    public Evidence unboundMatches(
            SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season) {
        Number present =
                (Number)
                        em.createNativeQuery(
                                        "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                                                + "AND table_name='matches' AND column_name IN ('rank_season_id','result_sequence','start_version','policy_id')")
                                .getSingleResult();
        Status status = Status.MISSING;
        if (present.intValue() == 4) {
            status = Status.UNKNOWN;
            if (coordinator != null && coordinator.covers(em) && ownsPersistenceTransaction()) {
                @SuppressWarnings("unchecked")
                List<Object[]> rows =
                        em.createNativeQuery(
                                        "SELECT m.id,t.sport_id,m.rank_season_id,m.start_version,m.result_sequence,m.policy_id,"
                                                + "m.status,m.result_recorded_at,m.rating_processed_at,m.actual_start_at,m.team1_score,m.team2_score,m.winner_tournament_team_id,"
                                                + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id),"
                                                + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND (p.rating_before IS NULL OR p.rating_after IS NULL OR p.rating_change IS NULL OR p.result IS NULL "
                                                + "OR p.rating_after<>p.rating_before+p.rating_change OR p.tournament_team_id NOT IN (m.tournament_team1_id,m.tournament_team2_id) "
                                                + "OR (m.team1_score=m.team2_score AND (m.winner_tournament_team_id IS NOT NULL OR BINARY p.result<>'DRAW')) "
                                                + "OR (m.team1_score<>m.team2_score AND (m.winner_tournament_team_id IS NULL OR BINARY p.result NOT IN ('WIN','LOSS') OR m.winner_tournament_team_id NOT IN (m.tournament_team1_id,m.tournament_team2_id) "
                                                + "OR BINARY p.result<>CASE WHEN p.tournament_team_id=m.winner_tournament_team_id THEN 'WIN' ELSE 'LOSS' END "
                                                + "OR (m.team1_score>m.team2_score AND m.winner_tournament_team_id<>m.tournament_team1_id) OR (m.team2_score>m.team1_score AND m.winner_tournament_team_id<>m.tournament_team2_id))))),"
                                                + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team1_id),"
                                                + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team2_id) "
                                                + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE "
                                                + "m.rank_season_id=:season OR (t.sport_id=:sport AND t.is_ranked=1 AND (m.status='IN_PROGRESS' "
                                                + "OR (m.status='COMPLETED' AND ((m.result_recorded_at>=:start AND m.result_recorded_at<:end) "
                                                + "OR (m.actual_start_at>=:start AND m.actual_start_at<:end) "
                                                + "OR (m.result_recorded_at IS NULL AND m.actual_start_at IS NULL))))) ORDER BY m.id")
                                .setParameter("season", season.season().id())
                                .setParameter("sport", context.sportId())
                                .setParameter(
                                        "start", java.sql.Timestamp.from(season.season().startAt()))
                                .setParameter(
                                        "end", java.sql.Timestamp.from(season.season().endAt()))
                                .getResultList();
                try {
                    var groups =
                            verifiedGroupDraws(
                                    rows, context.sportId(), season.season().id(), false);
                    status = inventory(context, season, rows, groups);
                } catch (RuntimeException missingGroup) {
                    status = Status.BLOCKED;
                }
                if (rows.stream()
                                .anyMatch(
                                        r -> JpaMatchSeasonCoordinator.UNRANKED_POLICY.equals(r[5]))
                        && !coordinator.requiresWorkflowRosters()) status = Status.BLOCKED;
                if (status == Status.VERIFIED && coordinator.requiresWorkflowRosters()) {
                    try {
                        for (Object[] row : rows)
                            coordinator.verifyWorkflowMatchEvidence(
                                    n(row[0]), context.sportId(), season.season().id());
                    } catch (com.sporthub.exception.ConflictException
                            | com.sporthub.exception.ResourceNotFoundException invalid) {
                        status = Status.BLOCKED;
                    }
                }
            }
        }
        return new Evidence(
                status, context.sportId(), season.season().id(), season.season().version());
    }

    private Map<Long, GroupMatchEvidence.Proof> verifiedGroupDraws(
            List<Object[]> rows, long sport, long season, boolean canonical) {
        var proofs = new HashMap<Long, GroupMatchEvidence.Proof>();
        for (var row : rows) {
            int home = canonical ? 12 : 10, away = canonical ? 13 : 11;
            if (row != null
                    && row.length == 17
                    && row[home] != null
                    && row[away] != null
                    && n(row[home]) == n(row[away])) {
                if (coordinator == null || !coordinator.requiresWorkflowRosters())
                    throw new IllegalStateException("ACTUAL_GROUP_ROSTER_COORDINATOR_REQUIRED");
                var proof = new GroupMatchEvidence(em).verify(n(row[0]), sport, season);
                if (proofs.put(n(row[0]), proof) != null)
                    throw new IllegalStateException("DUPLICATE_GROUP_MATCH");
            }
        }
        return proofs;
    }

    private boolean ownsPersistenceTransaction() {
        if (coordinator != null && coordinator.requiresWorkflowRosters())
            return coordinator.ownsWorkflowTransaction();
        if (!org.springframework.transaction.support.TransactionSynchronizationManager
                        .isActualTransactionActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager
                        .isCurrentTransactionReadOnly()
                || !em.isJoinedToTransaction()) return false;
        Object resource =
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .getResource(em.getEntityManagerFactory());
        if (!(resource instanceof org.springframework.orm.jpa.EntityManagerHolder holder))
            return false;
        EntityManager target =
                em instanceof org.springframework.orm.jpa.EntityManagerProxy proxy
                        ? proxy.getTargetEntityManager()
                        : em;
        if (target == holder.getEntityManager()) return true;
        var session = target.unwrap(org.hibernate.Session.class);
        return session != null
                && holder.getEntityManager().unwrap(org.hibernate.Session.class) == session;
    }

    static Status inventory(
            SeasonLifecycleStore.Context context,
            SeasonLifecyclePolicy.State state,
            List<Object[]> rows) {
        return inventory(context, state, rows, Map.of());
    }

    static Status inventory(
            SeasonLifecycleStore.Context context,
            SeasonLifecyclePolicy.State state,
            List<Object[]> rows,
            Map<Long, GroupMatchEvidence.Proof> draws) {
        var season = state.season();
        if (!context.authoritative()) return Status.UNKNOWN;
        if (context.sportId() != season.sportId()) return Status.BLOCKED;
        if (!context.auditedTargets().contains(SeasonStatus.UPCOMING)) return Status.MISSING;
        boolean upcoming = season.status() == SeasonStatus.UPCOMING;
        if (!upcoming
                && season.status() != SeasonStatus.ACTIVE
                && season.status() != SeasonStatus.CLOSING) return Status.BLOCKED;
        if (!upcoming
                && (!context.auditedTargets().contains(SeasonStatus.ACTIVE)
                        || season.enrollmentActivatedAt() == null)) return Status.MISSING;
        if (!upcoming
                && (season.enrollmentActivatedAt().getNano() % 1000 != 0
                        || season.enrollmentActivatedAt().isBefore(season.startAt())
                        || !season.enrollmentActivatedAt().isBefore(season.endAt())))
            return Status.BLOCKED;
        int activation =
                season.status() == SeasonStatus.CLOSING ? season.version() - 1 : season.version();
        Set<Long> ids = new HashSet<>(), sequences = new HashSet<>();
        for (Object[] r : rows) {
            if (n(r[1]) != context.sportId() || !ids.add(n(r[0]))) return Status.BLOCKED;
            if (r[2] == null) return "IN_PROGRESS".equals(r[6]) ? Status.BLOCKED : Status.UNKNOWN;
            if (upcoming || n(r[2]) != season.id() || r[3] == null || n(r[3]) != activation)
                return Status.BLOCKED;
            boolean unranked = JpaMatchSeasonCoordinator.UNRANKED_POLICY.equals(r[5]);
            if (!unranked && !JpaMatchSeasonCoordinator.POLICY.equals(r[5])) return Status.BLOCKED;
            if ("IN_PROGRESS".equals(r[6])) return Status.BLOCKED;
            if (!"COMPLETED".equals(r[6])
                    || (unranked
                            ? r[4] != null || r[8] != null
                            : r[4] == null
                                    || n(r[4]) <= 0
                                    || !sequences.add(n(r[4]))
                                    || r[8] == null)
                    || r[7] == null
                    || r[9] == null
                    || r[10] == null
                    || r[11] == null
                    || n(r[10]) < 0
                    || n(r[11]) < 0
                    || (n(r[10]) == n(r[11])
                            ? (r[12] != null
                                    || !draws.containsKey(n(r[0]))
                                    || !draws.get(n(r[0]))
                                            .matchesScope(n(r[0]), context.sportId(), season.id()))
                            : r[12] == null)
                    || (unranked
                            ? n(r[13]) != 0 || n(r[14]) != 0 || n(r[15]) != 0 || n(r[16]) != 0
                            : n(r[13]) < 2 || n(r[14]) != 0 || n(r[15]) < 1 || n(r[16]) < 1))
                return Status.BLOCKED;
            java.time.Instant started = instant(r[9]), recorded = instant(r[7]);
            if (started == null || recorded == null) return Status.UNKNOWN;
            if (started.isBefore(season.enrollmentActivatedAt())
                    || !started.isBefore(season.endAt())
                    || recorded.isBefore(started)) return Status.BLOCKED;
        }
        if (sequences.size() != state.resultSequence()) return Status.BLOCKED;
        for (long sequence : sequences)
            if (sequence > state.resultSequence()) return Status.BLOCKED;

        return Status.VERIFIED;
    }

    private static long n(Object value) {
        return value instanceof Number number ? number.longValue() : Long.MIN_VALUE;
    }

    private static java.time.Instant instant(Object value) {
        if (value instanceof java.time.Instant i) return i;
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.LocalDateTime d)
            return d.toInstant(java.time.ZoneOffset.UTC);
        if (value instanceof String text)
            try {
                return canonicalTime(text);
            } catch (java.time.DateTimeException malformed) {
                return null;
            }
        return null;
    }

    @Override
    public TerminalEvidence completion(
            SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        var scope = unboundMatches(c, s);
        if (scope.status() != Status.VERIFIED) return new TerminalEvidence(scope, null, null);
        if (s.season().status() != SeasonStatus.CLOSING || !terminalAudits(c, s))
            return blocked(c, s, Status.BLOCKED);

        if (s.resultSequence() <= 0) return blocked(c, s, Status.BLOCKED);

        @SuppressWarnings("unchecked")
        List<Object[]> totals =
                em.createNativeQuery(
                                "SELECT p.user_id,COUNT(*),"
                                        + "SUM(p.result='WIN'),SUM(p.result='LOSS'),SUM(p.result='DRAW'),SUM(p.rating_change) "
                                        + "FROM match_participants p JOIN matches m ON m.id=p.match_id WHERE m.rank_season_id=:season GROUP BY p.user_id ORDER BY p.user_id")
                        .setParameter("season", s.season().id())
                        .getResultList();
        var byUser = new HashMap<Long, Object[]>();
        for (Object[] total : totals)
            if (byUser.put(n(total[0]), total) != null) return blocked(c, s, Status.BLOCKED);
        if (c.ranks().size() != c.enrollments().size()) return blocked(c, s, Status.BLOCKED);
        for (var rank : c.ranks()) {
            var baseline =
                    c.enrollments().stream().filter(e -> e.userId() == rank.userId()).toList();
            if (baseline.size() != 1) return blocked(c, s, Status.BLOCKED);
            var e = baseline.getFirst();
            var total = byUser.remove(rank.userId());
            long matches = total == null ? 0 : n(total[1]), wins = total == null ? 0 : n(total[2]);
            long losses = total == null ? 0 : n(total[3]), draws = total == null ? 0 : n(total[4]);
            long delta = total == null ? 0 : n(total[5]);
            if ((long) rank.rankedMatches() - e.baselineRankedMatches() != matches
                    || (long) rank.wins() - e.baselineWins() != wins
                    || (long) rank.losses() - e.baselineLosses() != losses
                    || (long) rank.draws() - e.baselineDraws() != draws
                    || (long) rank.ratingPoints() - e.initialRating() != delta)
                return blocked(c, s, Status.BLOCKED);
        }
        if (!byUser.isEmpty() || !receiptChains(c, s)) return blocked(c, s, Status.BLOCKED);
        var matches = canonicalMatches(c, s);
        if (!completeMetadata(s, matches)) return blocked(c, s, Status.BLOCKED);
        var participants = canonicalParticipants(c, s);
        Map<Long, GroupMatchEvidence.Proof> draws;
        try {
            draws = verifiedGroupDraws(matches, c.sportId(), s.season().id(), true);
        } catch (RuntimeException invalid) {
            return blocked(c, s, Status.BLOCKED);
        }
        if (!replaysRatedPolicy(c, s, matches, participants, draws))
            return blocked(c, s, Status.BLOCKED);
        return new TerminalEvidence(
                scope, fingerprint(c, s, "FINALIZE", null, matches, participants, draws), null);
    }

    @Override
    public TerminalEvidence emptySeason(
            SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        var scope = unboundMatches(c, s);
        if (scope.status() != Status.VERIFIED) return new TerminalEvidence(scope, null, null);
        if (s.season().status() != SeasonStatus.CLOSING
                || s.resultSequence() != 0
                || !terminalAudits(c, s)) return blocked(c, s, Status.BLOCKED);
        Number snapshots =
                (Number)
                        em.createNativeQuery(
                                        "SELECT COUNT(*) FROM user_season_rank_results WHERE season_id=:season")
                                .setParameter("season", s.season().id())
                                .getSingleResult();
        if (snapshots.longValue() != 0) return blocked(c, s, Status.BLOCKED);
        Number activity =
                (Number)
                        em.createNativeQuery(
                                        "SELECT COUNT(*) FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE "
                                                + "m.rank_season_id=:season OR (t.sport_id=:sport AND t.is_ranked=1 AND m.rank_season_id IS NULL AND "
                                                + "(m.status IN ('IN_PROGRESS','COMPLETED') OR m.start_version IS NOT NULL OR m.policy_id IS NOT NULL OR m.result_sequence IS NOT NULL "
                                                + "OR m.actual_start_at IS NOT NULL OR m.actual_end_at IS NOT NULL OR m.result_recorded_at IS NOT NULL OR m.result_recorded_by IS NOT NULL "
                                                + "OR m.rating_processed_at IS NOT NULL OR m.team1_score<>0 OR m.team2_score<>0 OR m.winner_tournament_team_id IS NOT NULL "
                                                + "OR EXISTS(SELECT 1 FROM match_participants p WHERE p.match_id=m.id)))")
                                .setParameter("season", s.season().id())
                                .setParameter("sport", c.sportId())
                                .getSingleResult();
        if (activity.longValue() != 0) return blocked(c, s, Status.BLOCKED);
        try {
            SeasonLifecyclePolicy.previewFinalization(c, s);
            SeasonLifecyclePolicy.requireUnchangedBaselines(c);
        } catch (com.sporthub.exception.ConflictException invalid) {
            return blocked(c, s, Status.BLOCKED);
        }
        var classification =
                c.enrollments().isEmpty() ? EmptyClassification.B : EmptyClassification.A;
        return new TerminalEvidence(
                scope, fingerprint(c, s, "VOID", classification), classification);
    }

    private TerminalEvidence blocked(
            SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s, Status status) {
        return new TerminalEvidence(
                new Evidence(status, c.sportId(), s.season().id(), s.season().version()),
                null,
                null);
    }

    private boolean receiptChains(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows =
                em.createNativeQuery(
                                "SELECT p.user_id,p.rating_before,p.rating_change,p.rating_after,"
                                        + "p.rank_tier_before,p.rank_tier_after FROM match_participants p JOIN matches m ON m.id=p.match_id "
                                        + "WHERE m.rank_season_id=:season ORDER BY m.result_sequence,p.user_id")
                        .setParameter("season", s.season().id())
                        .getResultList();
        var ratings = new HashMap<Long, Long>();
        for (var e : c.enrollments())
            if (ratings.put(e.userId(), (long) e.initialRating()) != null) return false;
        for (Object[] r : rows) {
            Long before = ratings.get(n(r[0]));
            if (before == null
                    || before != n(r[1])
                    || n(r[1]) < Integer.MIN_VALUE
                    || n(r[1]) > Integer.MAX_VALUE
                    || n(r[3]) < Integer.MIN_VALUE
                    || n(r[3]) > Integer.MAX_VALUE
                    || n(r[1]) + n(r[2]) != n(r[3])
                    || !com.sporthub.service.EloPolicy.tier((int) n(r[1])).equals(r[4])
                    || !com.sporthub.service.EloPolicy.tier((int) n(r[3])).equals(r[5]))
                return false;
            ratings.put(n(r[0]), n(r[3]));
        }
        return c.ranks().stream()
                .allMatch(r -> Objects.equals(ratings.get(r.userId()), (long) r.ratingPoints()));
    }

    private boolean terminalAudits(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        int closing = s.season().version();
        if (closing < 3 || !c.auditedTargets().contains(SeasonStatus.CLOSING)) return false;
        Number count =
                (Number)
                        em.createNativeQuery(
                                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=:season AND sport_id=:sport AND "
                                                + "((previous_status='UPCOMING' AND new_status='ACTIVE' AND new_version=:active AND previous_version=:before AND occurred_at=:proof) "
                                                + "OR (previous_status='ACTIVE' AND new_status='CLOSING' AND previous_version=:active AND new_version=:closing))")
                                .setParameter("season", s.season().id())
                                .setParameter("sport", c.sportId())
                                .setParameter("active", closing - 1)
                                .setParameter("before", closing - 2)
                                .setParameter("closing", closing)
                                .setParameter(
                                        "proof",
                                        java.sql.Timestamp.from(s.season().enrollmentActivatedAt()))
                                .getSingleResult();
        return count.longValue() == 2;
    }

    private static boolean completeMetadata(
            SeasonLifecyclePolicy.State state, List<Object[]> matches) {
        var season = state.season();
        var ids = new HashSet<Long>();
        var sequences = new HashSet<Long>();
        for (Object[] row : matches) {
            if (row.length != 17) return false;
            if (row[2] == null) continue;
            if (n(row[2]) != season.id()
                    || n(row[1]) != season.sportId()
                    || n(row[0]) <= 0
                    || !ids.add(n(row[0]))
                    || !"COMPLETED".equals(row[6])
                    || n(row[3]) != season.version() - 1
                    || n(row[11]) <= 0) return false;
            boolean unranked = JpaMatchSeasonCoordinator.UNRANKED_POLICY.equals(row[5]);
            if (unranked
                    ? row[4] != null || row[10] != null
                    : !JpaMatchSeasonCoordinator.POLICY.equals(row[5])
                            || n(row[4]) <= 0
                            || n(row[4]) > state.resultSequence()
                            || !sequences.add(n(row[4]))) return false;
            try {
                var start = canonicalTime(row[7]);
                var end = canonicalTime(row[8]);
                var recorded = canonicalTime(row[9]);
                var processed = canonicalTime(row[10]);
                if (start == null
                        || end == null
                        || recorded == null
                        || (!unranked && processed == null)
                        || end.isBefore(start)
                        || !end.equals(recorded)
                        || (!unranked && !recorded.equals(processed))
                        || start.isBefore(season.enrollmentActivatedAt())
                        || !start.isBefore(season.endAt())) return false;
            } catch (java.time.DateTimeException invalid) {
                return false;
            }
        }
        return sequences.size() == state.resultSequence();
    }

    private static java.time.Instant canonicalTime(Object value) {
        if (!(value instanceof String text)) return null;
        var literal = java.time.LocalDateTime.parse(text.replace(' ', 'T'));
        return literal.getNano() % 1000 == 0 ? literal.toInstant(java.time.ZoneOffset.UTC) : null;
    }

    private List<Object[]> canonicalMatches(
            SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        @SuppressWarnings("unchecked")
        List<Object[]> matches =
                em.createNativeQuery(
                                "SELECT m.id,t.sport_id,m.rank_season_id,m.start_version,m.result_sequence,m.policy_id,m.status,"
                                        + "DATE_FORMAT(m.actual_start_at,'%Y-%m-%d %H:%i:%s.%f'),DATE_FORMAT(m.actual_end_at,'%Y-%m-%d %H:%i:%s.%f'),"
                                        + "DATE_FORMAT(m.result_recorded_at,'%Y-%m-%d %H:%i:%s.%f'),DATE_FORMAT(m.rating_processed_at,'%Y-%m-%d %H:%i:%s.%f'),"
                                        + "m.result_recorded_by,m.team1_score,m.team2_score,m.winner_tournament_team_id,m.tournament_team1_id,m.tournament_team2_id "
                                        + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE m.rank_season_id=:season "
                                        + "OR (t.sport_id=:sport AND t.is_ranked=1 AND m.rank_season_id IS NULL) ORDER BY m.id")
                        .setParameter("season", s.season().id())
                        .setParameter("sport", c.sportId())
                        .getResultList();
        return matches;
    }

    private record PolicyReceipt(
            long user,
            long team,
            int before,
            int delta,
            int after,
            String result,
            String beforeTier,
            String afterTier) {}

    private static boolean replaysRatedPolicy(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            List<Object[]> matches,
            List<Object[]> participants) {
        return replaysRatedPolicy(c, s, matches, participants, Map.of());
    }

    static boolean replaysRatedPolicy(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            List<Object[]> matches,
            List<Object[]> participants,
            Map<Long, GroupMatchEvidence.Proof> draws) {
        try {
            var counts = new HashMap<Long, int[]>();
            for (var e : c.enrollments())
                counts.put(
                        e.userId(),
                        new int[] {
                            e.baselineRankedMatches(),
                            e.baselineWins(),
                            e.baselineLosses(),
                            e.baselineDraws()
                        });
            var byMatch = new HashMap<Long, Object[]>();
            for (var m : matches)
                if (m == null
                        || m.length != 17
                        || exact(m[0]) <= 0
                        || byMatch.put(exact(m[0]), m) != null) return false;
            var ratings = new HashMap<Long, Integer>();
            for (var e : c.enrollments())
                if (ratings.put(e.userId(), e.initialRating()) != null) return false;
            var receipts = new HashMap<Long, List<PolicyReceipt>>();
            var receiptIds = new HashSet<Long>();
            for (var p : participants) {
                if (p == null || p.length != 10 || exact(p[0]) <= 0 || !receiptIds.add(exact(p[0])))
                    return false;
                long match = exact(p[1]);
                var m = byMatch.get(match);
                if (m == null) return false;
                if (m[2] == null) continue;
                if (!JpaMatchSeasonCoordinator.POLICY.equals(m[5])) return false;
                long user = exact(p[2]), team = exact(p[3]);
                if (user <= 0 || team <= 0 || !ratings.containsKey(user)) return false;
                var r =
                        new PolicyReceipt(
                                user,
                                team,
                                Math.toIntExact(exact(p[5])),
                                Math.toIntExact(exact(p[6])),
                                Math.toIntExact(exact(p[7])),
                                p[4] instanceof String v ? v : null,
                                p[8] instanceof String v ? v : null,
                                p[9] instanceof String v ? v : null);
                receipts.computeIfAbsent(match, k -> new ArrayList<>()).add(r);
            }
            for (var m : matches)
                if (m[2] != null
                        && !JpaMatchSeasonCoordinator.POLICY.equals(m[5])
                        && !JpaMatchSeasonCoordinator.UNRANKED_POLICY.equals(m[5])) return false;
            var ordered =
                    matches.stream()
                            .filter(
                                    m ->
                                            m[2] != null
                                                    && JpaMatchSeasonCoordinator.POLICY.equals(
                                                            m[5]))
                            .sorted(Comparator.comparingLong(m -> exact(m[4])))
                            .toList();
            if (ordered.isEmpty()) return false;
            for (var m : ordered) {
                if (exact(m[1]) != c.sportId()
                        || exact(m[2]) != s.season().id()
                        || exact(m[3]) != s.season().version() - 1
                        || exact(m[11]) <= 0
                        || !JpaMatchSeasonCoordinator.POLICY.equals(m[5])) return false;
                long a = exact(m[15]), b = exact(m[16]), winner = m[14] == null ? 0 : exact(m[14]);
                int scoreA = Math.toIntExact(exact(m[12])), scoreB = Math.toIntExact(exact(m[13]));
                boolean draw = scoreA == scoreB;
                var proof = draws.get(exact(m[0]));
                if (a <= 0
                        || b <= 0
                        || a == b
                        || scoreA < 0
                        || scoreB < 0
                        || (draw
                                ? (m[14] != null
                                        || proof == null
                                        || !proof.matches(
                                                exact(m[0]), c.sportId(), s.season().id(), a, b))
                                : winner != (scoreA > scoreB ? a : b))) return false;
                var selected = receipts.remove(exact(m[0]));
                if (selected == null) return false;
                var users = new HashSet<Long>();
                var beforeA = new ArrayList<Integer>();
                var beforeB = new ArrayList<Integer>();
                for (var r : selected) {
                    if (!users.add(r.user())
                            || !Objects.equals(ratings.get(r.user()), r.before())
                            || !EloPolicy.tier(r.before()).equals(r.beforeTier())
                            || !EloPolicy.tier(r.after()).equals(r.afterTier())
                            || EloPolicy.applyDelta(r.before(), r.delta()) != r.after())
                        return false;
                    if (r.team() == a) beforeA.add(r.before());
                    else if (r.team() == b) beforeB.add(r.before());
                    else return false;
                    if (!(draw ? "DRAW" : r.team() == winner ? "WIN" : "LOSS").equals(r.result()))
                        return false;
                }
                double averageA = EloPolicy.teamAverage(beforeA),
                        averageB = EloPolicy.teamAverage(beforeB);

                int deltaA =
                        EloPolicy.calculate(
                                        averageA,
                                        averageB,
                                        draw
                                                ? EloPolicy.Outcome.DRAW
                                                : winner == a
                                                        ? EloPolicy.Outcome.TEAM_A_WIN
                                                        : EloPolicy.Outcome.TEAM_B_WIN)
                                .deltaA();
                int deltaB =
                        EloPolicy.calculate(
                                        averageB,
                                        averageA,
                                        draw
                                                ? EloPolicy.Outcome.DRAW
                                                : winner == b
                                                        ? EloPolicy.Outcome.TEAM_A_WIN
                                                        : EloPolicy.Outcome.TEAM_B_WIN)
                                .deltaA();
                for (var r : selected) {
                    if (r.delta() != (r.team() == a ? deltaA : deltaB)) return false;
                    ratings.put(r.user(), r.after());
                    var total = counts.get(r.user());
                    total[0] = Math.addExact(total[0], 1);
                    int outcome = draw ? 3 : r.team() == winner ? 1 : 2;
                    total[outcome] = Math.addExact(total[outcome], 1);
                }
            }
            return receipts.isEmpty()
                    && c.ranks().stream()
                            .allMatch(
                                    r -> {
                                        var count = counts.get(r.userId());
                                        return Objects.equals(
                                                        ratings.get(r.userId()), r.ratingPoints())
                                                && count != null
                                                && count[0] == r.rankedMatches()
                                                && count[1] == r.wins()
                                                && count[2] == r.losses()
                                                && count[3] == r.draws();
                                    });
        } catch (IllegalArgumentException | ArithmeticException malformed) {
            return false;
        }
    }

    private static long exact(Object value) {
        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long) return ((Number) value).longValue();
        if (value instanceof java.math.BigInteger integer) return integer.longValueExact();
        if (value instanceof java.math.BigDecimal decimal) return decimal.longValueExact();
        throw new IllegalArgumentException("Integral persisted evidence required");
    }

    private String fingerprint(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            String operation,
            EmptyClassification classification) {
        return fingerprint(c, s, operation, classification, canonicalMatches(c, s));
    }

    private String fingerprint(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            String operation,
            EmptyClassification classification,
            List<Object[]> matches) {
        return fingerprint(c, s, operation, classification, matches, canonicalParticipants(c, s));
    }

    private List<Object[]> canonicalParticipants(
            SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        @SuppressWarnings("unchecked")
        List<Object[]> participants =
                em.createNativeQuery(
                                "SELECT p.id,p.match_id,p.user_id,p.tournament_team_id,p.result,"
                                        + "p.rating_before,p.rating_change,p.rating_after,p.rank_tier_before,p.rank_tier_after FROM match_participants p "
                                        + "JOIN matches m ON m.id=p.match_id JOIN tournaments t ON t.id=m.tournament_id "
                                        + "WHERE m.rank_season_id=:season OR (t.sport_id=:sport AND t.is_ranked=1 AND m.rank_season_id IS NULL) ORDER BY p.match_id,p.user_id,p.id")
                        .setParameter("season", s.season().id())
                        .setParameter("sport", c.sportId())
                        .getResultList();
        return participants;
    }

    private String fingerprint(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            String operation,
            EmptyClassification classification,
            List<Object[]> matches,
            List<Object[]> participants) {
        return fingerprint(c, s, operation, classification, matches, participants, Map.of());
    }

    private String fingerprint(
            SeasonLifecycleStore.Context c,
            SeasonLifecyclePolicy.State s,
            String operation,
            EmptyClassification classification,
            List<Object[]> matches,
            List<Object[]> participants,
            Map<Long, GroupMatchEvidence.Proof> groups) {
        var fields =
                new ArrayList<Object>(
                        List.of(
                                "JAVA_SEASON_EVIDENCE_V1",
                                operation,
                                s.season(),
                                s.resultSequence(),
                                String.valueOf(classification)));
        c.enrollments().stream()
                .sorted(
                        Comparator.comparingLong(
                                com.sporthub.domain.ranking.RankCreationPolicy.Enrollment::userId))
                .forEach(fields::add);
        for (Object[] row : matches) fields.addAll(Arrays.asList(row));
        for (Object[] row : participants) fields.addAll(Arrays.asList(row));
        for (Object[] row : matches)
            if (JpaMatchSeasonCoordinator.UNRANKED_POLICY.equals(row[5])) {
                if (coordinator == null || !coordinator.requiresWorkflowRosters())
                    throw new IllegalStateException("ACTUAL_UNRANKED_LEDGER_REQUIRED");
                fields.add("IMMUTABLE_UNRANKED_RESULT_V1");
                fields.add(
                        coordinator.verifiedUnrankedFingerprint(
                                n(row[0]), c.sportId(), s.season().id()));
            }
        if (!groups.isEmpty()) {
            fields.add("IMMUTABLE_GROUP_DRAW_V1");
            groups.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(e -> fields.add(e.getValue().fingerprint()));
        }
        return SeasonFingerprint.hash(fields);
    }
}
