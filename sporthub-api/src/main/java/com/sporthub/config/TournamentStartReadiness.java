package com.sporthub.config;

import jakarta.persistence.EntityManager;
import org.springframework.orm.jpa.JpaTransactionManager;

/** Only strict installed-schema factories may mint this capability; no rollout or writer registration. */
public sealed interface TournamentStartReadiness permits TournamentStartSchemaVerifier.Ready, WorkflowRuntimeReady.LocalStartReady, TournamentUnrankedSchemaVerifier.Ready {
    void requireUnit(EntityManager actual,JpaTransactionManager manager);
    void recheck();
}
