package com.sporthubrank.workflowruntime;

import com.sporthub.config.*;
import com.sporthub.service.MatchLifecycleService;
import com.sporthubrank.persistence.*;
import com.sporthubrank.workflow.*;
import jakarta.persistence.*;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sporthub.workflow.v2.enabled", havingValue = "true")
public class WorkflowV2Configuration {
    @Bean
    static BeanFactoryPostProcessor workflowApproval(Environment env) {
        return factory -> WorkflowRuntimeReady.approval(env);
    }

    @Bean
    static PersistenceManagedTypes workflowManagedTypes(ResourceLoader loader) {
        return SeasonRegistrationCandidate.managedTypes(
                new PersistenceManagedTypesScanner(loader).scan("com.sporthub.entity"));
    }

    @Bean
    WorkflowRuntimeReady workflowReady(
            Environment env,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            DataSource datasource) {
        return WorkflowRuntimeReady.verify(
                env, matches.seasonPersistenceContext(), manager, datasource);
    }

    @Bean
    WorkflowTransaction workflowTransaction(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new WorkflowTransaction(em, (JpaTransactionManager) manager);
    }

    @Bean
    JpaSportTransactionRunner workflowMatchRunner(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            com.sporthub.repository.SportRepository sports,
            RankSeasonJpaRepository seasons,
            com.sporthub.repository.UserRepository users,
            com.sporthub.repository.UserSportRankRepository ranks) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return JpaSportTransactionRunner.forWorkflowMatches(
                em, (JpaTransactionManager) manager, sports, seasons, users, ranks);
    }

    @Bean
    JpaMatchSeasonCoordinator workflowMatchCoordinator(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            JpaSportTransactionRunner runner,
            WorkflowRosterReader rosters) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        var coordinator = new JpaMatchSeasonCoordinator(runner, em, Clock.systemUTC(), rosters);
        matches.configureSeasonCoordinator(coordinator);
        return coordinator;
    }

    @Bean
    JpaSeasonMatchEvidence workflowMatchEvidence(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            ObjectProvider<JpaMatchSeasonCoordinator> coordinators) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new JpaSeasonMatchEvidence(em, coordinators.getIfAvailable());
    }

    @Bean
    SeasonWorkflowV2 seasonWorkflowV2(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            WorkflowTransaction tx,
            JpaSeasonMatchEvidence evidence) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new SeasonWorkflowV2(em, tx, evidence, Clock.systemUTC());
    }

    @Bean
    RegistrationWorkflowV2 registrationWorkflowV2(
            WorkflowRuntimeReady ready, MatchLifecycleService matches, WorkflowTransaction tx) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new RegistrationWorkflowV2(em, tx, Clock.systemUTC());
    }

    @Bean
    WorkflowRosterReader workflowRosterReader(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            RegistrationWorkflowV2 registrations) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new WorkflowRosterReader(em, registrations);
    }

    @Bean
    JpaRepositoryFactoryBean<WorkflowOfficialEntryRepository, WorkflowOfficialEntryEntity, Long>
            workflowOfficialEntries(EntityManagerFactory emf) {
        return repository(WorkflowOfficialEntryRepository.class, emf);
    }

    @Bean
    AccountSeasonEnrollment accountSeasonEnrollment(
            WorkflowRuntimeReady ready, MatchLifecycleService matches) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new AccountSeasonEnrollment(
                em, ready.sources(), Clock.systemUTC(), ready.startReady());
    }

    @Bean
    TournamentSeasonBinding tournamentSeasonBinding(
            WorkflowRuntimeReady ready, MatchLifecycleService matches) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new TournamentSeasonBinding(em);
    }

    @Bean
    JpaRepositoryFactoryBean<RankSeasonJpaRepository, RankSeasonEntity, Long> workflowSeasons(
            EntityManagerFactory emf) {
        return repository(RankSeasonJpaRepository.class, emf);
    }

    @Bean
    JpaRepositoryFactoryBean<UserSeasonEnrollmentJpaRepository, UserSeasonEnrollmentEntity, Long>
            workflowEnrollments(EntityManagerFactory emf) {
        return repository(UserSeasonEnrollmentJpaRepository.class, emf);
    }

    @Bean
    JpaRepositoryFactoryBean<WorkflowRegistrationRepository, WorkflowRegistrationEntity, Long>
            workflowRegistrations(EntityManagerFactory emf) {
        return repository(WorkflowRegistrationRepository.class, emf);
    }

    private static <R extends org.springframework.data.repository.Repository<E, Long>, E>
            JpaRepositoryFactoryBean<R, E, Long> repository(
                    Class<R> type, EntityManagerFactory emf) {
        var factory = new JpaRepositoryFactoryBean<R, E, Long>(type);
        factory.setEntityManager(
                org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(
                        emf));
        factory.setTransactionManager("transactionManager");
        return factory;
    }
}
