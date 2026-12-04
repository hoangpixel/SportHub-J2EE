package com.sporthubrank.workflowruntime.start;

import com.sporthub.config.*;
import com.sporthubrank.persistence.*;
import com.sporthub.service.MatchLifecycleService;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.orm.jpa.JpaTransactionManager;

@Configuration(proxyBeanMethods = false)
@Import(com.sporthubrank.workflowruntime.WorkflowV2Configuration.class)
@ConditionalOnProperty(name = "sporthub.tournament.start.rollout-approved", havingValue = "true")
public class TournamentStartConfiguration {
    @Bean
    static org.springframework.beans.factory.config.BeanFactoryPostProcessor startApproval(
            Environment env) {
        return f -> TournamentStartSchemaVerifier.approval(env);
    }

    @Bean
    TournamentStartSchemaVerifier.Ready startReady(
            Environment env,
            WorkflowRuntimeReady existing,
            MatchLifecycleService matches,
            org.springframework.transaction.PlatformTransactionManager manager,
            DataSource ds) {
        existing.requireUnit(matches.seasonPersistenceContext());
        var ready = existing.startReady();
        if (ready == null) throw new IllegalStateException("VERIFIED_V10_CAPABILITY_REQUIRED");
        ready.requireUnit(matches.seasonPersistenceContext(), (JpaTransactionManager) manager);
        return ready;
    }

    @Bean
    TournamentStartWriter tournamentStartWriter(
            TournamentStartSchemaVerifier.Ready ready,
            MatchLifecycleService matches,
            org.springframework.transaction.PlatformTransactionManager manager,
            RegistrationWorkflowV2 registrations,
            com.sporthub.service.TournamentLocationService locations) {
        var writer =
                new TournamentStartWriter(
                        matches.seasonPersistenceContext(),
                        (JpaTransactionManager) manager,
                        registrations,
                        ready,
                        java.time.Clock.systemUTC());
        writer.configureVenueScope(locations::requireVenueScope);
        return writer;
    }
}
