package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

class LocalV11TournamentStartTest {
    final LocalV11WorkflowConfigurationTest fixture = new LocalV11WorkflowConfigurationTest();

    @Test
    void actualLocalCompositionOnOffKeepsOneUnitAndExistingRepositories() {
        for (boolean enabled : List.of(false, true)) {
            var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
            try (var membership =
                            mockStatic(
                                    TeamMembershipRuntimePrerequisites.class, CALLS_REAL_METHODS);
                    var auto =
                            mockStatic(
                                    DevelopmentAutoMigration.class,
                                    i ->
                                            i.getMethod().getName().equals("identity")
                                                    ? target(i.getArgument(0))
                                                    : i.callRealMethod());
                    var full =
                            mockStatic(
                                    TournamentResultSchemaVerifier.class,
                                    i ->
                                            i.getMethod()
                                                            .getName()
                                                            .equals("verifyLocalWorkflowUnit")
                                                    ? null
                                                    : i.callRealMethod())) {
                membership
                        .when(() -> TeamMembershipRuntimePrerequisites.verifyDatabase(any(), any()))
                        .thenAnswer(i -> null);
                startContext(ds)
                        .withPropertyValues(fixture.properties())
                        .withPropertyValues(
                                LocalV11TournamentStartConfiguration.ENABLED + "=" + enabled)
                        .run(
                                c -> {
                                    assertNull(
                                            c.getStartupFailure(),
                                            () -> String.valueOf(c.getStartupFailure()));
                                    assertEquals(1, c.getBeansOfType(DataSource.class).size());
                                    assertEquals(
                                            1, c.getBeansOfType(EntityManagerFactory.class).size());
                                    assertEquals(
                                            1,
                                            c.getBeansOfType(
                                                            org.springframework.transaction
                                                                    .PlatformTransactionManager
                                                                    .class)
                                                    .size());
                                    assertNotNull(
                                            c.getBean(
                                                    com.sporthub.repository.UserRepository.class));
                                    assertNotNull(
                                            c.getBean(
                                                    com.sporthub.repository.TeamRepository.class));
                                    assertNotNull(
                                            c.getBean(
                                                    com.sporthubrank.workflow
                                                            .WorkflowRegistrationRepository.class));
                                    assertNotNull(c.getBean(JpaTeamMembershipWriter.class));
                                    assertNotNull(c.getBean(SeasonWorkflowV2.class));
                                    assertNotNull(c.getBean(RegistrationWorkflowV2.class));
                                    assertEquals(
                                            enabled ? 1 : 0,
                                            c.getBeansOfType(TournamentStartWriter.class).size());
                                    assertTrue(
                                            c.getBeansOfType(JpaTournamentResultStore.class)
                                                    .isEmpty());
                                    var matches = c.getBean(MatchLifecycleService.class);
                                    var em = matches.seasonPersistenceContext();
                                    var manager = c.getBean(JpaTransactionManager.class);
                                    assertEquals(
                                            "LOCAL_SEASON_REGISTRATION_ONLY_MATCH_WRITES_DISABLED",
                                            assertThrows(
                                                            com.sporthub.exception.ConflictException
                                                                    .class,
                                                            () -> matches.start(1L))
                                                    .getMessage());
                                    if (enabled) {
                                        var writer = c.getBean(TournamentStartWriter.class);
                                        assertSame(em, ReflectionTestUtils.getField(writer, "em"));
                                        assertSame(
                                                manager,
                                                ReflectionTestUtils.getField(writer, "manager"));
                                        assertSame(ds, manager.getDataSource());
                                        var ready =
                                                (TournamentStartReadiness)
                                                        ReflectionTestUtils.getField(
                                                                writer, "ready");
                                        assertInstanceOf(
                                                WorkflowRuntimeReady.LocalStartReady.class, ready);
                                        ready.recheck();
                                        assertThrows(
                                                IllegalStateException.class,
                                                () ->
                                                        ready.requireUnit(
                                                                mock(EntityManager.class),
                                                                manager));
                                        assertThrows(
                                                IllegalStateException.class,
                                                () ->
                                                        ready.requireUnit(
                                                                em,
                                                                mock(JpaTransactionManager.class)));
                                        full.when(
                                                        () ->
                                                                TournamentResultSchemaVerifier
                                                                        .verifyLocalWorkflowUnit(
                                                                                any(), any(), any(),
                                                                                any(), any()))
                                                .thenThrow(
                                                        new IllegalStateException(
                                                                "synthetic later hash/schema drift"));
                                        assertThrows(
                                                IllegalStateException.class, writer::available);
                                    }
                                });
                full.verify(
                        () ->
                                TournamentResultSchemaVerifier.verifyLocalWorkflowUnit(
                                        any(), any(), any(), any(), any()),
                        atLeastOnce());
            }
            assertEquals(0, ds.attempts.get());
        }
    }

