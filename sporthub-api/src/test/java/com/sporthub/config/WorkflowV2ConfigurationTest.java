package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthub.controller.SeasonRegistrationV2Controller;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import com.sporthubrank.workflow.*;
import com.sporthubrank.workflowruntime.WorkflowV2Configuration;
import jakarta.persistence.*;
import java.sql.Connection;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;

class WorkflowV2ConfigurationTest {
    static class ForbiddenDataSource extends AbstractDataSource {
        final AtomicInteger attempts = new AtomicInteger();

        public Connection getConnection() {
            attempts.incrementAndGet();
            throw new AssertionError("JDBC_FORBIDDEN");
        }

        public Connection getConnection(String u, String p) {
            return getConnection();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    static class ExistingUnit {
        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(
                DataSource ds, ObjectProvider<PersistenceManagedTypes> types) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setPersistenceUnitName("existing-unit-offline");
            factory.setDataSource(ds);
            factory.setManagedTypes(
                    types.getIfAvailable(
                            () ->
                                    new PersistenceManagedTypesScanner(
                                                    new org.springframework.core.io
                                                            .DefaultResourceLoader())
                                            .scan("com.sporthub.entity")));
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setGenerateDdl(false);
            vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
            factory.setJpaVendorAdapter(vendor);
            factory.setJpaPropertyMap(
                    Map.of(
                            "hibernate.temp.use_jdbc_metadata_defaults",
                            false,
                            "hibernate.hbm2ddl.auto",
                            "none",
                            "jakarta.persistence.schema-generation.database.action",
                            "none",
                            "hibernate.jdbc.time_zone",
                            "UTC",
                            "hibernate.physical_naming_strategy",
                            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory emf, DataSource ds) {
            var manager = new JpaTransactionManager(emf);
            manager.setDataSource(ds);
            return manager;
        }

        @Bean
        EntityManager existingEntityManager(EntityManagerFactory emf) {
            return SharedEntityManagerCreator.createSharedEntityManager(emf);
        }

        @Bean
        MatchLifecycleService matches(
                MatchRepository matches,
                UserRepository users,
                @org.springframework.beans.factory.annotation.Qualifier("existingEntityManager")
                        EntityManager em,
                ObjectProvider<MatchSchedulePolicy> scheduling) {
            return new MatchLifecycleService(
                    matches,
                    users,
                    mock(RankService.class),
                    mock(EloService.class),
                    mock(MatchHistoryService.class),
                    mock(TournamentRosterGateway.class),
                    em,
                    scheduling);
        }
    }

    ApplicationContextRunner context(ForbiddenDataSource ds) {
        return new ApplicationContextRunner()
                .withUserConfiguration(
                        WorkflowV2Configuration.class,
                        ExistingUnit.class,
                        SeasonRegistrationV2Controller.class)
                .withBean(DataSource.class, () -> ds);
    }

    String[] approved() {
        return new String[] {
            "spring.profiles.active=dev",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.flyway.enabled=true",
            "spring.datasource.url=jdbc:mysql://localhost:3306/sporthub_dev_offline",
            "spring.datasource.username=offline_fixture",
            "spring.datasource.password=offline_fixture",
            "sporthub.workflow.v2.enabled=true",
            "sporthub.workflow.v2.rollout-approved=true",
            "sporthub.workflow.v2.approved-v8-sha256=" + SeasonRegistrationCandidate.V8_SHA,
            "sporthub.workflow.v2.approved-v9-sha256=" + SeasonRegistrationCandidate.V9_SHA,
            "sporthub.workflow.v2.candidate-directory=../docs/database/drafts/season-registration-v2"
        };
    }

    @Test
    void defaultOffHasNoReadinessOrWorkflowWritersOrNewRepositories() {
        var ds = new ForbiddenDataSource();
        context(ds)
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.getBeansOfType(WorkflowRuntimeReady.class).isEmpty());
                            assertTrue(c.getBeansOfType(SeasonWorkflowV2.class).isEmpty());
                            assertTrue(
                                    c.getBeansOfType(WorkflowRegistrationRepository.class)
                                            .isEmpty());
                            var auth =
                                    new UsernamePasswordAuthenticationToken(
                                            new CustomUserDetails(
                                                    7L,
                                                    "fixture",
                                                    "fixture@example.invalid",
                                                    "",
                                                    true,
                                                    List.of()),
                                            null,
                                            List.of());
                            assertFalse(
                                    c.getBean(SeasonRegistrationV2Controller.class)
                                            .capabilities(auth)
                                            .getBody()
                                            .available());
                            assertNotNull(c.getBean(UserRepository.class));
                        });
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void missingApprovalAndWrongPinFailBeforeAnyDatabaseAccess() {
        for (String override :
                List.of(
                        "sporthub.workflow.v2.rollout-approved=false",
                        "sporthub.workflow.v2.approved-v9-sha256=wrong")) {
            var ds = new ForbiddenDataSource();
            context(ds)
                    .withPropertyValues(approved())
                    .withPropertyValues(override)
                    .run(c -> assertNotNull(c.getStartupFailure()));
            assertEquals(0, ds.attempts.get());
        }
    }

