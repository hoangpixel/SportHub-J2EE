package com.sporthub.config;

import com.sporthub.service.*;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.orm.jpa.*;
import jakarta.persistence.*;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@Profile({"dev", "runtime"})
@ConditionalOnProperty(name = RankTerminalSchemaVerifier.ENABLED, havingValue = "true")
@Conditional(RankTerminalConfiguration.RuntimeOnly.class)
public class RankTerminalConfiguration {
    static final class RuntimeOnly implements Condition {
        public boolean matches(
                ConditionContext context,
                org.springframework.core.type.AnnotatedTypeMetadata metadata) {
            return CloudRuntime.team(context.getEnvironment())
                    || RankDemoMode.enabled(context.getEnvironment())
                            && !RankDemoMode.install(context.getEnvironment());
        }
    }

    @Bean
    JpaRepositoryFactoryBean<
                    RankSeasonLifecycleAuditJpaRepository, RankSeasonLifecycleAuditEntity, Long>
            terminalAuditRepository(EntityManagerFactory emf) {
        var bean =
                new JpaRepositoryFactoryBean<
                        RankSeasonLifecycleAuditJpaRepository,
                        RankSeasonLifecycleAuditEntity,
                        Long>(RankSeasonLifecycleAuditJpaRepository.class);
        bean.setEntityManager(SharedEntityManagerCreator.createSharedEntityManager(emf));
        bean.setTransactionManager("transactionManager");
        return bean;
    }

    @Bean
    JpaSeasonLifecycleWriter terminalLifecycle(
            SeasonWorkflowV2 workflow,
            MatchLifecycleService matches,
            JpaTransactionManager manager,
            TournamentUnrankedSchemaVerifier.Ready ready,
            JpaMatchSeasonCoordinator coordinator,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks,
            UserSeasonEnrollmentJpaRepository enrollments,
            RankSeasonLifecycleAuditJpaRepository audits) {
        var em = matches.seasonPersistenceContext();
        ready.require(em, manager);
        var runner =
                JpaSportTransactionRunner.forWorkflowMatches(
                        em, manager, sports, seasons, users, ranks);
        var store = new JpaSeasonLifecycleStore(runner, em, enrollments, audits);
        store.requireReadiness(() -> ready.require(em, manager));
        var writer = JpaSeasonLifecycleWriter.manual(store, em, Clock.systemUTC(), coordinator);
        workflow.configureTerminal(writer);
        return writer;
    }
}
