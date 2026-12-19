package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.EloPolicy;
import java.time.Instant;
import java.util.*;

public final class SeasonLifecyclePolicy {
    private SeasonLifecyclePolicy() {}

    public record State(Season season, int number, String name, long resultSequence) {}

    public record Create(long sportId, int number, String name, Instant startAt, Instant endAt) {}

    public record AuditIntent(
            SeasonStatus previous,
            SeasonStatus target,
            int previousVersion,
            int newVersion,
            long actorId,
            Instant occurredAt) {}

    public sealed interface Decision
            permits CreatePlan,
                    ActivationPlan,
                    ClosingPlan,
                    FinalizationPlan,
                    VoidPlan,
                    Unchanged,
                    NotReady {}

    public record FinalizationPlan(
            long seasonId,
            int expectedVersion,
            int proposedVersion,
            String evidenceFingerprint,
            List<Standing> standings,
            Instant occurredAt)
            implements Decision {
        public FinalizationPlan {
            standings = List.copyOf(standings);
        }
    }

    public record VoidPlan(
            long seasonId,
            int expectedVersion,
            int proposedVersion,
            String evidenceFingerprint,
            SeasonEvidencePort.EmptyClassification classification,
            String reason,
            Instant occurredAt)
            implements Decision {}

    public record CreatePlan(State candidate, AuditIntent audit) implements Decision {}

    public record ActivationPlan(
            long seasonId,
            int expectedVersion,
            int proposedVersion,
            Instant proposedProofAt,
            List<Enrollment> baselines,
            AuditIntent audit)
            implements Decision {
        public ActivationPlan {
            baselines = List.copyOf(baselines);
        }
    }

    public record ClosingPlan(
            long seasonId, int expectedVersion, int proposedVersion, AuditIntent audit)
            implements Decision {}

    public enum Retry {
        ALREADY_EXISTS,
        ALREADY_ACTIVE,
        ALREADY_CLOSING
    }

    public record Unchanged(State state, Retry code) implements Decision {}

    public record NotReady(String reason) implements Decision {}

    public record Standing(
            Rank lifetime,
            int position,
            int matches,
            int wins,
            int losses,
            int draws,
            int nextRating,
            String nextTier) {}

    public static void utcMicros(Instant value) {
        if (value == null || value.getNano() % 1000 != 0)
            throw new IllegalArgumentException("UTC Instant with microsecond precision required");
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new ConflictException(message);
    }

