package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.function.Function;

public final class JpaSeasonLifecycleWriter {
    private final JpaSeasonLifecycleStore store;
    private final EntityManager em;
    private final SeasonAuthorizationPort authorization;
    private final SeasonEvidencePort evidence;
    private final Clock clock;

    public record Receipt(
            long seasonId,
            long sportId,
            SeasonStatus status,
            int version,
            boolean changed,
            Long auditId) {}

    public JpaSeasonLifecycleWriter(
            JpaSeasonLifecycleStore store,
            EntityManager em,
            SeasonAuthorizationPort authorization,
            SeasonEvidencePort evidence,
            Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.em = Objects.requireNonNull(em);
        this.authorization = Objects.requireNonNull(authorization);
        this.evidence = Objects.requireNonNull(evidence);
        this.clock = Objects.requireNonNull(clock);
    }

    public static JpaSeasonLifecycleWriter manual(
            JpaSeasonLifecycleStore store, EntityManager em, Clock clock) {
        return new JpaSeasonLifecycleWriter(
                store, em, new JpaSeasonAuthorization(em), new JpaSeasonMatchEvidence(em), clock);
    }

    public static JpaSeasonLifecycleWriter manual(
            JpaSeasonLifecycleStore store,
            EntityManager em,
            Clock clock,
            JpaMatchSeasonCoordinator coordinator) {
        return new JpaSeasonLifecycleWriter(
                store,
                em,
                new JpaSeasonAuthorization(em),
                new JpaSeasonMatchEvidence(em, coordinator),
                clock);
    }

    public Receipt create(Create request, long actor) {
        Objects.requireNonNull(request);
        return command(request.sportId(), null, actor, c -> c.prepareCreate(request, actor));
    }

    public Receipt activate(long sport, long season, Integer expected, long actor) {
        return command(
                sport, season, actor, c -> c.prepareActivation(sport, season, expected, actor));
    }

    public Receipt close(long sport, long season, Integer expected, long actor) {
        return command(sport, season, actor, c -> c.prepareClosing(sport, season, expected, actor));
    }

    public Receipt finalizeSeason(
            long sport,
            long season,
            int expected,
            long actor,
            String fingerprint,
            String confirmation) {
        return new JpaSeasonTerminalWriter(store, em, authorization, evidence, clock)
                .execute(sport, season, expected, actor, fingerprint, confirmation, null);
    }

    public Receipt terminalCommand(
            long sport,
            long season,
            int expected,
            long actor,
            String fingerprint,
            String confirmation,
            String reason,
            java.util.function.UnaryOperator<Receipt> seal) {
        return new JpaSeasonTerminalWriter(store, em, authorization, evidence, clock)
                .execute(sport, season, expected, actor, fingerprint, confirmation, reason, seal);
    }

    public Receipt voidSeason(
            long sport, long season, int expected, long actor, String fingerprint, String reason) {
        return new JpaSeasonTerminalWriter(store, em, authorization, evidence, clock)
                .execute(sport, season, expected, actor, fingerprint, null, reason);
    }

    public SeasonEvidencePort.TerminalEvidence terminalEvidence(
            long sport, long season, long actor, boolean finalize) {
        return new JpaSeasonTerminalWriter(store, em, authorization, evidence, clock)
                .preview(sport, season, actor, finalize);
    }

    JpaSeasonTerminalWriter.Inspection inspectFinalization(long sport, long season, long actor,
            int page, int size) {
        return new JpaSeasonTerminalWriter(store, em, authorization, evidence, clock)
                .inspect(sport, season, actor, true, page, size);
    }

    private Receipt command(
            long sport, Long season, long actor, Function<SeasonLifecycleCore, Decision> decide) {
        if (sport <= 0 || actor <= 0 || season != null && season <= 0)
            throw new IllegalArgumentException("Positive command identities required");

        return store.execute(
                sport,
                season,
                scope -> {
                    var context = store.context(scope, season);
                    SeasonLifecycleStore locked =
                            new SeasonLifecycleStore() {
                                @Override
                                public <T> T inspectLocked(
                                        long requestedSport,
                                        Long requestedSeason,
                                        Function<Context, T> action) {
                                    if (requestedSport != sport
                                            || !Objects.equals(requestedSeason, season))
                                        throw new IllegalStateException("Command routing mismatch");
                                    scope.sport();
                                    return action.apply(context);
                                }
                            };
                    Decision decision =
                            decide.apply(
                                    new SeasonLifecycleCore(
                                            locked, authorization, evidence, clock));
                    if (decision instanceof NotReady blocked)
                        throw new ConflictException(blocked.reason());
                    if (decision instanceof Unchanged retry) {
                        var s = retry.state().season();
                        return new Receipt(
                                s.id(), s.sportId(), s.status(), s.version(), false, null);
                    }
                    RankSeasonEntity row;
                    AuditIntent audit;
                    if (decision instanceof CreatePlan plan) {
                        row = RankSeasonEntity.upcoming(plan);
                        em.persist(row);
                        em.flush();
                        if (row.getId() == null || row.getId() <= 0)
                            throw new IllegalStateException("No generated Season identity");
                        audit = plan.audit();
                    } else {
                        row =
                                scope.seasons().stream()
                                        .filter(s -> s.getId().equals(season))
                                        .findFirst()
                                        .orElseThrow();
                        if (decision instanceof ActivationPlan plan) {
                            for (var baseline : plan.baselines())
                                em.persist(UserSeasonEnrollmentEntity.from(baseline));
                            em.flush();
                            row.activate(
                                    plan.expectedVersion(),
                                    plan.proposedVersion(),
                                    plan.proposedProofAt());
                            audit = plan.audit();
                        } else if (decision instanceof ClosingPlan plan) {
                            row.close(
                                    plan.expectedVersion(),
                                    plan.proposedVersion(),
                                    plan.audit().occurredAt());
                            audit = plan.audit();
                        } else throw new IllegalStateException("Unsupported lifecycle decision");
                        em.flush();
                    }
                    var receipt =
                            RankSeasonLifecycleAuditEntity.from(
                                    new RankSeasonLifecycleAuditEntity.Data(
                                            row.getId(),
                                            sport,
                                            audit.previous() == null
                                                    ? null
                                                    : audit.previous().name(),
                                            audit.target().name(),
                                            audit.previousVersion(),
                                            audit.newVersion(),
                                            "MANUAL",
                                            actor,
                                            audit.occurredAt()));
                    em.persist(receipt);
                    em.flush();
                    if (receipt.getId() == null || receipt.getId() <= 0)
                        throw new IllegalStateException("No generated audit identity");
                    if (!authorization.hasCurrentGrant(
                            context, actor, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS))
                        throw new SecurityException("Lifecycle grant revoked before commit");
                    if (decision instanceof ActivationPlan
                            && !clock.instant()
                                    .truncatedTo(ChronoUnit.MICROS)
                                    .isBefore(row.getEndAt()))
                        throw new ConflictException("Activation interval ended before commit");
                    return new Receipt(
                            row.getId(),
                            sport,
                            row.getStatus(),
                            row.getVersion(),
                            true,
                            receipt.getId());
                });
    }
}
