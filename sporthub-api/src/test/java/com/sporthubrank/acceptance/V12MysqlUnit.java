package com.sporthubrank.acceptance;

import com.sporthub.config.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.DefaultTransactionStatus;

final class V12MysqlUnit implements AutoCloseable {
    final LocalContainerEntityManagerFactoryBean factory =
            new LocalContainerEntityManagerFactoryBean();
    final EntityManagerFactory emf;
    final EntityManager em;
    final Manager manager;
    final RegistrationWorkflowV2 registrations;
    final WorkflowRosterReader rosters;
    final MatchLifecycleService lifecycle;
    final TournamentUnrankedSchemaVerifier.Ready ready;
    final TournamentStartWriter starts;
    final SeasonWorkflowV2 seasons;
    final JpaTournamentFairPlayRecorder fairPlay;
    final JpaTournamentResultStore results;
    final JpaTeamMembershipWriter memberships;
    static final Clock CLOCK = Clock.systemUTC();

    static final class Manager extends JpaTransactionManager {
        final AtomicBoolean failBeforeCommit = new AtomicBoolean(),
                loseAcknowledgment = new AtomicBoolean();

        Manager(EntityManagerFactory emf, V12MysqlSupport.BoundDataSource ds) {
            super(emf);
            setDataSource(ds);
            setRollbackOnCommitFailure(true);
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (!status.isReadOnly() && failBeforeCommit.compareAndSet(true, false))
                throw new TransactionSystemException("V12_INJECTED_BEFORE_COMMIT");
            super.doCommit(status);
            if (!status.isReadOnly() && loseAcknowledgment.compareAndSet(true, false))
                throw new TransactionSystemException("V12_INJECTED_LOST_ACK_AFTER_REAL_COMMIT");
        }
    }

    V12MysqlUnit(V12MysqlSupport.BoundDataSource ds) {
        ds.target.check();
        V12MysqlSupport.require(
                ds.identity == V12MysqlSupport.Identity.RUNTIME, "V12_RUNTIME_UNIT_ONLY");
        var types =
                SeasonRegistrationCandidate.managedTypes(
                        new PersistenceManagedTypesScanner(new DefaultResourceLoader())
                                .scan("com.sporthub.entity"));
        factory.setManagedTypes(types);
        factory.setPersistenceUnitName("v12-disposable-existing-unit");
        factory.setDataSource(ds);
        var vendor = new HibernateJpaVendorAdapter();
        vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
        vendor.setGenerateDdl(false);
        factory.setJpaVendorAdapter(vendor);
        factory.setJpaPropertyMap(
                Map.of(
                        "hibernate.hbm2ddl.auto",
                        "validate",
                        "hibernate.jdbc.time_zone",
                        "UTC",
                        "hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            emf = Objects.requireNonNull(factory.getObject());
            em = SharedEntityManagerCreator.createSharedEntityManager(emf);
            manager = new Manager(emf, ds);
            ready =
                    TournamentUnrankedSchemaVerifier.verifyUnit(
                            V12MysqlSupport.approvals(ds), em, manager, ds);
            var transactions = new WorkflowTransaction(em, manager, ready::recheck);
            registrations = new RegistrationWorkflowV2(em, transactions, CLOCK);
            rosters = new WorkflowRosterReader(em, registrations);
            var beans = new DefaultListableBeanFactory();
            beans.registerSingleton("originalFrozenRoster", rosters);
            var repo = new JpaRepositoryFactory(em);
            var sport = repo.getRepository(SportRepository.class);
            var users = repo.getRepository(UserRepository.class);
            var ranks = repo.getRepository(UserSportRankRepository.class);
            var gateway = new JdbcTournamentRosterGateway(new JdbcTemplate(ds));
            ReflectionTestUtils.setField(
                    gateway, "verifiedReaders", beans.getBeanProvider(WorkflowRosterReader.class));
            var historyTarget =
                    new MatchHistoryService(
                            repo.getRepository(MatchParticipantRepository.class), users);
            var proxy = new ProxyFactory(historyTarget);
            proxy.setProxyTargetClass(true);
            proxy.addAdvice(
                    new TransactionInterceptor(
                            manager, new AnnotationTransactionAttributeSource()));
            lifecycle =
                    new MatchLifecycleService(
                            repo.getRepository(MatchRepository.class),
                            users,
                            new RankService(ranks, users, sport, em),
                            new EloService(),
                            (MatchHistoryService) proxy.getProxy(),
                            gateway,
                            em,
                            beans.getBeanProvider(MatchSchedulePolicy.class));
            ReflectionTestUtils.setField(lifecycle, "transactionManager", manager);
            var coordinator =
                    new JpaMatchSeasonCoordinator(
                            JpaSportTransactionRunner.forWorkflowMatches(
                                    em,
                                    manager,
                                    sport,
                                    repo.getRepository(RankSeasonJpaRepository.class),
                                    users,
                                    ranks),
                            em,
                            CLOCK,
                            rosters,
                            ready);
            lifecycle.configureSeasonCoordinator(coordinator);
            seasons =
                    new SeasonWorkflowV2(
                            em, transactions, new JpaSeasonMatchEvidence(em, coordinator), CLOCK);
            starts = new TournamentStartWriter(em, manager, registrations, ready, CLOCK);
            fairPlay = new JpaTournamentFairPlayRecorder(em, lifecycle, rosters, ready);
            results =
                    new JpaTournamentResultStore(
                            em,
                            lifecycle,
                            rosters,
                            ready,
                            new JpaTournamentFairPlaySource(em, lifecycle, rosters, ready));
            memberships =
                    new JpaTeamMembershipWriter(
                            new JpaTeamMembershipTransaction(em, manager, sport), em, CLOCK);
        } catch (RuntimeException | Error error) {
            factory.destroy();
            throw error;
        }
    }

    @Override
    public void close() {
        factory.destroy();
    }
}
