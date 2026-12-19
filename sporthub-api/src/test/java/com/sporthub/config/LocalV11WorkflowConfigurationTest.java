package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.controller.SeasonRegistrationV2Controller;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

class LocalV11WorkflowConfigurationTest {
    static MockEnvironment env() {
        return DevelopmentAutoMigrationTest.env()
                .withProperty(
                        "spring.datasource.url",
                        DevelopmentAutoMigrationTest.URL.replace(
                                DevelopmentAutoMigrationTest.SCHEMA,
                                LocalDevelopmentV11Upgrade.SCHEMA))
                .withProperty(LocalV11WorkflowConfiguration.ENABLED, "true")
                .withProperty("sporthub.team.membership.enabled", "true");
    }

    String[] properties() {
        return new String[] {
            "spring.profiles.active=dev",
            "DB_AUTO_MIGRATE_V11=true",
            "spring.datasource.url=" + env().getProperty("spring.datasource.url"),
            "spring.datasource.username=offline_fixture",
            "spring.datasource.password=synthetic_fixture",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.flyway.enabled=true",
            "spring.sql.init.mode=never",
            LocalV11WorkflowConfiguration.ENABLED + "=true",
            "sporthub.team.membership.enabled=true",
            "sporthub.team.membership.rollout-approved=true",
            "sporthub.team.membership.approved-migration-sha256="
                    + MembershipMigrationManifest.SHA256
        };
    }

    ApplicationContextRunner context(WorkflowV2ConfigurationTest.ForbiddenDataSource ds) {
        return new ApplicationContextRunner()
                .withAllowBeanDefinitionOverriding(false)
                .withConfiguration(
                        org.springframework.boot.autoconfigure.AutoConfigurations.of(
                                org.springframework.boot.autoconfigure.data.jpa
                                        .JpaRepositoriesAutoConfiguration.class))
                .withUserConfiguration(
                        LocalV11WorkflowConfiguration.class,
                        TeamMembershipConfiguration.class,
                        LocalV11RepositoryStartupTest.ExistingPersistence.class,
                        SeasonRegistrationV2Controller.class)
                .withBean(DataSource.class, () -> ds);
    }

    @Test
    void exactOptInAcceptsOnlyApprovedAutoV11TargetAndMembership() {
        assertDoesNotThrow(() -> LocalV11WorkflowConfiguration.approval(env()));
        for (var e :
                List.of(
                        env().withProperty("DB_AUTO_MIGRATE_V11", "false"),
                        env().withProperty("sporthub.team.membership.enabled", "false"),
                        env().withProperty(
                                        "spring.datasource.url", DevelopmentAutoMigrationTest.URL),
                        env().withProperty("sporthub.tournament.results.enabled", "true"),
                        env().withProperty("sporthub.workflow.v2.enabled", "true"),
                        env().withProperty(LocalV11WorkflowConfiguration.ENABLED, "false")))
            assertThrows(
                    IllegalStateException.class, () -> LocalV11WorkflowConfiguration.approval(e));
        var prod = env();
        prod.setActiveProfiles("prod");
        assertThrows(
                IllegalStateException.class, () -> LocalV11WorkflowConfiguration.approval(prod));
    }

