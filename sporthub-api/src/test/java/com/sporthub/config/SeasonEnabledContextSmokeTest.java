package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.controller.*;
import com.sporthub.entity.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.hibernate.annotations.JdbcType;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.domain.EntityScanPackages;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

class SeasonEnabledContextSmokeTest {
    private static final String HISTORY =
            "SELECT version,checksum,success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank";
    private static final String ROSTER =
            "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                    + "AND table_name='tournament_team_members' AND column_name IN ('user_id','tournament_team_id')";
    private static final String PROVENANCE =
            "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
                    + "AND table_name='matches' AND column_name IN ('rank_season_id','result_sequence','start_version','policy_id')";
    private static final int[] CHECKSUMS = {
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

    static final class ForbiddenDataSource extends AbstractDataSource {
        final AtomicInteger attempts = new AtomicInteger();

        @Override
        public Connection getConnection() {
            attempts.incrementAndGet();
            throw new AssertionError("BLOCKED: offline context requested JDBC connection");
        }

        @Override
        public Connection getConnection(String user, String password) {
            return getConnection();
        }
    }

    static final class Boundary {
        final ForbiddenDataSource datasource = new ForbiddenDataSource();
        final AtomicInteger metadataReads = new AtomicInteger();
        final String zone;
        final int rosterColumns;
        Map<String, Object> inputProperties;
        Map<String, Object> factoryProperties;

        Boundary(String zone, int rosterColumns) {
            this.zone = zone;
            this.rosterColumns = rosterColumns;
        }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableMethodSecurity
    @Import({
        SeasonLifecycleConfiguration.class,
        SeasonLifecycleController.class,
        SeasonLifecycleErrors.class,
        MatchLifecycleService.class,
        RankService.class,
        EloService.class,
        MatchHistoryService.class,
        JdbcTournamentRosterGateway.class
    })
    static class Infrastructure {
        @Bean
        ForbiddenDataSource dataSource(Boundary boundary) {
            return boundary.datasource;
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(
                DataSource datasource, BeanFactory beans, Boundary boundary) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setPersistenceUnitName("season-offline-context");
            factory.setDataSource(datasource);

            var origin = User.class.getProtectionDomain().getCodeSource().getLocation();
            var scanner =
                    new org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypesScanner(
                            new org.springframework.core.io.DefaultResourceLoader(),
                            name -> {
                                try {
                                    return origin.equals(
                                            Class.forName(name, false, User.class.getClassLoader())
                                                    .getProtectionDomain()
                                                    .getCodeSource()
                                                    .getLocation());
                                } catch (ClassNotFoundException invalid) {
                                    throw new IllegalStateException(
                                            "Managed production class unavailable", invalid);
                                }
                            });
            var types =
                    scanner.scan(
                            EntityScanPackages.get(beans).getPackageNames().toArray(String[]::new));
            assertTrue(types.getManagedClassNames().contains(Team.class.getName()));
            assertFalse(
                    types.getManagedClassNames().stream()
                            .anyMatch(name -> name.contains("RoutingTeam")));
            factory.setManagedTypes(types);
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setGenerateDdl(false);
            vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
            factory.setJpaVendorAdapter(vendor);
            boundary.inputProperties =
                    new HashMap<>(
                            Map.of(
                                    "hibernate.hbm2ddl.auto",
                                    "none",
                                    "jakarta.persistence.schema-generation.database.action",
                                    "none",
                                    "jakarta.persistence.schema-generation.scripts.action",
                                    "none",
                                    "hibernate.temp.use_jdbc_metadata_defaults",
                                    false,
                                    "hibernate.jdbc.time_zone",
                                    boundary.zone,
                                    "hibernate.physical_naming_strategy",
                                    "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            factory.setJpaPropertyMap(boundary.inputProperties);
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(
                EntityManagerFactory factory, DataSource datasource) {
            var manager = new JpaTransactionManager(factory);
            manager.setDataSource(datasource);
            return manager;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource datasource) {
            return new JdbcTemplate(datasource);
        }

        @Bean
        static BeanPostProcessor observeFactory(Boundary boundary) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (bean instanceof EntityManagerFactory factory)
                        boundary.factoryProperties = factory.getProperties();
                    return bean;
                }
            };
        }
    }

    private ApplicationContextRunner context(Boundary boundary) {
        return new ApplicationContextRunner()
                .withBean(Boundary.class, () -> boundary)
                .withUserConfiguration(Infrastructure.class)
                .withPropertyValues(
                        "sporthub.rank.seasons.enabled=true",
                        "sporthub.rank.seasons.rollout-approved=true",
                        "spring.flyway.enabled=false",
                        "spring.jpa.hibernate.ddl-auto=none");
    }

    private org.mockito.MockedConstruction<JdbcTemplate> metadata(Boundary boundary) {

        return mockConstruction(
                JdbcTemplate.class,
                withSettings()
                        .defaultAnswer(
                                call -> {
                                    String method = call.getMethod().getName();
                                    if (method.startsWith("query")
                                            || method.startsWith("update")
                                            || method.startsWith("batch")
                                            || method.startsWith("execute"))
                                        throw new AssertionError(
                                                "Unexpected JDBC operation in wiring-only smoke test: "
                                                        + method);
                                    return RETURNS_DEFAULTS.answer(call);
                                }),
                (jdbc, construction) -> {
                    doAnswer(
                                    call -> {
                                        boundary.metadataReads.incrementAndGet();
                                        RowMapper<?> mapper = call.getArgument(1);
                                        var rows = new ArrayList<Object>();
                                        for (int i = 0; i < CHECKSUMS.length; i++) {
                                            var row = mock(ResultSet.class);
                                            when(row.getString(1))
                                                    .thenReturn(Integer.toString(i + 1));
                                            when(row.getInt(2)).thenReturn(CHECKSUMS[i]);
                                            when(row.getBoolean(3)).thenReturn(true);
                                            rows.add(mapper.mapRow(row, i));
                                        }
                                        return rows;
                                    })
                            .when(jdbc)
                            .query(eq(HISTORY), any(RowMapper.class));
                    doAnswer(
                                    call -> {
                                        boundary.metadataReads.incrementAndGet();
                                        return boundary.rosterColumns;
                                    })
                            .when(jdbc)
                            .queryForObject(ROSTER, Integer.class);
                    doAnswer(
                                    call -> {
                                        boundary.metadataReads.incrementAndGet();
                                        return 4;
                                    })
                            .when(jdbc)
                            .queryForObject(PROVENANCE, Integer.class);
                });
    }

    @Test
    void enabledContextResolvesRealSeasonGraphWithOneJpaUnitAndNoConnections() {
        var boundary = new Boundary("UTC", 2);
        try (var metadata = metadata(boundary)) {
            context(boundary)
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
                                assertTrue(c.getBeansOfType(Flyway.class).isEmpty());
                                var factory = c.getBean(EntityManagerFactory.class);
                                var manager = c.getBean(JpaTransactionManager.class);
                                assertSame(factory, manager.getEntityManagerFactory());
                                assertSame(boundary.datasource, manager.getDataSource());
                                var matches = c.getBean(MatchLifecycleService.class);
                                assertTrue(AopUtils.isAopProxy(matches));
                                var em = matches.seasonPersistenceContext();
                                assertSame(factory, em.getEntityManagerFactory());
                                var runner = c.getBean(JpaSportTransactionRunner.class);
                                var store = c.getBean(JpaSeasonLifecycleStore.class);
                                var coordinator = c.getBean(JpaMatchSeasonCoordinator.class);
                                var writer = c.getBean(JpaSeasonLifecycleWriter.class);
                                var authorization = c.getBean(SeasonCommandAuthorization.class);
                                var ready = c.getBean(SeasonRuntimePrerequisites.class);
                                ready.requireUnit(em);
                                assertTrue(matches.usesSeasonCoordinator(coordinator, em));
                                Object matchTarget = AopTestUtils.getUltimateTargetObject(matches);
                                assertSame(
                                        manager,
                                        ReflectionTestUtils.getField(
                                                matchTarget, "transactionManager"));
                                for (var component : List.of(runner, store, coordinator, writer)) {
                                    assertFalse(mockingDetails(component).isMock());
                                    assertSame(em, ReflectionTestUtils.getField(component, "em"));
                                }
                                assertSame(runner, ReflectionTestUtils.getField(store, "runner"));
                                assertSame(
                                        runner,
                                        ReflectionTestUtils.getField(coordinator, "runner"));
                                assertSame(store, ReflectionTestUtils.getField(writer, "store"));
                                assertSame(
                                        manager,
                                        ((TransactionTemplate)
                                                        ReflectionTestUtils.getField(
                                                                runner, "transaction"))
                                                .getTransactionManager());
                                assertSame(
                                        manager,
                                        ((TransactionTemplate)
                                                        ReflectionTestUtils.getField(
                                                                authorization, "transaction"))
                                                .getTransactionManager());
                                var grants = ReflectionTestUtils.getField(authorization, "grants");
                                assertInstanceOf(JpaSeasonAuthorization.class, grants);
                                assertSame(em, ReflectionTestUtils.getField(grants, "em"));
                                var evidence = ReflectionTestUtils.getField(writer, "evidence");
                                assertInstanceOf(JpaSeasonMatchEvidence.class, evidence);
                                assertSame(
                                        coordinator,
                                        ReflectionTestUtils.getField(evidence, "coordinator"));
                                assertSame(em, ReflectionTestUtils.getField(evidence, "em"));
                                assertInstanceOf(
                                        JdbcTournamentRosterGateway.class,
                                        c.getBean(TournamentRosterGateway.class));
                                assertNotNull(c.getBean(SeasonLifecycleController.class));
                                for (var type :
                                        List.of(
                                                RankSeasonEntity.class,
                                                UserSeasonEnrollmentEntity.class,
                                                RankSeasonLifecycleAuditEntity.class,
                                                UserSeasonRankResultEntity.class,
                                                RankSeasonFinalizationAuditEntity.class,
                                                RankSeasonVoidAuditEntity.class,
                                                User.class,
                                                Sport.class,
                                                UserSportRank.class,
                                                Match.class))
                                    assertNotNull(factory.getMetamodel().entity(type));
                                for (var type :
                                        List.of(
                                                RankSeasonJpaRepository.class,
                                                UserSeasonEnrollmentJpaRepository.class,
                                                RankSeasonLifecycleAuditJpaRepository.class,
                                                UserSeasonRankResultJpaRepository.class,
                                                RankSeasonFinalizationAuditJpaRepository.class,
                                                RankSeasonVoidAuditJpaRepository.class)) {
                                    var repository = c.getBean(type);
                                    assertTrue(AopUtils.isAopProxy(repository));
                                    assertFalse(mockingDetails(repository).isMock());
                                }
                                assertEquals(
                                        3,
                                        boundary.metadataReads.get(),
                                        "Actual guard must consume history/roster/provenance fixture metadata");
                            });
        } finally {
            assertEquals(
                    0,
                    boundary.datasource.attempts.get(),
                    "BLOCKED: JDBC required, including context shutdown");
        }
    }

