package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypesScanner;
import org.springframework.core.io.DefaultResourceLoader;
import com.sporthubrank.persistence.*;

class SeasonRegistrationMappingTest {
    public static class ForbiddenConnections implements ConnectionProvider {
        static final AtomicInteger attempts = new AtomicInteger();

        public Connection getConnection() {
            attempts.incrementAndGet();
            throw new AssertionError("JDBC_FORBIDDEN");
        }

        public void closeConnection(Connection value) {
            throw new AssertionError("JDBC_FORBIDDEN");
        }

        public boolean supportsAggressiveRelease() {
            return false;
        }

        public boolean isUnwrappableAs(Class<?> type) {
            return false;
        }

        public <T> T unwrap(Class<T> type) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void realMappingRepositoryQueriesAndOneUnitWithoutJdbc() throws Exception {
        ForbiddenConnections.attempts.set(0);
        var registry =
                new StandardServiceRegistryBuilder()
                        .applySettings(
                                Map.of(
                                        "hibernate.dialect",
                                        "org.hibernate.dialect.MySQLDialect",
                                        "hibernate.temp.use_jdbc_metadata_defaults",
                                        false,
                                        "hibernate.hbm2ddl.auto",
                                        "none",
                                        "jakarta.persistence.schema-generation.database.action",
                                        "none",
                                        "hibernate.jdbc.time_zone",
                                        "UTC",
                                        "hibernate.connection.provider_class",
                                        ForbiddenConnections.class.getName()))
                        .build();
        try {
            var metadata = new MetadataSources(registry);
            var base =
                    new PersistenceManagedTypesScanner(new DefaultResourceLoader())
                            .scan("com.sporthub.entity");
            for (String name :
                    SeasonRegistrationCandidate.managedTypes(base).getManagedClassNames())
                metadata.addAnnotatedClass(Class.forName(name));
            try (var emf = metadata.buildMetadata().buildSessionFactory();
                    var em = emf.createEntityManager()) {
                for (var type : SeasonRegistrationCandidate.additionalTypes())
                    assertNotNull(em.getMetamodel().entity(type));
                for (var method : RankSeasonJpaRepository.class.getMethods()) {
                    var definition =
                            method.getAnnotation(
                                    org.springframework.data.jpa.repository.Query.class);
                    if (definition != null) em.createQuery(definition.value());
                }
                em.createQuery(
                                "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                RankSeasonEntity.class)
                        .setParameter("sport", 2L);
                em.createQuery(
                                "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                UserSeasonEnrollmentEntity.class)
                        .setParameter("season", 1L)
                        .setParameter("user", 7L);
                var factory =
                        new org.springframework.data.jpa.repository.support.JpaRepositoryFactory(
                                em);
                assertNotNull(
                        factory.getRepository(
                                com.sporthubrank.workflow.WorkflowRegistrationRepository.class));
                assertNotNull(factory.getRepository(com.sporthub.repository.UserRepository.class));
                var manager = new org.springframework.orm.jpa.JpaTransactionManager(emf);
                var datasource = org.mockito.Mockito.mock(javax.sql.DataSource.class);
                manager.setDataSource(datasource);
                assertDoesNotThrow(() -> new WorkflowTransaction(em, manager));
                assertEquals(0, ForbiddenConnections.attempts.get());
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
        assertEquals(0, ForbiddenConnections.attempts.get());
    }
}
