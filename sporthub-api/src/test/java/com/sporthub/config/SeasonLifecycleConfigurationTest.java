package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import jakarta.persistence.metamodel.Metamodel;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.domain.EntityScanPackages;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

class SeasonLifecycleConfigurationTest {
    @Test
    void defaultAndFalseGateDoNotScanDraftEntitiesOrCreateSeasonBeans() {
        for (String enabled : List.of("false", "")) {
            var runner =
                    new ApplicationContextRunner()
                            .withUserConfiguration(SeasonLifecycleConfiguration.class);
            if (!enabled.isEmpty())
                runner = runner.withPropertyValues("sporthub.rank.seasons.enabled=" + enabled);
            runner.run(
                    c -> {
                        assertNull(c.getStartupFailure());
                        assertTrue(c.getBeansOfType(JpaSeasonLifecycleWriter.class).isEmpty());
                        assertTrue(c.getBeansOfType(JpaMatchSeasonCoordinator.class).isEmpty());
                        assertTrue(c.getBeansOfType(SeasonCommandAuthorization.class).isEmpty());
                        assertTrue(c.getBeansOfType(RankSeasonJpaRepository.class).isEmpty());
                        assertTrue(
                                c.getBeansOfType(
                                                org.springframework.boot.autoconfigure.orm.jpa
                                                        .HibernatePropertiesCustomizer.class)
                                        .isEmpty());
                        assertTrue(EntityScanPackages.get(c).getPackageNames().isEmpty());
                    });
        }
    }

    @Test
    void optInWithoutRequiredCollaboratorsFailsInsteadOfProvidingPlaceholderWriter() {
        new ApplicationContextRunner()
                .withUserConfiguration(SeasonLifecycleConfiguration.class)
                .withPropertyValues("sporthub.rank.seasons.enabled=true")
                .run(c -> assertNotNull(c.getStartupFailure()));
    }

