package com.sporthub.domain.ranking;

public interface SeasonEvidencePort {
    enum Status {
        VERIFIED,
        BLOCKED,
        UNKNOWN,
        MISSING
    }

    enum EmptyClassification {
        A,
        B,
        C
    }

    record Evidence(Status status, long sportId, long seasonId, int version) {}

    record TerminalEvidence(
            Evidence scope, String fingerprint, EmptyClassification classification) {}

    Evidence unboundMatches(
            SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);

    TerminalEvidence completion(
            SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);

    TerminalEvidence emptySeason(
            SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);
}