    static String trim(String value) {
        if (value == null) return null;
        int start = 0, end = value.length();
        while (start < end && whitespace(value.charAt(start))) start++;
        while (end > start && whitespace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    private static boolean whitespace(char c) {
        return c >= '\t' && c <= '\r' || c == '\u0085' || Character.isSpaceChar(c);
    }

    static void context(SeasonLifecycleStore.Context c) {
        Objects.requireNonNull(c, "Locked context required");
        if (!c.authoritative())
            throw new IllegalStateException("Authoritative locked inventories required");
        if (c.sportId() <= 0) throw new IllegalStateException("Invalid locked Sport identity");
        Set<Long> ids = new HashSet<>();
        for (State row : c.history()) {
            Objects.requireNonNull(row.season());
            Season s = row.season();
            require(
                    s.id() > 0 && s.sportId() == c.sportId() && ids.add(s.id()),
                    "Invalid Season inventory identity");
            require(
                    s.status() != null && s.version() > 0 && row.resultSequence() >= 0,
                    "Invalid Season state");
            utcMicros(s.startAt());
            utcMicros(s.endAt());
            require(s.startAt().isBefore(s.endAt()), "Invalid Season interval");
        }
    }

    static State find(SeasonLifecycleStore.Context c, long id) {
        return c.history().stream()
                .filter(s -> s.season().id() == id)
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Season not found"));
    }

    public static Decision create(
            SeasonLifecycleStore.Context c, Create request, long actor, Instant now) {
        context(c);
        Objects.requireNonNull(request);
        utcMicros(now);
        if (actor <= 0) throw new IllegalArgumentException("Positive actor required");
        String name = trim(request.name());
        if (request.sportId() <= 0
                || request.number() <= 0
                || request.sportId() != c.sportId()
                || name == null
                || name.isEmpty()
                || name.length() > 150)
            throw new IllegalArgumentException(
                    "Valid Sport/number and trimmed name 1..150 required");
        utcMicros(request.startAt());
        utcMicros(request.endAt());
        if (!request.startAt().isBefore(request.endAt()))
            throw new IllegalArgumentException("Start must precede end");
        require(c.sportActive(), "Sport is not ACTIVE");
        var same = c.history().stream().filter(s -> s.number() == request.number()).toList();
        require(same.size() <= 1, "Duplicate Season number in history");
        if (!same.isEmpty()) {
            State s = same.getFirst();
            require(
                    name.equals(s.name())
                            && request.startAt().equals(s.season().startAt())
                            && request.endAt().equals(s.season().endAt()),
                    "Season number conflicts with existing payload");
            return new Unchanged(s, Retry.ALREADY_EXISTS);
        }
        noOverlap(c, 0, request.startAt(), request.endAt());
        State candidate =
                new State(
                        new Season(
                                0,
                                c.sportId(),
                                SeasonStatus.UPCOMING,
                                1,
                                request.startAt(),
                                request.endAt(),
                                null),
                        request.number(),
                        name,
                        0);
        return new CreatePlan(
                candidate, new AuditIntent(null, SeasonStatus.UPCOMING, 0, 1, actor, now));
    }

    static void noOverlap(
            SeasonLifecycleStore.Context c, long excluded, Instant start, Instant end) {
        require(
                c.history().stream()
                        .noneMatch(
                                s ->
                                        s.season().id() != excluded
                                                && start.isBefore(s.season().endAt())
                                                && s.season().startAt().isBefore(end)),
                "Season intervals overlap");
    }

    static List<Rank> orderedRanks(SeasonLifecycleStore.Context c) {
        var users = new HashSet<Long>();
        var ids = new HashSet<Long>();
        for (Rank rank : c.ranks()) {
            require(
                    rank.id() > 0
                            && rank.userId() > 0
                            && rank.sportId() == c.sportId()
                            && users.add(rank.userId())
                            && ids.add(rank.id()),
                    "Invalid or duplicate Rank identity");
            require(
                    EloPolicy.tier(rank.ratingPoints()).equals(rank.rankTier())
                            && validCounters(
                                    rank.rankedMatches(), rank.wins(), rank.losses(), rank.draws()),
                    "Invalid Rank tier/counters");
        }
        return c.ranks().stream().sorted(Comparator.comparingLong(Rank::userId)).toList();
    }

    static void proof(Season s) {
        Instant proof = s.enrollmentActivatedAt();
        require(
                proof != null && proof.getNano() % 1000 == 0,
                "Missing or imprecise persisted activation proof");
        require(
                !s.enrollmentActivatedAt().isBefore(s.startAt())
                        && s.enrollmentActivatedAt().isBefore(s.endAt()),
                "Invalid activation proof");
    }

    static void matching(SeasonLifecycleStore.Context c, Season s) {
        proof(s);
        var ranks = orderedRanks(c);
        require(
                c.enrollments().size() == ranks.size(),
                "Incomplete enrollment inventory; no repair");
        for (Rank rank : ranks) {
            var matches =
                    c.enrollments().stream().filter(e -> e.userId() == rank.userId()).toList();
            require(matches.size() == 1, "Missing/duplicate enrollment; no bootstrap");
            requireMatchingEnrollment(s, rank, matches.getFirst());
        }
    }

    static void version(Season s, Integer expected, boolean retry) {
        if (expected != null && expected <= 0)
            throw new IllegalArgumentException("Positive expectedVersion required");
        require(
                expected == null
                        || expected == s.version()
                        || (retry && expected == s.version() - 1),
                "Stale lifecycle version");
    }

    public static Decision activate(
            SeasonLifecycleStore.Context c,
            State row,
            Integer expected,
            long actor,
            Instant now,
            SeasonEvidencePort.Evidence evidence) {
        context(c);
        utcMicros(now);
        Season s = row.season();
        if (actor <= 0) throw new IllegalArgumentException("Positive actor required");
        require(row.equals(find(c, s.id())), "Season differs from authoritative inventory");
        if (s.status() == SeasonStatus.ACTIVE) {
            version(s, expected, true);
            matching(c, s);
            return new Unchanged(row, Retry.ALREADY_ACTIVE);
        }
        require(s.status() == SeasonStatus.UPCOMING, "Activation requires UPCOMING or ACTIVE");
        version(s, expected, false);
        require(c.sportActive(), "Sport is not ACTIVE");
        require(
                !now.isBefore(s.startAt()) && now.isBefore(s.endAt()),
                "Activation outside Season interval");
        require(
                s.enrollmentActivatedAt() == null
                        && c.enrollments().isEmpty()
                        && row.resultSequence() == 0,
                "Conflicting activation provenance; no repair");
        require(
                !c.auditedTargets().contains(SeasonStatus.ACTIVE),
                "Prior activation audit conflicts with UPCOMING");
        require(
                c.history().stream()
                        .noneMatch(
                                other ->
                                        other.season().id() != s.id()
                                                && (other.season().status() == SeasonStatus.ACTIVE
                                                        || other.season().status()
                                                                == SeasonStatus.CLOSING)),
                "Sport occupied");
        noOverlap(c, s.id(), s.startAt(), s.endAt());
        if (!verified(evidence, s)) return new NotReady("UNBOUND_MATCH_EVIDENCE_NOT_VERIFIED");
        int next = Math.addExact(s.version(), 1);
        var baselines =
                orderedRanks(c).stream()
                        .map(
                                r ->
                                        new Enrollment(
                                                s.id(),
                                                s.sportId(),
                                                r.userId(),
                                                r.id(),
                                                next,
                                                r.ratingPoints(),
                                                r.rankTier(),
                                                r.rankedMatches(),
                                                r.wins(),
                                                r.losses(),
                                                r.draws(),
                                                r.rankedMatches() == 0
                                                        ? EnrollmentSource.FRESH_START
                                                        : EnrollmentSource.LEGACY_CARRY_FORWARD,
                                                now,
                                                now))
                        .toList();
        return new ActivationPlan(
                s.id(),
                s.version(),
                next,
                now,
                baselines,
                new AuditIntent(s.status(), SeasonStatus.ACTIVE, s.version(), next, actor, now));
    }

    public static Decision close(
            SeasonLifecycleStore.Context c,
            State row,
            Integer expected,
            long actor,
            Instant now,
            SeasonEvidencePort.Evidence evidence) {
        context(c);
        utcMicros(now);
        Season s = row.season();
        if (actor <= 0) throw new IllegalArgumentException("Positive actor required");
        require(row.equals(find(c, s.id())), "Season differs from authoritative inventory");
        require(
                s.status() == SeasonStatus.ACTIVE || s.status() == SeasonStatus.CLOSING,
                "Close requires ACTIVE/CLOSING");
        version(s, expected, s.status() == SeasonStatus.CLOSING);
        proof(s);
        if (s.status() == SeasonStatus.CLOSING) {

            matching(c, s);
            return new Unchanged(row, Retry.ALREADY_CLOSING);
        }
        require(!now.isBefore(s.endAt()), "Season has not ended");
        require(
                !c.auditedTargets().contains(SeasonStatus.CLOSING),
                "Prior close audit conflicts with ACTIVE");
        matching(c, s);
        if (!verified(evidence, s)) return new NotReady("UNBOUND_MATCH_EVIDENCE_NOT_VERIFIED");
        int next = Math.addExact(s.version(), 1);
        return new ClosingPlan(
                s.id(),
                s.version(),
                next,
                new AuditIntent(s.status(), SeasonStatus.CLOSING, s.version(), next, actor, now));
    }

    static boolean verified(SeasonEvidencePort.Evidence e, Season s) {
        return e != null
                && e.status() == SeasonEvidencePort.Status.VERIFIED
                && e.sportId() == s.sportId()
                && e.seasonId() == s.id()
                && e.version() == s.version();
    }

    public static List<Standing> previewFinalization(SeasonLifecycleStore.Context c, State row) {
        context(c);
        Season s = row.season();
        require(s.status() == SeasonStatus.CLOSING, "Snapshot requires CLOSING");
        require(row.equals(find(c, s.id())), "Season differs from authoritative inventory");
        matching(c, s);
        var ranks =
                orderedRanks(c).stream()
                        .sorted(
                                Comparator.comparingInt(Rank::ratingPoints)
                                        .reversed()
                                        .thenComparingLong(Rank::userId))
                        .toList();
        var result = new ArrayList<Standing>();
        for (Rank rank : ranks) {
            var e =
                    c.enrollments().stream()
                            .filter(v -> v.userId() == rank.userId())
                            .findFirst()
                            .orElseThrow();
            int next = EloPolicy.resetRating(rank.ratingPoints());
            result.add(
                    new Standing(
                            rank,
                            result.size() + 1,
                            Math.subtractExact(rank.rankedMatches(), e.baselineRankedMatches()),
                            Math.subtractExact(rank.wins(), e.baselineWins()),
                            Math.subtractExact(rank.losses(), e.baselineLosses()),
                            Math.subtractExact(rank.draws(), e.baselineDraws()),
                            next,
                            EloPolicy.tier(next)));
        }
        return List.copyOf(result);
    }

    public static Decision finalizeSeason(
            SeasonLifecycleStore.Context c,
            State row,
            int expected,
            String fingerprint,
            Instant now,
            SeasonEvidencePort.TerminalEvidence evidence) {
        context(c);
        utcMicros(now);
        var s = row.season();
        require(
                s.status() == SeasonStatus.CLOSING && !now.isBefore(s.endAt()),
                "Finalize requires ended CLOSING Season");
        version(s, expected, false);
        var standings = previewFinalization(c, row);
        if (evidence == null
                || !verified(evidence.scope(), s)
                || !validHash(evidence.fingerprint())
                || !evidence.fingerprint().equalsIgnoreCase(fingerprint))
            return new NotReady("COMPLETION_EVIDENCE_NOT_VERIFIED");
        require(!standings.isEmpty(), "No snapshots to finalize; evaluate VOID");
        return new FinalizationPlan(
                s.id(),
                s.version(),
                Math.addExact(s.version(), 1),
                evidence.fingerprint().toUpperCase(Locale.ROOT),
                standings,
                now);
    }

    public static Decision voidSeason(
            SeasonLifecycleStore.Context c,
            State row,
            int expected,
            String fingerprint,
            String reason,
            Instant now,
            SeasonEvidencePort.TerminalEvidence evidence) {
        context(c);
        utcMicros(now);
        var s = row.season();
        require(
                row.equals(find(c, s.id()))
                        && s.status() == SeasonStatus.CLOSING
                        && !now.isBefore(s.endAt()),
                "VOID requires ended CLOSING Season");
        version(s, expected, false);
        matching(c, s);
        require(row.resultSequence() == 0, "Rated activity prevents VOID");
        requireUnchangedBaselines(c);
        if (evidence == null
                || !verified(evidence.scope(), s)
                || !validHash(evidence.fingerprint())
                || !evidence.fingerprint().equalsIgnoreCase(fingerprint)
                || evidence.classification() == null)
            return new NotReady("EMPTY_SEASON_EVIDENCE_NOT_VERIFIED");
        if (evidence.classification() == SeasonEvidencePort.EmptyClassification.C)
            return new NotReady("WALKOVER_PROVENANCE_NOT_IMPLEMENTED");
        require(
                evidence.classification()
                        == (c.enrollments().isEmpty()
                                ? SeasonEvidencePort.EmptyClassification.B
                                : SeasonEvidencePort.EmptyClassification.A),
                "Empty classification mismatch");
        return new VoidPlan(
                s.id(),
                s.version(),
                Math.addExact(s.version(), 1),
                evidence.fingerprint().toUpperCase(Locale.ROOT),
                evidence.classification(),
                normalizeVoidReason(reason),
                now);
    }

    public static void requireUnchangedBaselines(SeasonLifecycleStore.Context c) {
        for (Rank rank : c.ranks()) {
            var e =
                    c.enrollments().stream()
                            .filter(v -> v.userId() == rank.userId())
                            .findFirst()
                            .orElseThrow();
            require(
                    rank.ratingPoints() == e.initialRating()
                            && rank.rankTier().equals(e.initialRankTier())
                            && rank.rankedMatches() == e.baselineRankedMatches()
                            && rank.wins() == e.baselineWins()
                            && rank.losses() == e.baselineLosses()
                            && rank.draws() == e.baselineDraws(),
                    "Activity or changed baseline prevents VOID");
        }
    }

    public static String normalizeVoidReason(String reason) {
        String normalized = trim(reason);
        if (normalized == null || normalized.isEmpty() || normalized.length() > 500)
            throw new IllegalArgumentException("Trimmed VOID reason 1..500 required");
        return normalized;
    }

    public static boolean validHash(String value) {
        return value != null && value.matches("[0-9A-Fa-f]{64}");
    }
}
