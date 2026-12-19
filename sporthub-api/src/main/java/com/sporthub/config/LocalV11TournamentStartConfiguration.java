package com.sporthub.config;

import com.sporthub.service.MatchLifecycleService;
import com.sporthubrank.persistence.*;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@Profile({"dev", "runtime"})
@ConditionalOnProperty(name = LocalV11TournamentStartConfiguration.ENABLED, havingValue = "true")
public class LocalV11TournamentStartConfiguration {
    public static final String ENABLED = "sporthub.tournament.start.local-v11-enabled";

    static void approval(Environment env) {
        if (!env.getProperty(ENABLED, Boolean.class, false))
            throw new IllegalStateException("LOCAL_V11_START_OPT_IN_REQUIRED");
        LocalV11WorkflowConfiguration.approval(env);
    }

    @Bean
    static BeanFactoryPostProcessor localStartApproval(Environment env) {
        return factory -> approval(env);
    }

    @Bean
    TournamentStartWriter localTournamentStartWriter(
            Environment env,
            WorkflowRuntimeReady workflow,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            DataSource ds,
            RegistrationWorkflowV2 registrations,
            org.springframework.beans.factory.ObjectProvider<
                            com.sporthub.service.TournamentResultV2Access>
                    results,
            com.sporthub.service.TournamentLocationService locations) {
        var em = matches.seasonPersistenceContext();
        var writer =
                new TournamentStartWriter(
                        em,
                        (JpaTransactionManager) manager,
                        registrations,
                        workflow.localStartReady(env, em, manager, ds),
                        Clock.systemUTC());
        writer.configureVenueScope(locations::requireVenueScope);
        writer.configureCurrentStructureVerifier(
                tournament -> {
                    var verifier = results.getIfAvailable();
                    if (verifier == null)
                        throw new IllegalStateException("RESULT_STRUCTURE_VERIFIER_REQUIRED");
                    return verifier.verifyCurrentStructure(tournament);
                });
        return writer;
    }
}