    @Test
    void defaultOffPublishesNoWorkflowOrResultCapabilities() {
        var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
        context(ds)
                .withPropertyValues("spring.profiles.active=dev")
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.getBeansOfType(WorkflowRuntimeReady.class).isEmpty());
                            assertTrue(c.getBeansOfType(RegistrationWorkflowV2.class).isEmpty());
                            assertTrue(c.getBeansOfType(SeasonWorkflowV2.class).isEmpty());
                        });
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void failedCompleteV11VerificationCannotPublishRegistrationWriters() {
        var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
        try (var verified = mockStatic(WorkflowRuntimeReady.class, CALLS_REAL_METHODS);
                var membership =
                        mockStatic(TeamMembershipRuntimePrerequisites.class, CALLS_REAL_METHODS)) {
            membership
                    .when(() -> TeamMembershipRuntimePrerequisites.verifyDatabase(any(), any()))
                    .thenAnswer(i -> null);
            verified.when(() -> WorkflowRuntimeReady.verifyLocalV11(any(), any(), any(), any()))
                    .thenThrow(new IllegalStateException("COMPLETE_V11_REJECTED"));
            context(ds)
                    .withPropertyValues(properties())
                    .run(c -> assertNotNull(c.getStartupFailure()));
        }
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void verifiedCompositionUsesExistingUnitAndKeepsMatchAndResultWritesDisabled() {
        var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
        try (var verified = mockStatic(WorkflowRuntimeReady.class, CALLS_REAL_METHODS);
                var membership =
                        mockStatic(TeamMembershipRuntimePrerequisites.class, CALLS_REAL_METHODS)) {
            membership
                    .when(() -> TeamMembershipRuntimePrerequisites.verifyDatabase(any(), any()))
                    .thenAnswer(i -> null);
            var ready = mock(WorkflowRuntimeReady.class);
            verified.when(() -> WorkflowRuntimeReady.verifyLocalV11(any(), any(), any(), any()))
                    .thenAnswer(
                            i -> {
                                WorkflowSchemaVerifier.unit(
                                        i.getArgument(1), i.getArgument(2), i.getArgument(3));
                                return ready;
                            });
            context(ds)
                    .withPropertyValues(properties())
                    .run(
                            c -> {
                                assertNull(
                                        c.getStartupFailure(),
                                        () -> String.valueOf(c.getStartupFailure()));
                                assertEquals(
                                        1, c.getBeansOfType(EntityManagerFactory.class).size());
                                assertEquals(
                                        1,
                                        c.getBeansOfType(PlatformTransactionManager.class).size());
                                assertEquals(1, c.getBeansOfType(DataSource.class).size());
                                assertEquals(
                                        1,
                                        c.getBeansOfType(
                                                        org.springframework.orm.jpa.persistenceunit
                                                                .PersistenceManagedTypes.class)
                                                .size());
                                var matches = c.getBean(MatchLifecycleService.class);
                                var em = matches.seasonPersistenceContext();
                                var manager = c.getBean(JpaTransactionManager.class);
                                assertSame(
                                        em.getEntityManagerFactory(),
                                        manager.getEntityManagerFactory());
                                assertSame(ds, manager.getDataSource());
                                var membershipEm =
                                        (EntityManager) c.getBean("membershipEntityManager");
                                assertSame(
                                        em.getEntityManagerFactory(),
                                        membershipEm.getEntityManagerFactory());
                                try (var actual =
                                        em.getEntityManagerFactory().createEntityManager()) {
                                    org.springframework.transaction.support
                                            .TransactionSynchronizationManager.bindResource(
                                            em.getEntityManagerFactory(),
                                            new org.springframework.orm.jpa.EntityManagerHolder(
                                                    actual));
                                    try {
                                        assertSame(
                                                actual,
                                                ((org.springframework.orm.jpa.EntityManagerProxy)
                                                                em)
                                                        .getTargetEntityManager());
                                        assertSame(
                                                actual,
                                                ((org.springframework.orm.jpa.EntityManagerProxy)
                                                                membershipEm)
                                                        .getTargetEntityManager());
                                    } finally {
                                        org.springframework.transaction.support
                                                .TransactionSynchronizationManager.unbindResource(
                                                em.getEntityManagerFactory());
                                    }
                                }
                                for (var type : SeasonRegistrationCandidate.additionalTypes())
                                    assertNotNull(em.getMetamodel().entity(type));
                                for (var type :
                                        List.of(
                                                WorkflowTransaction.class,
                                                RegistrationWorkflowV2.class,
                                                SeasonWorkflowV2.class,
                                                TournamentSeasonBinding.class,
                                                JpaMatchSeasonCoordinator.class))
                                    assertSame(
                                            em,
                                            ReflectionTestUtils.getField(c.getBean(type), "em"));
                                assertNotNull(c.getBean(JpaTeamMembershipWriter.class));
                                assertNotNull(
                                        c.getBean(com.sporthub.repository.UserRepository.class));
                                assertNotNull(
                                        c.getBean(
                                                com.sporthub.repository.UserSportRankRepository
                                                        .class));
                                assertTrue(
                                        c.getBeansOfType(AccountSeasonEnrollment.class).isEmpty());
                                assertTrue(c.getBeansOfType(TournamentStartWriter.class).isEmpty());
                                assertTrue(
                                        c.getBeansOfType(TournamentResultV2Access.class).isEmpty());
                                assertTrue(
                                        c.getBeansOfType(JpaTournamentResultStore.class).isEmpty());
                                var coordinator = c.getBean(JpaMatchSeasonCoordinator.class);
                                assertTrue(matches.usesSeasonCoordinator(coordinator, em));
                                assertEquals(
                                        "LOCAL_SEASON_REGISTRATION_ONLY_MATCH_WRITES_DISABLED",
                                        assertThrows(
                                                        ConflictException.class,
                                                        () -> matches.start(1L))
                                                .getMessage());
                                assertThrows(
                                        ConflictException.class,
                                        () ->
                                                matches.complete(
                                                        1L,
                                                        new MatchResultRequest(
                                                                1, 0, List.of(7L), List.of(8L)),
                                                        "fixture"));
                                verify(ready, atLeastOnce()).requireUnit(em);
                            });
        }
        assertEquals(0, ds.attempts.get());
    }

    @Test
    void localReadinessCallsFullV11VerificationRatherThanNineOrTenVerifier() {
        var e = env();
        var em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        var ds = mock(DataSource.class);
        var manager = mock(JpaTransactionManager.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.getMetamodel()).thenReturn(mock(jakarta.persistence.metamodel.Metamodel.class));
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(ds);
        var target =
                new TournamentResultSchemaVerifier.Target(
                        LocalDevelopmentV11Upgrade.SCHEMA,
                        "root",
                        LocalV11WorkflowConfiguration.SERVER_UUID,
                        "8.0.46",
                        3306,
                        e.getProperty("spring.datasource.url"),
                        "root@localhost");
        try (var auto =
                        mockStatic(
                                DevelopmentAutoMigration.class,
                                i ->
                                        i.getMethod().getName().equals("identity")
                                                ? target
                                                : i.callRealMethod());
                var full =
                        mockStatic(
                                TournamentResultSchemaVerifier.class,
                                i ->
                                        i.getMethod().getName().equals("verifyLocalWorkflowUnit")
                                                ? null
                                                : i.callRealMethod());
                var old = mockStatic(WorkflowSchemaVerifier.class, CALLS_REAL_METHODS)) {
            var ready = WorkflowRuntimeReady.verifyLocalV11(e, em, manager, ds);
            assertEquals(11, ready.sources().size());
            assertNull(ready.startReady());
            full.verify(
                    () ->
                            TournamentResultSchemaVerifier.verifyLocalWorkflowUnit(
                                    e, em, manager, ds, target));
            old.verify(() -> WorkflowSchemaVerifier.verify(any(), any(), any(), any()), never());
            ready.recheckLocalV11Unit(e, em, manager, ds);
            full.verify(
                    () ->
                            TournamentResultSchemaVerifier.verifyLocalWorkflowUnit(
                                    e, em, manager, ds, target),
                    times(2));
            var otherManager = mock(JpaTransactionManager.class);
            when(otherManager.getEntityManagerFactory()).thenReturn(emf);
            when(otherManager.getDataSource()).thenReturn(ds);
            assertThrows(
                    IllegalStateException.class,
                    () -> ready.recheckLocalV11Unit(e, em, otherManager, ds));
            assertThrows(
                    IllegalStateException.class,
                    () -> ready.recheckLocalV11Unit(e, em, manager, mock(DataSource.class)));
            assertThrows(
                    IllegalStateException.class,
                    () -> ready.recheckLocalV11Unit(e, mock(EntityManager.class), manager, ds));
            full.verify(
                    () ->
                            TournamentResultSchemaVerifier.verifyLocalWorkflowUnit(
                                    any(), any(), any(), any(), any()),
                    times(2));
        }
        verifyNoInteractions(ds);
    }

    @Test
    void wrongActualServerCannotMintReadiness() {
        var em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        var ds = mock(DataSource.class);
        var manager = mock(JpaTransactionManager.class);
        var e = env();
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.getMetamodel()).thenReturn(mock(jakarta.persistence.metamodel.Metamodel.class));
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(ds);
        var wrong =
                new TournamentResultSchemaVerifier.Target(
                        LocalDevelopmentV11Upgrade.SCHEMA,
                        "root",
                        "00000000-0000-4000-8000-000000000001",
                        "8.0.46",
                        3306,
                        e.getProperty("spring.datasource.url"),
                        "root@localhost");
        try (var auto =
                mockStatic(
                        DevelopmentAutoMigration.class,
                        i ->
                                i.getMethod().getName().equals("identity")
                                        ? wrong
                                        : i.callRealMethod())) {
            assertThrows(
                    IllegalStateException.class,
                    () -> WorkflowRuntimeReady.verifyLocalV11(e, em, manager, ds));
        }
        verifyNoInteractions(ds);
    }
}