    private org.springframework.boot.test.context.runner.ApplicationContextRunner startContext(
            WorkflowV2ConfigurationTest.ForbiddenDataSource ds) {
        return fixture.context(ds)
                .withUserConfiguration(
                        LocalV11TournamentStartConfiguration.class,
                        TournamentLocationService.class,
                        TournamentSchemaVerifier.class,
                        ContractScope.class)
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(ds));
    }

    static TournamentResultSchemaVerifier.Target target(Environment env) {
        return new TournamentResultSchemaVerifier.Target(
                LocalDevelopmentV11Upgrade.SCHEMA,
                "offline_fixture",
                LocalV11WorkflowConfiguration.SERVER_UUID,
                "8.0.46",
                3306,
                env.getProperty("spring.datasource.url"),
                "offline_fixture@localhost");
    }

    @Test
    void missingOptInWrongTargetAndLegacyFlagsCannotAuthorizeStart() {
        var base = LocalV11WorkflowConfigurationTest.env();
        assertThrows(
                IllegalStateException.class,
                () -> LocalV11TournamentStartConfiguration.approval(base));
        base.withProperty(LocalV11TournamentStartConfiguration.ENABLED, "true");
        assertDoesNotThrow(() -> LocalV11TournamentStartConfiguration.approval(base));
        for (var bad :
                List.of(
                        LocalV11WorkflowConfigurationTest.env()
                                .withProperty(LocalV11TournamentStartConfiguration.ENABLED, "true")
                                .withProperty(LocalV11WorkflowConfiguration.ENABLED, "false"),
                        LocalV11WorkflowConfigurationTest.env()
                                .withProperty(LocalV11TournamentStartConfiguration.ENABLED, "true")
                                .withProperty("sporthub.tournament.start.rollout-approved", "true"),
                        LocalV11WorkflowConfigurationTest.env()
                                .withProperty(LocalV11TournamentStartConfiguration.ENABLED, "true")
                                .withProperty(
                                        "spring.datasource.url", DevelopmentAutoMigrationTest.URL)))
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalV11TournamentStartConfiguration.approval(bad));
    }

    @Test
    void badFullSchemaOrWrongServerCannotPublishAnyStartWriter() {
        for (boolean wrongServer : List.of(false, true)) {
            var ds = new WorkflowV2ConfigurationTest.ForbiddenDataSource();
            try (var membership =
                            mockStatic(
                                    TeamMembershipRuntimePrerequisites.class, CALLS_REAL_METHODS);
                    var auto =
                            mockStatic(
                                    DevelopmentAutoMigration.class,
                                    i -> {
                                        if (!i.getMethod().getName().equals("identity"))
                                            return i.callRealMethod();
                                        var t = target(i.getArgument(0));
                                        return wrongServer
                                                ? new TournamentResultSchemaVerifier.Target(
                                                        t.schema(),
                                                        t.user(),
                                                        "wrong-server",
                                                        t.version(),
                                                        t.port(),
                                                        t.url(),
                                                        t.definer())
                                                : t;
                                    });
                    var full =
                            mockStatic(
                                    TournamentResultSchemaVerifier.class,
                                    i -> {
                                        if (i.getMethod()
                                                .getName()
                                                .equals("verifyLocalWorkflowUnit"))
                                            throw new IllegalStateException(
                                                    "synthetic schema drift");
                                        return i.callRealMethod();
                                    })) {
                membership
                        .when(() -> TeamMembershipRuntimePrerequisites.verifyDatabase(any(), any()))
                        .thenAnswer(i -> null);
                startContext(ds)
                        .withPropertyValues(fixture.properties())
                        .withPropertyValues(LocalV11TournamentStartConfiguration.ENABLED + "=true")
                        .run(c -> assertNotNull(c.getStartupFailure()));
            }
            assertEquals(0, ds.attempts.get());
        }
    }
}
