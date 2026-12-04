package com.sporthub.config;

import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import javax.sql.DataSource;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;

@Configuration(proxyBeanMethods = false)
@Profile({"dev", "runtime"})
@ConditionalOnProperty(name = "sporthub.development.rank-demo-matches", havingValue = "true")
public class RankDemoMatchConfiguration {
    @Bean
    RankDemoCourtGate demoCourtGate(Environment env) {
        if (CloudRuntime.active(env)) {
            CloudRuntime.configured(env);
            return new RankDemoCourtGate();
        }
        if (!DevelopmentV13Bootstrap.runtime(env)
                && (!RankDemoMode.enabled(env) || RankDemoMode.install(env)))
            throw new IllegalStateException("EXACT_RANK_DEMO_RUNTIME_REQUIRED");
        if (DevelopmentV13Bootstrap.runtime(env)) DevelopmentV13Bootstrap.configured(env);
        else LocalV12Application.configured(env);
        return new RankDemoCourtGate();
    }

    @Bean
    TournamentUnrankedSchemaVerifier.Ready demoResultReady(
            Environment env,
            MatchLifecycleService matches,
            JpaTransactionManager manager,
            DataSource ds) {
        return TournamentUnrankedSchemaVerifier.verifyUnit(
                env, matches.seasonPersistenceContext(), manager, ds);
    }

    @Bean
    @Primary
    MatchSchedulePolicy demoMatchSchedule(
            MatchLifecycleService matches, JpaTransactionManager manager, RankDemoCourtGate gate) {
        return new JpaMatchCourtBookingPolicy(matches.seasonPersistenceContext(), manager, gate);
    }

    @Bean
    TournamentResultV2Access demoResultAccess(
            MatchLifecycleService matches,
            WorkflowRosterReader rosters,
            TournamentUnrankedSchemaVerifier.Ready ready,
            JpaMatchSeasonCoordinator coordinator) {
        return new TournamentResultV2Access(
                matches.seasonPersistenceContext(), matches, rosters, ready);
    }

    @Bean
    JpaTournamentMatchLifecycle demoMatchLifecycle(
            MatchLifecycleService matches,
            WorkflowRosterReader rosters,
            TournamentUnrankedSchemaVerifier.Ready ready,
            JpaMatchSeasonCoordinator coordinator) {
        return new JpaTournamentMatchLifecycle(
                matches.seasonPersistenceContext(), matches, rosters, ready);
    }
}
