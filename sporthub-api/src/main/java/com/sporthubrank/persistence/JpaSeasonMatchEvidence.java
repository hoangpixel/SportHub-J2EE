package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;

/** Reads persisted Match + participant inventories under the lifecycle's Sport lock.
 * One-argument construction remains fail-closed until the same-unit Match writer opts in.
 */
public final class JpaSeasonMatchEvidence implements SeasonEvidencePort {
    private final EntityManager em;
    private final JpaMatchSeasonCoordinator coordinator;
    public JpaSeasonMatchEvidence(EntityManager em) { this(em, null); }
    public JpaSeasonMatchEvidence(EntityManager em, JpaMatchSeasonCoordinator coordinator) { this.em = em; this.coordinator = coordinator; }
    @Override public Evidence unboundMatches(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season) {
        Number present = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
            + "AND table_name='matches' AND column_name IN ('rank_season_id','result_sequence','start_version','policy_id')").getSingleResult();
        Status status = Status.MISSING;
        if (present.intValue() == 4) {
            status = Status.UNKNOWN;
            if (coordinator != null && coordinator.covers(em)
                    && org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
                @SuppressWarnings("unchecked")
                List<Object[]> rows = em.createNativeQuery("SELECT m.id,t.sport_id,m.rank_season_id,m.start_version,m.result_sequence,m.policy_id,"
                    + "m.status,m.result_recorded_at,m.rating_processed_at,m.actual_start_at,m.team1_score,m.team2_score,m.winner_tournament_team_id,"
                    + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id),"
                    + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND (p.rating_before IS NULL OR p.rating_after IS NULL "
                    + "OR p.rating_after<>p.rating_before+p.rating_change OR p.result NOT IN ('WIN','LOSS') "
                    + "OR p.tournament_team_id NOT IN (m.tournament_team1_id,m.tournament_team2_id) "
                    + "OR m.winner_tournament_team_id NOT IN (m.tournament_team1_id,m.tournament_team2_id) "
                    + "OR p.result<>CASE WHEN p.tournament_team_id=m.winner_tournament_team_id THEN 'WIN' ELSE 'LOSS' END "
                    + "OR (m.team1_score>m.team2_score AND m.winner_tournament_team_id<>m.tournament_team1_id) "
                    + "OR (m.team2_score>m.team1_score AND m.winner_tournament_team_id<>m.tournament_team2_id))),"
                    + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team1_id),"
                    + "(SELECT COUNT(*) FROM match_participants p WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team2_id) "
                    + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE "
                    + "m.rank_season_id=:season OR (t.sport_id=:sport AND t.is_ranked=1 AND (m.status='IN_PROGRESS' "
                    + "OR (m.status='COMPLETED' AND ((m.result_recorded_at>=:start AND m.result_recorded_at<:end) "
                    + "OR (m.actual_start_at>=:start AND m.actual_start_at<:end) "
                    + "OR (m.result_recorded_at IS NULL AND m.actual_start_at IS NULL))))) ORDER BY m.id")
                    .setParameter("season", season.season().id()).setParameter("sport", context.sportId())
                    .setParameter("start", java.sql.Timestamp.from(season.season().startAt()))
                    .setParameter("end", java.sql.Timestamp.from(season.season().endAt())).getResultList();
                status = inventory(context, season, rows);
            }
        }
        return new Evidence(status, context.sportId(), season.season().id(), season.season().version());
    }
    static Status inventory(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State state, List<Object[]> rows) {
        var season = state.season();
        if (!context.authoritative()) return Status.UNKNOWN;
        if (context.sportId() != season.sportId()) return Status.BLOCKED;
        if (!context.auditedTargets().contains(SeasonStatus.UPCOMING)) return Status.MISSING;
        boolean upcoming = season.status() == SeasonStatus.UPCOMING;
        if (!upcoming && season.status() != SeasonStatus.ACTIVE && season.status() != SeasonStatus.CLOSING) return Status.BLOCKED;
        if (!upcoming && (!context.auditedTargets().contains(SeasonStatus.ACTIVE) || season.enrollmentActivatedAt() == null))
            return Status.MISSING;
        if (!upcoming && (season.enrollmentActivatedAt().getNano() % 1000 != 0
                || season.enrollmentActivatedAt().isBefore(season.startAt()) || !season.enrollmentActivatedAt().isBefore(season.endAt())))
            return Status.BLOCKED;
        int activation = season.status() == SeasonStatus.CLOSING ? season.version() - 1 : season.version();
        Set<Long> ids = new HashSet<>(), sequences = new HashSet<>();
        for (Object[] r : rows) {
            if (n(r[1]) != context.sportId() || !ids.add(n(r[0]))) return Status.BLOCKED;
            if (r[2] == null) return "IN_PROGRESS".equals(r[6]) ? Status.BLOCKED : Status.UNKNOWN;
            if (upcoming || n(r[2]) != season.id() || r[3] == null || n(r[3]) != activation
                    || !JpaMatchSeasonCoordinator.POLICY.equals(r[5])) return Status.BLOCKED;
            if ("IN_PROGRESS".equals(r[6])) return Status.BLOCKED;
            if (!"COMPLETED".equals(r[6]) || r[4] == null || n(r[4]) <= 0 || !sequences.add(n(r[4]))
                    || r[7] == null || r[8] == null || r[9] == null || r[10] == null || r[11] == null
                    || n(r[10]) < 0 || n(r[11]) < 0 || n(r[10]) == n(r[11]) || r[12] == null
                    || n(r[13]) < 2 || n(r[14]) != 0 || n(r[15]) < 1 || n(r[16]) < 1) return Status.BLOCKED;
            java.time.Instant started = instant(r[9]), recorded = instant(r[7]);
            if (started == null || recorded == null) return Status.UNKNOWN;
            if (started.isBefore(season.enrollmentActivatedAt()) || !started.isBefore(season.endAt())
                    || recorded.isBefore(started)) return Status.BLOCKED;
        }
        if (sequences.size() != state.resultSequence()) return Status.BLOCKED;
        for (long sequence : sequences) if (sequence > state.resultSequence()) return Status.BLOCKED;
        // Empty inventories require coordinated writes, owning locks and persisted lifecycle audit/proof above.
        return Status.VERIFIED;
    }
    private static long n(Object value) { return value instanceof Number number ? number.longValue() : Long.MIN_VALUE; }
    private static java.time.Instant instant(Object value) {
        if (value instanceof java.time.Instant i) return i;
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof java.time.LocalDateTime d) return d.toInstant(java.time.ZoneOffset.UTC);
        return null;
    }
    @Override public TerminalEvidence completion(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        return new TerminalEvidence(unboundMatches(c, s), null, null);
    }
    @Override public TerminalEvidence emptySeason(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        return new TerminalEvidence(unboundMatches(c, s), null, null);
    }
}
