package com.sporthubrank.persistence;

import java.util.*;
import jakarta.persistence.EntityManager;

public final class WorkflowRosterReader {
    private final OfficialEntryMaterializer official;
    private final RegistrationWorkflowV2 registrations;

    public WorkflowRosterReader(EntityManager em, RegistrationWorkflowV2 registrations) {
        this.official = new OfficialEntryMaterializer(em);
        this.registrations = Objects.requireNonNull(registrations);
    }

    public OfficialEntryMaterializer.Verified entry(long canonicalEntry) {
        return official.verify(canonicalEntry, registrations);
    }

    public List<Long> roster(long canonicalEntry) {
        return entry(canonicalEntry).players().stream()
                .map(com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer::userId)
                .toList();
    }
}
