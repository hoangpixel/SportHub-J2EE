package com.sporthub.repository;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.dto.response.AdminRankResponse;
import java.sql.Connection;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypesScanner;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.data.domain.Sort;

class AdminRankQueryTest {
    public static class ForbiddenConnections implements ConnectionProvider {
        static final AtomicInteger attempts = new AtomicInteger();

        public Connection getConnection() {
            attempts.incrementAndGet();
            throw new AssertionError("JDBC forbidden");
        }

        public void closeConnection(Connection c) {
            throw new AssertionError("JDBC forbidden");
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
    void projectionCountFiltersAndDeterministicSortCompileAgainstRealMappingsWithoutJdbc()
            throws Exception {
        ForbiddenConnections.attempts.set(0);
        var registry =
                new StandardServiceRegistryBuilder()
                        .applySettings(
                                Map.of(
                                        "hibernate.dialect", "org.hibernate.dialect.MySQLDialect",
                                        "hibernate.temp.use_jdbc_metadata_defaults", false,
                                        "hibernate.hbm2ddl.auto", "none",
                                        "jakarta.persistence.schema-generation.database.action",
                                                "none",
                                        "hibernate.connection.provider_class",
                                                ForbiddenConnections.class.getName()))
                        .build();
        try {
            var metadata = new MetadataSources(registry);
            for (var name :
                    new PersistenceManagedTypesScanner(new DefaultResourceLoader())
                            .scan("com.sporthub.entity")
                            .getManagedClassNames())
                metadata.addAnnotatedClass(Class.forName(name));
            try (var sf = metadata.buildMetadata().buildSessionFactory();
                    var em = sf.createEntityManager()) {
                var method =
                        AdminRankRepository.class.getMethod(
                                "search",
                                String.class,
                                Long.class,
                                String.class,
                                org.springframework.data.domain.Pageable.class);
                var definition = method.getAnnotation(Query.class);
                String sorted =
                        QueryUtils.applySorting(
                                definition.value(),
                                Sort.by(Sort.Order.desc("ratingPoints"), Sort.Order.asc("id")),
                                "r");
                var query = em.createQuery(sorted, AdminRankResponse.class);
                query.setParameter("pattern", "player%")
                        .setParameter("sportId", 2L)
                        .setParameter("tier", "IRON");
                query.setFirstResult(20).setMaxResults(20);
                assertEquals(20, query.getMaxResults());
                assertEquals(20, query.getFirstResult());
                assertEquals(3, query.getParameters().size());
                em.createQuery(definition.countQuery(), Long.class)
                        .setParameter("pattern", null)
                        .setParameter("sportId", null)
                        .setParameter("tier", null);
                var detail =
                        AdminRankRepository.class
                                .getMethod("detail", long.class)
                                .getAnnotation(Query.class);
                em.createQuery(detail.value(), AdminRankResponse.class).setParameter("id", 11L);
                assertFalse(definition.value().toLowerCase().contains("join fetch"));
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
        assertEquals(0, ForbiddenConnections.attempts.get());
    }
}