    @Test
    void rolloutApprovalIsRequiredBeforeAnyMetadataConnection() {
        var em = mock(EntityManager.class);
        var ds = mock(DataSource.class);
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonRuntimePrerequisites.verify(
                                new MockEnvironment(),
                                em,
                                mock(PlatformTransactionManager.class),
                                ds,
                                mock(TournamentRosterGateway.class)));
        verifyNoInteractions(em, ds);
    }

    @Test
    void differentManagerUnitAndFixtureRosterAreRejectedWithoutJdbc() {
        var env =
                new MockEnvironment()
                        .withProperty("sporthub.rank.seasons.rollout-approved", "true");
        var em = mock(EntityManager.class);
        var factory = mock(EntityManagerFactory.class);
        var ds = mock(DataSource.class);
        var manager = mock(JpaTransactionManager.class);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonRuntimePrerequisites.verify(
                                env, em, manager, ds, mock(TournamentRosterGateway.class)));
        when(manager.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getDataSource()).thenReturn(ds);
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonRuntimePrerequisites.verify(
                                env, em, manager, ds, mock(TournamentRosterGateway.class)));
        verifyNoInteractions(ds);
    }

    @Test
    void realConfigurationInstallsCoordinatorOnProxiedMatchTargetAndReusesExactContext() {
        var em = mock(EntityManager.class);
        var manager = mock(PlatformTransactionManager.class);
        var target =
                new MatchLifecycleService(
                        mock(MatchRepository.class),
                        mock(UserRepository.class),
                        mock(RankService.class),
                        new EloService(),
                        mock(MatchHistoryService.class),
                        mock(TournamentRosterGateway.class),
                        em,
                        mock(ObjectProvider.class));
        var proxies = new ProxyFactory(target);
        proxies.setProxyTargetClass(true);
        proxies.addAdvice((MethodInterceptor) invocation -> invocation.proceed());
        var matches = (MatchLifecycleService) proxies.getProxy();
        assertSame(
                em,
                matches.seasonPersistenceContext(),
                "Must delegate to target, not read uninitialized CGLIB fields");
        var runner =
                new JpaSportTransactionRunner(
                        em,
                        manager,
                        mock(SportRepository.class),
                        mock(RankSeasonJpaRepository.class),
                        mock(UserRepository.class),
                        mock(UserSportRankRepository.class));
        var config = new SeasonLifecycleConfiguration();
        var clock = Clock.systemUTC();
        var coordinator = config.seasonMatchCoordinator(runner, matches, clock);
        assertTrue(matches.usesSeasonCoordinator(coordinator, em));
        assertFalse(matches.usesSeasonCoordinator(coordinator, mock(EntityManager.class)));
        var store =
                config.seasonLifecycleStore(
                        runner,
                        matches,
                        mock(UserSeasonEnrollmentJpaRepository.class),
                        mock(RankSeasonLifecycleAuditJpaRepository.class));
        assertNotNull(config.seasonLifecycleWriter(store, matches, clock, coordinator));
        assertThrows(
                IllegalStateException.class,
                () -> config.seasonMatchCoordinator(runner, matches, clock));
        verifyNoInteractions(em);
    }

    @Test
    void prerequisitesNeverInjectAbsentTimezoneOrOverrideExistingSharedTimezone() {
        var env =
                new MockEnvironment()
                        .withProperty("sporthub.rank.seasons.rollout-approved", "true");
        for (boolean absent : List.of(true, false)) {
            var properties = new HashMap<String, Object>();
            if (!absent) properties.put("hibernate.jdbc.time_zone", "Asia/Bangkok");
            var original = new HashMap<>(properties);
            var em = mock(EntityManager.class);
            var factory = mock(EntityManagerFactory.class);
            var ds = mock(DataSource.class);
            when(em.getEntityManagerFactory()).thenReturn(factory);
            when(factory.getProperties()).thenReturn(properties);
            var manager = mock(JpaTransactionManager.class);
            when(manager.getEntityManagerFactory()).thenReturn(factory);
            when(manager.getDataSource()).thenReturn(ds);
            var failure =
                    assertThrows(
                            IllegalStateException.class,
                            () ->
                                    SeasonRuntimePrerequisites.verify(
                                            env,
                                            em,
                                            manager,
                                            ds,
                                            new JdbcTournamentRosterGateway(
                                                    mock(JdbcTemplate.class))));
            assertEquals("Season UTC JDBC mapping required", failure.getMessage());
            assertEquals(original, properties);
            verifyNoInteractions(ds);
        }

        assertTrue(
                Arrays.stream(SeasonLifecycleConfiguration.class.getDeclaredMethods())
                        .noneMatch(
                                method ->
                                        org.springframework.boot.autoconfigure.orm.jpa
                                                .HibernatePropertiesCustomizer.class
                                                .isAssignableFrom(method.getReturnType())));
    }

    @Test
    void approvedMetadataMustIncludeProductionRosterAndHistory() throws Exception {
        var env =
                new MockEnvironment()
                        .withProperty("sporthub.rank.seasons.rollout-approved", "true");
        var em = mock(EntityManager.class);
        var factory = mock(EntityManagerFactory.class);
        var ds = mock(DataSource.class);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(factory.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.getMetamodel()).thenReturn(mock(Metamodel.class));
        var manager = mock(JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getDataSource()).thenReturn(ds);
        var roster = new JdbcTournamentRosterGateway(mock(JdbcTemplate.class));
        int[] checksums = {
            -1525590702,
            -1355795529,
            908248393,
            1823476782,
            289703648,
            2099686859,
            435959082,
            2113765756,
            -1676134145
        };
        var rosterColumns = new AtomicInteger(2);
        try (var construction =
                mockConstruction(
                        JdbcTemplate.class,
                        (jdbc, context) -> {
                            when(jdbc.query(anyString(), any(RowMapper.class)))
                                    .thenAnswer(
                                            call -> {
                                                RowMapper<?> mapper = call.getArgument(1);
                                                var rows = new ArrayList<Object>();
                                                for (int i = 0; i < 9; i++) {
                                                    var rs = mock(ResultSet.class);
                                                    when(rs.getString(1))
                                                            .thenReturn(Integer.toString(i + 1));
                                                    when(rs.getInt(2)).thenReturn(checksums[i]);
                                                    when(rs.getBoolean(3)).thenReturn(true);
                                                    rows.add(mapper.mapRow(rs, i));
                                                }
                                                return rows;
                                            });
                            when(jdbc.queryForObject(anyString(), eq(Integer.class)))
                                    .thenAnswer(
                                            call -> {
                                                String sql = call.getArgument(0);
                                                return sql.contains("tournament_team_members")
                                                        ? rosterColumns.get()
                                                        : 4;
                                            });
                        })) {
            var ready = SeasonRuntimePrerequisites.verify(env, em, manager, ds, roster);
            ready.requireUnit(em);
            assertThrows(
                    IllegalStateException.class,
                    () -> ready.requireUnit(mock(EntityManager.class)));
            rosterColumns.set(0);
            assertThrows(
                    IllegalStateException.class,
                    () -> SeasonRuntimePrerequisites.verify(env, em, manager, ds, roster));
            rosterColumns.set(2);
            checksums[8] = 0;
            assertThrows(
                    IllegalStateException.class,
                    () -> SeasonRuntimePrerequisites.verify(env, em, manager, ds, roster));
            checksums[8] = -1676134145;
            assertEquals(3, construction.constructed().size());
        }
        verifyNoInteractions(ds);
    }
}