    @Test
    void missingRosterMetadataRejectsEnabledContextBeforeAnyJdbcConnection() {
        var boundary = new Boundary("UTC", 0);
        try (var metadata = metadata(boundary)) {
            context(boundary)
                    .run(
                            c -> {
                                assertFailure(
                                        c.getStartupFailure(),
                                        "Production roster/provenance dependencies unavailable");
                                assertEquals(3, boundary.metadataReads.get());
                            });
        } finally {
            assertEquals(0, boundary.datasource.attempts.get(), "BLOCKED: JDBC required");
        }
    }

    @Test
    void unsupportedTimezoneRejectsEnabledContextWithoutMutationOrJdbcConnection()
            throws Exception {
        var boundary = new Boundary("Asia/Bangkok", 2);
        try (var metadata = metadata(boundary)) {
            context(boundary)
                    .run(
                            c -> {
                                assertFailure(
                                        c.getStartupFailure(), "Season UTC JDBC mapping required");
                                assertEquals(
                                        0,
                                        boundary.metadataReads.get(),
                                        "Timezone must reject before metadata SQL fixtures");
                                assertEquals(
                                        "Asia/Bangkok",
                                        boundary.inputProperties.get("hibernate.jdbc.time_zone"));
                                assertNotNull(boundary.factoryProperties);
                                assertEquals(
                                        "Asia/Bangkok",
                                        boundary.factoryProperties.get("hibernate.jdbc.time_zone"));
                            });
        } finally {
            assertEquals(0, boundary.datasource.attempts.get(), "BLOCKED: JDBC required");
        }
        for (String field : List.of("scheduledStartAt", "scheduledEndAt")) {
            assertEquals(LocalDateTime.class, Match.class.getDeclaredField(field).getType());
            assertEquals(
                    LiteralDateTimeJdbcType.class,
                    Match.class.getDeclaredField(field).getAnnotation(JdbcType.class).value());
        }
    }

    private void assertFailure(Throwable failure, String expected) {
        assertNotNull(failure, "Enabled context must fail closed");
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        while (failure != null && seen.add(failure)) {
            if (failure instanceof IllegalStateException && expected.equals(failure.getMessage()))
                return;
            failure = failure.getCause();
        }
        fail("Expected the specific prerequisite failure: " + expected);
    }
}
