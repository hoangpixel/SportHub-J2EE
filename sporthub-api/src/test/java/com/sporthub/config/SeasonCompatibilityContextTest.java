package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.mapping.BasicValuedMapping;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.hibernate.query.sqm.internal.QuerySqmImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.parser.PartTree;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.test.util.ReflectionTestUtils;

class SeasonCompatibilityContextTest {
    static class ForbiddenDataSource extends AbstractDataSource {
        final AtomicInteger attempts = new AtomicInteger();

        @Override
        public Connection getConnection() {
            attempts.incrementAndGet();
            throw new AssertionError("V8_REVIEW_FORBIDS_JDBC");
        }

        @Override
        public Connection getConnection(String user, String password) {
            return getConnection();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    static class OfflineJpa {
        @Bean
        PersistenceManagedTypes managedTypes() {
            var origin = User.class.getProtectionDomain().getCodeSource().getLocation();
            var scanner =
                    new PersistenceManagedTypesScanner(
                            new DefaultResourceLoader(),
                            name -> {
                                try {
                                    return origin.equals(
                                            Class.forName(name, false, User.class.getClassLoader())
                                                    .getProtectionDomain()
                                                    .getCodeSource()
                                                    .getLocation());
                                } catch (ClassNotFoundException failure) {
                                    throw new IllegalStateException(failure);
                                }
                            });
            return SeasonCompatibilityCandidate.managedTypes(scanner.scan("com.sporthub"));
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(
                DataSource datasource, PersistenceManagedTypes types) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setPersistenceUnitName("v8-compatibility-offline");
            factory.setDataSource(datasource);
            factory.setManagedTypes(types);
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setGenerateDdl(false);
            vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
            factory.setJpaVendorAdapter(vendor);
            factory.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "none",
                            "hibernate.temp.use_jdbc_metadata_defaults",
                            false,
                            "jakarta.persistence.schema-generation.database.action",
                            "none",
                            "jakarta.persistence.schema-generation.scripts.action",
                            "none",
                            "hibernate.jdbc.time_zone",
                            "UTC",
                            "hibernate.physical_naming_strategy",
                            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(
                EntityManagerFactory factory, DataSource datasource) {
            var manager = new JpaTransactionManager(factory);
            manager.setDataSource(datasource);
            return manager;
        }

        @Bean("compatibilityEntityManager")
        EntityManager entityManager(EntityManagerFactory factory) {
            return SharedEntityManagerCreator.createSharedEntityManager(factory);
        }

        @Bean
        JpaRepositoryFactoryBean<RankSeasonJpaRepository, RankSeasonEntity, Long>
                compatibilitySeasonRepository(
                        @Qualifier("compatibilityEntityManager") EntityManager em) {
            var factory =
                    new JpaRepositoryFactoryBean<RankSeasonJpaRepository, RankSeasonEntity, Long>(
                            RankSeasonJpaRepository.class);
            factory.setEntityManager(em);
            factory.setTransactionManager("transactionManager");
            return factory;
        }

        @Bean
        JpaSportTransactionRunner compatibilityRunner(
                @Qualifier("compatibilityEntityManager") EntityManager em,
                PlatformTransactionManager manager,
                SportRepository sports,
                RankSeasonJpaRepository seasons,
                UserRepository users,
                UserSportRankRepository ranks) {
            return new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks);
        }
    }

    ApplicationContextRunner context(ForbiddenDataSource ds) {
        return new ApplicationContextRunner()
                .withBean(DataSource.class, () -> ds)
                .withUserConfiguration(
                        OfflineJpa.class,
                        TeamMembershipConfiguration.class,
                        SeasonLifecycleConfiguration.class)
                .withPropertyValues(
                        "sporthub.rank.seasons.enabled=false",
                        "sporthub.rank.seasons.rollout-approved=false",
                        "sporthub.team.membership.enabled=false",
                        "spring.flyway.enabled=false");
    }

    @Test
    void genuineSingleUnitRetainsAllBaseRepositoriesWithoutLifecycleOrRegistrationBeans() {
        var ds = new ForbiddenDataSource();
        try {
            context(ds)
                    .run(
                            c -> {
                                assertNull(
                                        c.getStartupFailure(),
                                        () -> String.valueOf(c.getStartupFailure()));
                                assertEquals(
                                        1, c.getBeansOfType(EntityManagerFactory.class).size());
                                assertEquals(1, c.getBeansOfType(DataSource.class).size());
                                assertEquals(
                                        1,
                                        c.getBeansOfType(PlatformTransactionManager.class).size());
                                var emf = c.getBean(EntityManagerFactory.class);
                                var manager = c.getBean(JpaTransactionManager.class);
                                var em =
                                        c.getBean(
                                                "compatibilityEntityManager", EntityManager.class);
                                SeasonCompatibilityCandidate.inspectUnit(em, manager, ds);
                                assertSame(emf, manager.getEntityManagerFactory());
                                assertSame(ds, manager.getDataSource());
                                assertSame(
                                        em,
                                        ReflectionTestUtils.getField(
                                                c.getBean(JpaSportTransactionRunner.class), "em"));
                                assertNotNull(c.getBean(RankSeasonJpaRepository.class));
                                try {
                                    var resources =
                                            new PathMatchingResourcePatternResolver()
                                                    .getResources(
                                                            "classpath*:com/sporthub/repository/*Repository.class");
                                    int checked = 0;
                                    for (var resource : resources) {
                                        String name = resource.getFilename().replace(".class", "");
                                        Class<?> type =
                                                Class.forName("com.sporthub.repository." + name);
                                        if (type.isInterface()
                                                && Repository.class.isAssignableFrom(type)) {
                                            assertEquals(1, c.getBeansOfType(type).size(), name);
                                            checked++;
                                        }
                                    }
                                    assertTrue(
                                            checked >= 23,
                                            "All current base repositories must remain registered");
                                } catch (Exception failure) {
                                    throw new AssertionError(failure);
                                }
                                for (Class<?> type :
                                        List.of(
                                                JpaSeasonLifecycleWriter.class,
                                                JpaSeasonLifecycleStore.class,
                                                JpaMatchSeasonCoordinator.class,
                                                SeasonCommandAuthorization.class,
                                                JpaTournamentRegistrationWriter.class,
                                                org.flywaydb.core.Flyway.class))
                                    assertTrue(c.getBeansOfType(type).isEmpty(), type.getName());
                                assertThrows(
                                        IllegalStateException.class,
                                        () ->
                                                SeasonCompatibilityCandidate.inspectUnit(
                                                        em, manager, new ForbiddenDataSource()));
                                assertEquals(0, ds.attempts.get());
                            });
        } finally {
            assertEquals(0, ds.attempts.get(), "No JDBC even during context shutdown");
        }
    }

    @Test
    void actualHibernateColumnsMatchAllSixteenCandidateColumnsAndEnumUsesVarchar() {
        var ds = new ForbiddenDataSource();
        try {
            context(ds)
                    .run(
                            c -> {
                                assertNull(c.getStartupFailure());
                                var emf = c.getBean(EntityManagerFactory.class);
                                var sf = emf.unwrap(SessionFactoryImplementor.class);
                                var persister =
                                        (AbstractEntityPersister)
                                                sf.getMappingMetamodel()
                                                        .getEntityDescriptor(
                                                                RankSeasonEntity.class);
                                var actual =
                                        new HashSet<String>(
                                                List.of(persister.getIdentifierColumnNames()));
                                for (String property : persister.getPropertyNames())
                                    actual.addAll(
                                            List.of(persister.getPropertyColumnNames(property)));
                                try {
                                    var columns =
                                            SeasonCompatibilityCandidate.schema(
                                                    SeasonCompatibilityCandidateTest.candidate());
                                    assertEquals(columns.keySet(), actual);
                                    for (var field : RankSeasonEntity.class.getDeclaredFields()) {
                                        var column =
                                                field.getAnnotation(
                                                        jakarta.persistence.Column.class);
                                        if (column == null) continue;
                                        String name =
                                                column.name().isEmpty()
                                                        ? field.getName()
                                                        : column.name();
                                        assertEquals(
                                                column.nullable(),
                                                columns.get(name).nullable(),
                                                name);
                                        if (field.getType() == int.class)
                                            assertEquals("INT", columns.get(name).type(), name);
                                        if (field.getType() == long.class
                                                || field.getType() == Long.class)
                                            assertEquals("BIGINT", columns.get(name).type(), name);
                                        if (field.getType() == java.math.BigDecimal.class)
                                            assertEquals(
                                                    "DECIMAL("
                                                            + column.precision()
                                                            + ","
                                                            + column.scale()
                                                            + ")",
                                                    columns.get(name).type());
                                        if (field.getType().isEnum())
                                            assertEquals(
                                                    "VARCHAR(" + column.length() + ")",
                                                    columns.get(name).type());
                                        if (field.getType() == String.class)
                                            assertEquals(
                                                    "VARCHAR(" + column.length() + ")",
                                                    columns.get(name).type());
                                        if (field.getType() == java.time.Instant.class)
                                            assertEquals("DATETIME(6)", columns.get(name).type());
                                    }
                                } catch (Exception failure) {
                                    throw new AssertionError(failure);
                                }
                                var status =
                                        (BasicValuedMapping)
                                                persister.findAttributeMapping("status");
                                assertEquals(
                                        java.sql.Types.VARCHAR,
                                        status.getJdbcMapping().getJdbcType().getJdbcTypeCode());
                                assertEquals(16, actual.size());
                                assertFalse(
                                        Arrays.stream(RankSeasonEntity.class.getDeclaredFields())
                                                .anyMatch(
                                                        f -> f.isAnnotationPresent(Version.class)));
                                try {
                                    var generated =
                                            RankSeasonEntity.class
                                                    .getDeclaredField("occupiedSportId")
                                                    .getAnnotation(
                                                            jakarta.persistence.Column.class);
                                    assertFalse(generated.insertable());
                                    assertFalse(generated.updatable());
                                } catch (NoSuchFieldException failure) {
                                    throw new AssertionError(failure);
                                }
                                for (Class<?> absent :
                                        List.of(
                                                UserSeasonEnrollmentEntity.class,
                                                RankSeasonLifecycleAuditEntity.class,
                                                UserSeasonRankResultEntity.class,
                                                RankSeasonFinalizationAuditEntity.class,
                                                RankSeasonVoidAuditEntity.class,
                                                RankedRegistrationEntryEntity.class,
                                                TournamentRosterCaptureEntity.class))
                                    assertThrows(
                                            IllegalArgumentException.class,
                                            () -> emf.getMetamodel().entity(absent));
                            });
        } finally {
            assertEquals(0, ds.attempts.get());
        }
    }

    @Test
    void realHibernateParsesLiveRequestedAndFullHistoryQueriesWithoutExecutingThem() {
        var ds = new ForbiddenDataSource();
        try {
            context(ds)
                    .run(
                            c -> {
                                assertNull(c.getStartupFailure());
                                EntityManager em =
                                        c.getBean(EntityManagerFactory.class).createEntityManager();
                                try {
                                    for (String method :
                                            List.of(
                                                    "lockLive",
                                                    "lockRequestedAndLive",
                                                    "findSportIdBySeasonId")) {
                                        var definition =
                                                Arrays.stream(
                                                                RankSeasonJpaRepository.class
                                                                        .getDeclaredMethods())
                                                        .filter(m -> m.getName().equals(method))
                                                        .findFirst()
                                                        .orElseThrow();
                                        String hql =
                                                definition
                                                        .getAnnotation(
                                                                org.springframework.data.jpa
                                                                        .repository.Query.class)
                                                        .value();
                                        var query = em.createQuery(hql);
                                        if (method.equals("findSportIdBySeasonId")) {
                                            query.setParameter("seasonId", 44L);
                                            assertEquals(
                                                    Set.of("seasonId"),
                                                    query.getParameters().stream()
                                                            .map(Parameter::getName)
                                                            .collect(
                                                                    java.util.stream.Collectors
                                                                            .toSet()));
                                        } else {
                                            query.setParameter("sportId", 7L)
                                                    .setParameter(
                                                            "states",
                                                            List.of(
                                                                    SeasonStatus.ACTIVE,
                                                                    SeasonStatus.CLOSING));
                                            query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
                                            assertEquals(
                                                    LockModeType.PESSIMISTIC_WRITE,
                                                    definition
                                                            .getAnnotation(
                                                                    org.springframework.data.jpa
                                                                            .repository.Lock.class)
                                                            .value());
                                            assertTrue(hql.endsWith("order by s.id"));
                                            assertTrue(hql.contains("s.sportId = :sportId"));
                                            if (method.equals("lockRequestedAndLive")) {
                                                query.setParameter("seasonId", 44L);
                                                assertTrue(
                                                        hql.contains(
                                                                "(s.id = :seasonId or s.status in :states)"));
                                            } else assertFalse(hql.contains("seasonId"));
                                        }
                                        assertNotNull(((QuerySqmImpl<?>) query).getSqmStatement());
                                    }
                                    var tree =
                                            new PartTree(
                                                    "findBySportIdOrderByIdAsc",
                                                    RankSeasonEntity.class);
                                    assertEquals(
                                            "sportId",
                                            tree.getParts()
                                                    .iterator()
                                                    .next()
                                                    .getProperty()
                                                    .toDotPath());
                                    assertEquals(
                                            org.springframework.data.domain.Sort.Direction.ASC,
                                            tree.getSort().getOrderFor("id").getDirection());
                                    var history =
                                            em.createQuery(
                                                            "select s from RankSeasonEntity s where s.sportId=:sportId order by s.id",
                                                            RankSeasonEntity.class)
                                                    .setParameter("sportId", 7L);
                                    assertFalse(
                                            history.unwrap(org.hibernate.query.Query.class)
                                                    .getQueryString()
                                                    .contains("status"));
                                } finally {
                                    em.close();
                                }
                            });
        } finally {
            assertEquals(0, ds.attempts.get());
        }
    }

    @Test
    void defaultProductionConfigurationsStayOffAndBroadSeasonTypesAreRejected() {
        new ApplicationContextRunner()
                .withUserConfiguration(
                        TeamMembershipConfiguration.class, SeasonLifecycleConfiguration.class)
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.getBeansOfType(EntityManagerFactory.class).isEmpty());
                            assertTrue(c.getBeansOfType(JpaSportTransactionRunner.class).isEmpty());
                            assertTrue(c.getBeansOfType(RankSeasonJpaRepository.class).isEmpty());
                        });
        assertThrows(
                IllegalStateException.class,
                () ->
                        SeasonCompatibilityCandidate.managedTypes(
                                PersistenceManagedTypes.of(
                                        List.of(
                                                User.class.getName(),
                                                UserSeasonEnrollmentEntity.class.getName()),
                                        List.of())));
    }
}