    @Test
    void schemaVerificationFailureCannotPublishWriters() {
        var ds = new ForbiddenDataSource();
        try (var boundary = mockStatic(WorkflowRuntimeReady.class, CALLS_REAL_METHODS)) {
            boundary.when(() -> WorkflowRuntimeReady.verify(any(), any(), any(), any()))
                    .thenThrow(new IllegalStateException("UNVERIFIED_SCHEMA_FIXTURE"));
            context(ds)
                    .withPropertyValues(approved())
                    .run(c -> assertNotNull(c.getStartupFailure()));
            boundary.verify(() -> WorkflowRuntimeReady.verify(any(), any(), any(), same(ds)));
        }
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void mockAttestationComposesExactlyExistingInfrastructureAndAllRepositories() {
        var ds = new ForbiddenDataSource();
        try (var boundary = mockStatic(WorkflowRuntimeReady.class, CALLS_REAL_METHODS)) {
            var sources =
                    WorkflowRuntimeReady.sources(
                            Path.of("../docs/database/drafts/season-registration-v2"));
            var attestation = mock(WorkflowRuntimeReady.class);
            when(attestation.sources()).thenReturn(sources);
            boundary.when(() -> WorkflowRuntimeReady.verify(any(), any(), any(), any()))
                    .thenAnswer(
                            call -> {
                                EntityManager em = call.getArgument(1);
                                PlatformTransactionManager manager = call.getArgument(2);
                                DataSource supplied = call.getArgument(3);
                                assertSame(ds, supplied);
                                WorkflowSchemaVerifier.unit(em, manager, supplied);
                                return attestation;
                            });
            context(ds)
                    .withPropertyValues(approved())
                    .run(
                            c -> {
                                assertNull(
                                        c.getStartupFailure(),
                                        () -> String.valueOf(c.getStartupFailure()));
                                var emf = c.getBean(EntityManagerFactory.class);
                                var manager = c.getBean(JpaTransactionManager.class);
                                var em =
                                        c.getBean(MatchLifecycleService.class)
                                                .seasonPersistenceContext();
                                assertEquals(
                                        1, c.getBeansOfType(EntityManagerFactory.class).size());
                                assertEquals(1, c.getBeansOfType(DataSource.class).size());
                                assertEquals(
                                        1,
                                        c.getBeansOfType(PlatformTransactionManager.class).size());
                                assertSame(emf, em.getEntityManagerFactory());
                                assertSame(emf, manager.getEntityManagerFactory());
                                assertSame(ds, manager.getDataSource());
                                for (var type : SeasonRegistrationCandidate.additionalTypes())
                                    assertNotNull(em.getMetamodel().entity(type));
                                assertNotNull(c.getBean(RankSeasonJpaRepository.class));
                                assertNotNull(c.getBean(UserSeasonEnrollmentJpaRepository.class));
                                assertNotNull(c.getBean(WorkflowRegistrationRepository.class));
                                assertNotNull(c.getBean(WorkflowOfficialEntryRepository.class));
                                assertNotNull(c.getBean(WorkflowRosterReader.class));
                                assertNotNull(c.getBean(UserRepository.class));
                                assertNotNull(c.getBean(SportRepository.class));
                                assertNotNull(c.getBean(UserSportRankRepository.class));
                                for (var type :
                                        List.of(
                                                WorkflowTransaction.class,
                                                SeasonWorkflowV2.class,
                                                RegistrationWorkflowV2.class,
                                                AccountSeasonEnrollment.class,
                                                TournamentSeasonBinding.class,
                                                JpaSeasonMatchEvidence.class,
                                                JpaSportTransactionRunner.class,
                                                JpaMatchSeasonCoordinator.class))
                                    assertSame(
                                            em,
                                            ReflectionTestUtils.getField(c.getBean(type), "em"));
                                assertSame(
                                        manager,
                                        ReflectionTestUtils.getField(
                                                ReflectionTestUtils.getField(
                                                        c.getBean(WorkflowTransaction.class), "tx"),
                                                "transactionManager"));
                                try (var actual = emf.createEntityManager()) {
                                    org.springframework.transaction.support
                                            .TransactionSynchronizationManager.bindResource(
                                            emf, new EntityManagerHolder(actual));
                                    try {
                                        for (var type :
                                                List.of(
                                                        UserRepository.class,
                                                        RankSeasonJpaRepository.class,
                                                        UserSeasonEnrollmentJpaRepository.class,
                                                        WorkflowRegistrationRepository.class,
                                                        WorkflowOfficialEntryRepository.class)) {
                                            Object target =
                                                    org.springframework.test.util.AopTestUtils
                                                            .getUltimateTargetObject(
                                                                    c.getBean(type));
                                            var repoEm =
                                                    (EntityManager)
                                                            ReflectionTestUtils.getField(
                                                                    target, "entityManager");
                                            assertNotNull(repoEm);
                                            assertSame(emf, repoEm.getEntityManagerFactory());
                                            assertSame(
                                                    actual,
                                                    ((org.springframework.orm.jpa
                                                                            .EntityManagerProxy)
                                                                    repoEm)
                                                            .getTargetEntityManager());
                                            assertSame(
                                                    actual,
                                                    ((org.springframework.orm.jpa
                                                                            .EntityManagerProxy)
                                                                    em)
                                                            .getTargetEntityManager());
                                        }

                                        var alias =
                                                SharedEntityManagerCreator
                                                        .createSharedEntityManager(emf);
                                        assertSame(
                                                actual,
                                                ((org.springframework.orm.jpa.EntityManagerProxy)
                                                                alias)
                                                        .getTargetEntityManager());
                                        assertNotSame(
                                                em.unwrap(org.hibernate.Session.class),
                                                alias.unwrap(org.hibernate.Session.class));
                                    } finally {
                                        org.springframework.transaction.support
                                                .TransactionSynchronizationManager.unbindResource(
                                                emf);
                                    }
                                }
                                try {
                                    for (var resource :
                                            new org.springframework.core.io.support
                                                            .PathMatchingResourcePatternResolver()
                                                    .getResources(
                                                            "classpath*:com/sporthub/repository/*Repository.class")) {
                                        var type =
                                                Class.forName(
                                                        "com.sporthub.repository."
                                                                + resource.getFilename()
                                                                        .replace(".class", ""));
                                        if (type.isInterface()
                                                && org.springframework.data.repository.Repository
                                                        .class
                                                        .isAssignableFrom(type))
                                            assertEquals(
                                                    1,
                                                    c.getBeansOfType(type).size(),
                                                    type.getName());
                                    }
                                } catch (Exception failure) {
                                    throw new AssertionError(failure);
                                }
                                var coordinator = c.getBean(JpaMatchSeasonCoordinator.class);
                                assertEquals(
                                        1,
                                        c.getBeansOfType(JpaMatchSeasonCoordinator.class).size());
                                assertTrue(
                                        c.getBean(MatchLifecycleService.class)
                                                .usesSeasonCoordinator(coordinator, em));
                                assertSame(
                                        manager,
                                        c.getBean(MatchLifecycleService.class)
                                                .seasonTransactionManager());
                                assertSame(
                                        manager,
                                        ReflectionTestUtils.getField(
                                                ReflectionTestUtils.getField(
                                                        c.getBean(JpaSportTransactionRunner.class),
                                                        "transaction"),
                                                "transactionManager"));
                                assertSame(
                                        coordinator,
                                        ReflectionTestUtils.getField(
                                                c.getBean(JpaSeasonMatchEvidence.class),
                                                "coordinator"));
                                assertSame(
                                        c.getBean(WorkflowRosterReader.class),
                                        ReflectionTestUtils.getField(
                                                coordinator, "workflowRosters"));
                                assertTrue(
                                        c.getBeansOfType(JpaSeasonLifecycleWriter.class).isEmpty());
                                assertEquals(0, ds.attempts.get());
                            });
        }
        assertEquals(0, ds.attempts.get());
    }
}
