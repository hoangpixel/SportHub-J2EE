package com.sporthub.config;

import com.sporthub.service.MatchLifecycleService;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.*;
import com.sporthubrank.workflow.*;
import jakarta.persistence.*;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@Profile({"dev", "runtime"})
@ConditionalOnProperty(name = LocalV11WorkflowConfiguration.ENABLED, havingValue = "true")
@EnableJpaRepositories(basePackageClasses = UserRepository.class)
public class LocalV11WorkflowConfiguration {
    public static final String ENABLED = "sporthub.workflow.v2.local-v11-enabled";
    static final String SERVER_UUID = "24841f12-98af-11f1-b17e-047c16aa0506";

    static boolean enabled(Environment env) {
        return env.getProperty(
                ENABLED,
                Boolean.class,
                env.getProperty("LOCAL_V11_WORKFLOW_ENABLED", Boolean.class, false));
    }

    static void approval(Environment env) {
        if (CloudRuntime.active(env)) {
            CloudRuntime.configured(env);
            return;
        }
        if (DevelopmentV13Bootstrap.runtime(env)) {
            DevelopmentV13Bootstrap.configured(env);
            return;
        }
        if (LocalV12Application.enabled(env)) {
            LocalV12Application.configured(env);
            return;
        }
        if (!enabled(env)
                || !DevelopmentAutoMigration.enabled(env)
                || !env.getProperty("sporthub.team.membership.enabled", Boolean.class, false))
            throw new IllegalStateException("LOCAL_V11_WORKFLOW_OPT_IN_AND_MEMBERSHIP_REQUIRED");
        var target = DevelopmentAutoMigration.configured(env);
        if (!LocalDevelopmentV11Upgrade.SCHEMA.equals(target.schema()) || target.port() != 3306)
            throw new IllegalStateException("LOCAL_V11_WORKFLOW_TARGET_REJECTED");
    }

    @Bean
    static BeanFactoryPostProcessor localWorkflowApproval(Environment env) {
        return factory -> approval(env);
    }

