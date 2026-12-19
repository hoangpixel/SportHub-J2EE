package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import static com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant.*;
import static com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.function.Function;

public final class SeasonLifecycleCore {
    private final SeasonLifecycleStore store;
    private final SeasonAuthorizationPort authorization;
    private final SeasonEvidencePort evidence;
    private final Clock clock;

    public SeasonLifecycleCore(
            SeasonLifecycleStore store,
            SeasonAuthorizationPort authorization,
            SeasonEvidencePort evidence,
            Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.authorization = Objects.requireNonNull(authorization);
        this.evidence = Objects.requireNonNull(evidence);
        this.clock = Objects.requireNonNull(clock);
    }

    private Decision inspect(
            long sportId,
            Long seasonId,
            long actor,
            SeasonAuthorizationPort.Grant grant,
            Function<SeasonLifecycleStore.Context, Decision> action) {
        if (sportId <= 0 || actor <= 0 || (seasonId != null && seasonId <= 0))
            throw new IllegalArgumentException("Positive identities required");
        return store.inspectLocked(
                sportId,
                seasonId,
                c -> {
                    context(c);
                    if (c.sportId() != sportId)
                        throw new IllegalStateException("Locked Sport routing changed");
                    authorize(c, actor, grant);
                    Decision result = Objects.requireNonNull(action.apply(c));
                    authorize(c, actor, grant);
                    return result;
                });
    }

    private void authorize(
            SeasonLifecycleStore.Context c, long actor, SeasonAuthorizationPort.Grant grant) {
        if (!authorization.hasCurrentGrant(c, actor, grant))
            throw new SecurityException("Current persisted Season grant required");
    }

    public Decision prepareCreate(Create request, long actor) {
        Objects.requireNonNull(request);
        return inspect(
                request.sportId(),
                null,
                actor,
                MANAGE_RANK_SEASONS,
                c -> create(c, request, actor, now()));
    }

    public Decision prepareActivation(
            long sportId, long seasonId, Integer expectedVersion, long actor) {
        return inspect(
                sportId,
                seasonId,
                actor,
                MANAGE_RANK_SEASONS,
                c -> {
                    State s = find(c, seasonId);
                    return activate(
                            c,
                            s,
                            expectedVersion,
                            actor,
                            now(),
                            s.season().status() == SeasonStatus.ACTIVE
                                    ? null
                                    : evidence.unboundMatches(c, s));
                });
    }

    public Decision prepareClosing(
            long sportId, long seasonId, Integer expectedVersion, long actor) {
        return inspect(
                sportId,
                seasonId,
                actor,
                MANAGE_RANK_SEASONS,
                c -> {
                    State s = find(c, seasonId);
                    return close(
                            c,
                            s,
                            expectedVersion,
                            actor,
                            now(),
                            s.season().status() == SeasonStatus.CLOSING
                                    ? null
                                    : evidence.unboundMatches(c, s));
                });
    }

    public Decision prepareFinalization(
            long sportId,
            long seasonId,
            int expectedVersion,
            long actor,
            String fingerprint,
            String confirmation) {
        if (!"FINALIZE_SEASON_V1".equals(confirmation)
                || !hash(fingerprint)
                || expectedVersion <= 0)
            throw new IllegalArgumentException(
                    "Exact finalization acknowledgement, version and fingerprint required");
        return inspect(
                sportId,
                seasonId,
                actor,
                FINALIZE_RANK_SEASONS,
                c -> {
                    State s = find(c, seasonId);
                    if (s.season().status() == SeasonStatus.CLOSED)
                        return new NotReady("CLOSED_RETRY_AUDIT_REQUIRED_NO_RESET");
                    require(
                            s.season().status() == SeasonStatus.CLOSING,
                            "Finalize requires CLOSING");
                    version(s.season(), expectedVersion, false);
                    matching(c, s.season());
                    return finalizeSeason(
                            c, s, expectedVersion, fingerprint, now(), evidence.completion(c, s));
                });
    }

    public Decision prepareVoid(long sportId, long seasonId, long actor, String reason) {
        String normalized = trim(reason);
        if (normalized == null || normalized.isEmpty() || normalized.length() > 500)
            throw new IllegalArgumentException("Trimmed VOID reason 1..500 required");
        return inspect(
                sportId,
                seasonId,
                actor,
                MANAGE_RANK_SEASONS,
                c -> {
                    State s = find(c, seasonId);
                    if (s.season().status() == SeasonStatus.VOIDED)
                        return new NotReady("VOIDED_RETRY_AUDIT_REQUIRED");
                    require(s.season().status() == SeasonStatus.CLOSING, "VOID requires CLOSING");
                    proof(s.season());
                    require(!now().isBefore(s.season().endAt()), "Season has not ended");
                    matching(c, s.season());
                    require(s.resultSequence() == 0, "Rated activity prevents VOID");
                    var terminal = evidence.emptySeason(c, s);
                    if (terminal == null
                            || !verified(terminal.scope(), s.season())
                            || !hash(terminal.fingerprint())
                            || terminal.classification() == null)
                        return new NotReady("EMPTY_SEASON_EVIDENCE_NOT_VERIFIED");
                    return new NotReady("EXPLICIT_VOID_VERSION_AND_FINGERPRINT_REQUIRED");
                });
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    public Decision prepareVoid(
            long sportId,
            long seasonId,
            int expected,
            long actor,
            String reason,
            String fingerprint) {
        String normalized = normalizeVoidReason(reason);
        if (expected <= 0 || !validHash(fingerprint))
            throw new IllegalArgumentException("Explicit VOID version and fingerprint required");
        return inspect(
                sportId,
                seasonId,
                actor,
                MANAGE_RANK_SEASONS,
                c -> {
                    State s = find(c, seasonId);
                    if (s.season().status() == SeasonStatus.VOIDED)
                        return new NotReady("VOIDED_RETRY_AUDIT_REQUIRED");
                    require(s.season().status() == SeasonStatus.CLOSING, "VOID requires CLOSING");
                    version(s.season(), expected, false);
                    matching(c, s.season());
                    return voidSeason(
                            c,
                            s,
                            expected,
                            fingerprint,
                            normalized,
                            now(),
                            evidence.emptySeason(c, s));
                });
    }

    private static boolean hash(String value) {
        return value != null
                && value.length() == 64
                && value.chars()
                        .allMatch(
                                c ->
                                        c >= '0' && c <= '9'
                                                || c >= 'a' && c <= 'f'
                                                || c >= 'A' && c <= 'F');
    }
}
