package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.ranking.SeasonLifecyclePolicy.State;
import com.sporthub.enums.SportStatus;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.function.Function;

public final class JpaSeasonLifecycleStore implements SeasonLifecycleStore {
    private Runnable readiness = () -> {};

    public void requireReadiness(Runnable check) {
        this.readiness = Objects.requireNonNull(check);
    }

    private final JpaSportTransactionRunner runner;
    private final EntityManager em;
    private final UserSeasonEnrollmentJpaRepository enrollments;
    private final RankSeasonLifecycleAuditJpaRepository audits;

    public JpaSeasonLifecycleStore(
            JpaSportTransactionRunner runner,
            EntityManager em,
            UserSeasonEnrollmentJpaRepository enrollments,
            RankSeasonLifecycleAuditJpaRepository audits) {
        this.runner = runner;
        this.em = em;
        this.enrollments = enrollments;
        this.audits = audits;
    }

    @Override
    public <T> T inspectLocked(long sportId, Long seasonId, Function<Context, T> action) {
        return execute(sportId, seasonId, scope -> action.apply(context(scope, seasonId)));
    }

    <T> T execute(
            long sportId, Long seasonId, Function<JpaSportTransactionRunner.Scope, T> action) {
        return runner.execute(
                sportId,
                seasonId,
                scope -> {
                    readiness.run();
                    return action.apply(scope);
                });
    }

    Context context(JpaSportTransactionRunner.Scope scope, Long seasonId) {
        long sport = scope.sport().getId();
        var rows =
                scope.seasons().stream()
                        .map(
                                s ->
                                        new State(
                                                s.snapshot(),
                                                s.getSeasonNumber(),
                                                s.getName(),
                                                s.getResultSequence()))
                        .toList();
        var ranks = new ArrayList<Rank>();
        var users =
                em.createQuery(
                                "select r.user.id from UserSportRank r where r.sport.id = :sport order by r.user.id",
                                Long.class)
                        .setParameter("sport", sport)
                        .getResultList();
        for (long user : users) {
            var r =
                    scope.lockRank(user)
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "Rank disappeared under Sport lock"));
            ranks.add(
                    new Rank(
                            r.getId(),
                            user,
                            sport,
                            r.getRatingPoints(),
                            r.getRankTier(),
                            r.getRankedMatches(),
                            r.getWins(),
                            r.getLosses(),
                            r.getDraws()));
        }
        var baseline =
                seasonId == null
                        ? List.<Enrollment>of()
                        : enrollments.findBySeasonIdOrderByUserIdAsc(seasonId).stream()
                                .map(UserSeasonEnrollmentEntity::snapshot)
                                .toList();
        Set<SeasonStatus> targets = new HashSet<>();
        if (seasonId != null)
            for (var audit : audits.findBySeasonIdOrderByIdAsc(seasonId)) {
                if (audit.getSportId() != sport
                        || !targets.add(SeasonStatus.valueOf(audit.getNewStatus())))
                    throw new IllegalStateException("Lifecycle audit inventory inconsistent");
            }
        return new Context(
                sport,
                scope.sport().getStatus() == SportStatus.ACTIVE,
                true,
                rows,
                ranks,
                baseline,
                targets);
    }
}