    @Bean
    @Conditional(LocalV12AccountCondition.class)
    AccountSeasonEnrollment localV12AccountEnrollment(
            Environment env, WorkflowRuntimeReady ready, MatchLifecycleService matches) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        var eleven = RuntimeMigrationSelection.sources();
        var twelve =
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT);
        var nine = new java.util.LinkedHashMap<>(eleven);
        nine.remove(TournamentResultSchemaVerifier.SCRIPT);
        nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        return AccountSeasonEnrollment.verifiedForward(
                em,
                nine,
                Clock.systemUTC(),
                facts -> verifyAccountHistory(env, eleven, twelve, facts));
    }

    static void verifyAccountHistory(
            Environment env,
            java.util.Map<String, byte[]> eleven,
            byte[] twelve,
            java.util.List<SeasonRegistrationCandidate.Applied> facts) {
        if (CloudRuntime.active(env)) {
            CloudRuntime.verifyHistory(facts);
            return;
        }
        if (DevelopmentV13Bootstrap.venue(env)) {
            if (BatchSchemaVerifier.enabled(env)) {
                if (facts.size() >= 24)
                    RecurringBookingRequestMigration.history(eleven, twelve, facts);
                else VenueBatchMigration.history(eleven, twelve, facts);
            } else VenueMigration.history(eleven, twelve, facts);
        } else if (BatchSchemaVerifier.enabled(env)) {
            WorkflowSchemaModel.require(DevelopmentV13Bootstrap.runtime(env));
            BatchSchemaVerifier.history(eleven, twelve, facts);
        } else if (DevelopmentV13Bootstrap.runtime(env))
            SeasonTimeSchemaVerifier.history(eleven, twelve, facts);
        else if (RankTerminalSchemaVerifier.enabled(env))
            RankTerminalSchemaVerifier.history(eleven, twelve, facts);
        else TournamentUnrankedSchemaVerifier.history(eleven, twelve, facts);
    }

    static final class LocalV12AccountCondition implements Condition {
        public boolean matches(
                ConditionContext context,
                org.springframework.core.type.AnnotatedTypeMetadata metadata) {
            return CloudRuntime.team(context.getEnvironment())
                    || LocalV12Application.enabled(context.getEnvironment());
        }
    }

    @Bean
    WorkflowRuntimeReady localWorkflowReady(
            Environment env,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            DataSource ds) {
        return WorkflowRuntimeReady.verifyLocalV11(
                env, matches.seasonPersistenceContext(), manager, ds);
    }

    @Bean
    WorkflowTransaction localWorkflowTransaction(
            Environment env,
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            DataSource ds) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new WorkflowTransaction(
                em,
                (JpaTransactionManager) manager,
                () -> ready.recheckLocalV11Unit(env, em, manager, ds));
    }

    @Bean
    RegistrationWorkflowV2 localRegistrations(
            WorkflowRuntimeReady ready, MatchLifecycleService matches, WorkflowTransaction tx) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new RegistrationWorkflowV2(em, tx, Clock.systemUTC());
    }

    @Bean
    WorkflowRosterReader localWorkflowRosters(
            RegistrationWorkflowV2 registrations, MatchLifecycleService matches) {
        return new WorkflowRosterReader(matches.seasonPersistenceContext(), registrations);
    }

    @Bean
    JpaMatchSeasonCoordinator localSeasonEvidenceCoordinator(
            Environment environment,
            DataSource datasource,
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            WorkflowRosterReader rosters,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        var runner =
                JpaSportTransactionRunner.forWorkflowMatches(
                        em, (JpaTransactionManager) manager, sports, seasons, users, ranks);
        var coordinator =
                (CloudRuntime.team(environment) || RankDemoMode.enabled(environment))
                                && environment.getProperty(
                                        "sporthub.development.rank-demo-matches",
                                        Boolean.class,
                                        false)
                        ? new JpaMatchSeasonCoordinator(
                                runner,
                                em,
                                Clock.systemUTC(),
                                rosters,
                                TournamentUnrankedSchemaVerifier.verifyUnit(
                                        environment,
                                        em,
                                        (JpaTransactionManager) manager,
                                        datasource))
                        : JpaMatchSeasonCoordinator.forSeasonEvidenceOnly(
                                runner, em, Clock.systemUTC(), rosters);
        matches.configureSeasonCoordinator(coordinator);
        return coordinator;
    }

    @Bean
    SeasonWorkflowV2 localSeasons(
            WorkflowRuntimeReady ready,
            MatchLifecycleService matches,
            WorkflowTransaction tx,
            JpaMatchSeasonCoordinator coordinator) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new SeasonWorkflowV2(
                em, tx, new JpaSeasonMatchEvidence(em, coordinator), Clock.systemUTC());
    }

    @Bean
    TournamentSeasonBinding localTournamentBinding(
            WorkflowRuntimeReady ready, MatchLifecycleService matches) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new TournamentSeasonBinding(em);
    }

    @Bean
    JpaRepositoryFactoryBean<RankSeasonJpaRepository, RankSeasonEntity, Long>
            localSeasonsRepository(EntityManagerFactory emf) {
        return repository(RankSeasonJpaRepository.class, emf);
    }

    @Bean
    JpaRepositoryFactoryBean<UserSeasonEnrollmentJpaRepository, UserSeasonEnrollmentEntity, Long>
            localEnrollmentsRepository(EntityManagerFactory emf) {
        return repository(UserSeasonEnrollmentJpaRepository.class, emf);
    }

    @Bean
    JpaRepositoryFactoryBean<WorkflowRegistrationRepository, WorkflowRegistrationEntity, Long>
            localRegistrationRepository(EntityManagerFactory emf) {
        return repository(WorkflowRegistrationRepository.class, emf);
    }

    @Bean
    JpaRepositoryFactoryBean<WorkflowOfficialEntryRepository, WorkflowOfficialEntryEntity, Long>
            localOfficialRepository(EntityManagerFactory emf) {
        return repository(WorkflowOfficialEntryRepository.class, emf);
    }

    private static <R extends org.springframework.data.repository.Repository<E, Long>, E>
            JpaRepositoryFactoryBean<R, E, Long> repository(
                    Class<R> type, EntityManagerFactory emf) {
        var bean = new JpaRepositoryFactoryBean<R, E, Long>(type);
        bean.setEntityManager(SharedEntityManagerCreator.createSharedEntityManager(emf));
        bean.setTransactionManager("transactionManager");
        return bean;
    }
}
