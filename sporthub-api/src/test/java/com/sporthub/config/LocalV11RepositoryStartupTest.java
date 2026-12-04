package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.repository.*;
import com.sporthub.security.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import com.sporthubrank.workflow.*;
import jakarta.persistence.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.test.util.ReflectionTestUtils;

class LocalV11RepositoryStartupTest {
    @Configuration(proxyBeanMethods = false)
    @AutoConfigurationPackage(basePackages = "com.sporthub")
    @EnableTransactionManagement
    static class ExistingPersistence {
        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(
                DataSource ds, ObjectProvider<PersistenceManagedTypes> types) {
            var bean = new LocalContainerEntityManagerFactoryBean();
            bean.setPersistenceUnitName("existing-offline-unit");
            bean.setDataSource(ds);
            bean.setManagedTypes(
                    types.getIfAvailable(
                            () ->
                                    new PersistenceManagedTypesScanner(
                                                    new org.springframework.core.io
                                                            .DefaultResourceLoader())
                                            .scan("com.sporthub.entity")));
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setGenerateDdl(false);
            vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
            bean.setJpaVendorAdapter(vendor);
            bean.setJpaPropertyMap(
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
            return bean;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory emf, DataSource ds) {
            var manager = new JpaTransactionManager(emf);
            manager.setDataSource(ds);
            return manager;
        }

        @Bean("existingEntityManager")
        EntityManager existingEntityManager(EntityManagerFactory emf) {
            return SharedEntityManagerCreator.createSharedEntityManager(emf);
        }

        @Bean
        MatchLifecycleService matches(
                MatchRepository matches,
                UserRepository users,
                @Qualifier("existingEntityManager") EntityManager em,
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

    ApplicationContextRunner context(WorkflowV2ConfigurationTest.ForbiddenDataSource ds) {
        return new ApplicationContextRunner()
                .withAllowBeanDefinitionOverriding(false)
                .withConfiguration(AutoConfigurations.of(JpaRepositoriesAutoConfiguration.class))
                .withUserConfiguration(
                        ExistingPersistence.class,
                        LocalV11WorkflowConfiguration.class,
                        TeamMembershipConfiguration.class,
                        CustomUserDetailsService.class,
                        JwtAuthenticationFilter.class,
                        JwtService.class)
                .withBean(DataSource.class, () -> ds)
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "jwt.secret=synthetic-only-unused-in-this-context-test",
                        "jwt.expiration=60000");
    }

    void assertBaseAndSecurity(
            org.springframework.boot.test.context.assertj.AssertableApplicationContext c)
            throws Exception {
        assertNull(c.getStartupFailure(), () -> String.valueOf(c.getStartupFailure()));
        var resources =
                new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                        .getResources("classpath*:com/sporthub/repository/*Repository.class");
        int count = 0;
        for (var resource : resources) {
            var type =
                    Class.forName(
                            "com.sporthub.repository."
                                    + resource.getFilename().replace(".class", ""));
            if (type.isInterface()
                    && org.springframework.data.repository.Repository.class.isAssignableFrom(
                            type)) {
                assertEquals(1, c.getBeansOfType(type).size(), type.getName());
                count++;
            }
        }
        assertTrue(count >= 24);
        assertEquals(1, c.getBeansOfType(UserRepository.class).size());
        assertEquals(1, c.getBeansOfType(TeamRepository.class).size());
        var userDetails = c.getBean(CustomUserDetailsService.class);
        var filter = c.getBean(JwtAuthenticationFilter.class);
        assertSame(
                c.getBean(UserRepository.class),
                ReflectionTestUtils.getField(userDetails, "userRepository"));
        assertSame(userDetails, ReflectionTestUtils.getField(filter, "userDetailsService"));
        assertSame(c.getBean(JwtService.class), ReflectionTestUtils.getField(filter, "jwtService"));
        assertEquals(1, c.getBeansOfType(EntityManagerFactory.class).size());
        assertEquals(1, c.getBeansOfType(DataSource.class).size());
        assertEquals(1, c.getBeansOfType(PlatformTransactionManager.class).size());
        var manager = c.getBean(JpaTransactionManager.class);
        assertSame(c.getBean(EntityManagerFactory.class), manager.getEntityManagerFactory());
        assertSame(c.getBean(DataSource.class), manager.getDataSource());
    }

    @Test
    void localWorkflowRetainsAllBaseRepositoriesAndResolvesActualJwtDependencies() {
        var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
        try (var workflow = mockStatic(WorkflowRuntimeReady.class, CALLS_REAL_METHODS);
                var membership =
                        mockStatic(TeamMembershipRuntimePrerequisites.class, CALLS_REAL_METHODS)) {
            var ready = mock(WorkflowRuntimeReady.class);
            workflow.when(() -> WorkflowRuntimeReady.verifyLocalV11(any(), any(), any(), any()))
                    .thenAnswer(
                            i -> {
                                WorkflowSchemaVerifier.unit(
                                        i.getArgument(1), i.getArgument(2), i.getArgument(3));
                                return ready;
                            });
            membership
                    .when(() -> TeamMembershipRuntimePrerequisites.verifyDatabase(any(), any()))
                    .thenAnswer(i -> null);
            context(ds)
                    .withPropertyValues(new LocalV11WorkflowConfigurationTest().properties())
                    .run(
                            c -> {
                                assertBaseAndSecurity(c);
                                for (var type :
                                        List.of(
                                                RankSeasonJpaRepository.class,
                                                UserSeasonEnrollmentJpaRepository.class,
                                                WorkflowRegistrationRepository.class,
                                                WorkflowOfficialEntryRepository.class))
                                    assertEquals(1, c.getBeansOfType(type).size(), type.getName());
                                assertEquals(
                                        1, c.getBeansOfType(WorkflowRuntimeReady.class).size());
                                assertNotNull(c.getBean(SeasonWorkflowV2.class));
                                assertNotNull(c.getBean(RegistrationWorkflowV2.class));
                                var emf = c.getBean(EntityManagerFactory.class);
                                var matches = c.getBean(MatchLifecycleService.class);
                                var em = matches.seasonPersistenceContext();
                                assertSame(emf, em.getEntityManagerFactory());
                                for (var type : SeasonRegistrationCandidate.additionalTypes())
                                    assertNotNull(em.getMetamodel().entity(type));
                                try (var actual = emf.createEntityManager()) {
                                    org.springframework.transaction.support
                                            .TransactionSynchronizationManager.bindResource(
                                            emf, new EntityManagerHolder(actual));
                                    try {
                                        for (var type :
                                                List.of(
                                                        UserRepository.class,
                                                        TeamRepository.class,
                                                        RankSeasonJpaRepository.class,
                                                        WorkflowRegistrationRepository.class)) {
                                            var target =
                                                    org.springframework.test.util.AopTestUtils
                                                            .getUltimateTargetObject(
                                                                    c.getBean(type));
                                            var repoEm =
                                                    (EntityManager)
                                                            ReflectionTestUtils.getField(
                                                                    target, "entityManager");
                                            assertSame(emf, repoEm.getEntityManagerFactory());
                                            assertSame(
                                                    actual,
                                                    ((EntityManagerProxy) repoEm)
                                                            .getTargetEntityManager());
                                        }
                                        assertSame(
                                                actual,
                                                ((EntityManagerProxy) em).getTargetEntityManager());
                                        assertSame(
                                                actual,
                                                ((EntityManagerProxy)
                                                                c.getBean(
                                                                        "membershipEntityManager"))
                                                        .getTargetEntityManager());
                                    } finally {
                                        org.springframework.transaction.support
                                                .TransactionSynchronizationManager.unbindResource(
                                                emf);
                                    }
                                }
                                assertTrue(c.getBeansOfType(TournamentStartWriter.class).isEmpty());
                                assertTrue(
                                        c.getBeansOfType(TournamentResultV2Access.class).isEmpty());
                                assertTrue(
                                        c.getBeansOfType(JpaTournamentResultStore.class).isEmpty());
                                assertTrue(
                                        c.getBeansOfType(JpaTournamentMatchLifecycle.class)
                                                .isEmpty());
                                assertTrue(c.getBeansOfType(MatchSchedulePolicy.class).isEmpty());

                                var outcomes =
                                        ConditionEvaluationReport.get(c.getBeanFactory())
                                                .getConditionAndOutcomesBySource()
                                                .get(
                                                        JpaRepositoriesAutoConfiguration.class
                                                                .getName());
                                assertNotNull(outcomes);
                                assertFalse(outcomes.isFullMatch());
                            });
        }
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void defaultOffUsesBootBaseScanningWithoutEnablingWorkflow() {
        var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
        context(ds)
                .run(
                        c -> {
                            assertBaseAndSecurity(c);
                            assertTrue(c.getBeansOfType(WorkflowRuntimeReady.class).isEmpty());
                            assertTrue(c.getBeansOfType(RegistrationWorkflowV2.class).isEmpty());
                            assertTrue(c.getBeansOfType(RankSeasonJpaRepository.class).isEmpty());
                            var outcomes =
                                    ConditionEvaluationReport.get(c.getBeanFactory())
                                            .getConditionAndOutcomesBySource()
                                            .get(JpaRepositoriesAutoConfiguration.class.getName());
                            assertNotNull(outcomes);
                            assertTrue(outcomes.isFullMatch());
                        });
        assertEquals(0, ds.attempts.get());
    }
}
