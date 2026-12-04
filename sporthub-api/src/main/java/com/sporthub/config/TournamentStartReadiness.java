package com.sporthub.config;

import jakarta.persistence.EntityManager;
import org.springframework.orm.jpa.JpaTransactionManager;

public sealed interface TournamentStartReadiness
        permits TournamentStartSchemaVerifier.Ready,
                WorkflowRuntimeReady.LocalStartReady,
                TournamentUnrankedSchemaVerifier.Ready {
    void requireUnit(EntityManager actual, JpaTransactionManager manager);

    void recheck();
}
