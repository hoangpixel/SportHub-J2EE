package com.sporthub.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Set;

@Configuration(proxyBeanMethods = false)
public class SharedDatabaseSafetyConfig {
    @Bean
    static BeanFactoryPostProcessor sharedDatabaseSafetyGuard(Environment environment) {
        return beanFactory -> validate(environment);
    }

    public static void validate(Environment environment) {
        String url = environment.getProperty("spring.datasource.url", "");
        boolean isolatedMemory =
                url.startsWith("jdbc:h2:mem:")
                        && !url.toUpperCase(java.util.Locale.ROOT).contains("INIT=");
        for (String key :
                new String[] {
                    "spring.datasource.hikari.jdbc-url",
                    "spring.datasource.tomcat.url",
                    "spring.datasource.dbcp2.url",
                    "spring.datasource.jndi-name",
                    "spring.jpa.properties.hibernate.connection.url",
                    "spring.jpa.properties.jakarta.persistence.jdbc.url"
                }) {
            String override = environment.getProperty(key, "");
            if (!override.isBlank() && !override.equals(url)) {
                throw new IllegalStateException("Conflicting datasource configuration: " + key);
            }
        }
        if (isolatedMemory) {
            return;
        }
        for (String key :
                new String[] {
                    "spring.jpa.hibernate.ddl-auto", "spring.jpa.properties.hibernate.hbm2ddl.auto"
                }) {
            if (!Set.of("none", "validate").contains(environment.getProperty(key, "none"))) {
                throw new IllegalStateException(
                        "Shared databases allow only none/validate schema actions: " + key);
            }
        }
        for (String key :
                new String[] {
                    "spring.jpa.properties.jakarta.persistence.schema-generation.database.action",
                    "spring.jpa.properties.javax.persistence.schema-generation.database.action"
                }) {
            if (!"none".equals(environment.getProperty(key, "none"))) {
                throw new IllegalStateException(
                        "Shared database schema generation is forbidden: " + key);
            }
        }
        boolean migration = migrationAuthorized(environment, url);
        if (!"never".equals(environment.getProperty("spring.sql.init.mode", "embedded"))
                || (environment.getProperty("spring.flyway.enabled", Boolean.class, true)
                        && !migration)
                || environment.getProperty("spring.liquibase.enabled", Boolean.class, true)
                || (environment.getProperty("sporthub.seed.enabled", Boolean.class, false)
                        && !migration)) {
            throw new IllegalStateException(
                    "Non-memory startup writes require the explicit verified migration profile; SQL init/Liquibase remain forbidden");
        }
        if (environment.getProperty("sporthub.payment.mock-enabled", Boolean.class, false)
                && !isolatedMysqlTest(environment, url)) {
            throw new IllegalStateException(
                    "Mock payments require isolated H2 or an explicitly opted-in local MySQL test schema");
        }
    }

    private static boolean migrationAuthorized(Environment environment, String url) {
        if (PortableDevelopmentGuard.active(environment)) {
            PortableDevelopmentGuard.configured(environment);

            return true;
        }
        if (!environment.acceptsProfiles(org.springframework.core.env.Profiles.of("migrate"))
                || !environment.getProperty("sporthub.migration.enabled", Boolean.class, false))
            return false;
        String schema = environment.getProperty("sporthub.migration.schema", "");
        String server = environment.getProperty("sporthub.migration.server-uuid", "");
        if (!schema.matches("[A-Za-z0-9_]+")
                || !server.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
                || !schema.equals(FreshE2eGuard.authorizedSchema(url))) {
            throw new IllegalStateException(
                    "Migration requires an exact expected schema and server UUID");
        }
        return true;
    }

    private static boolean isolatedMysqlTest(Environment environment, String url) {
        String schema = environment.getProperty("sporthub.mysql-test.schema", "");
        if (!environment.getProperty("sporthub.mysql-test.enabled", Boolean.class, false)
                || !schema.matches("sporthub_j2ee_test_[a-z0-9_]{1,40}")) {
            return false;
        }
        String base = "jdbc:mysql://(?:localhost|127\\.0\\.0\\.1):[0-9]{1,5}/" + schema;
        if (!url.matches(base + "(?:\\?[A-Za-z0-9_=/&:+.-]+)?")) return false;
        int query = url.indexOf('?');
        if (query < 0) return true;
        Set<String> seen = new java.util.HashSet<>();
        for (String parameter : url.substring(query + 1).split("&", -1)) {
            String[] parts = parameter.split("=", -1);
            if (parts.length != 2 || !seen.add(parts[0])) return false;
            boolean allowed =
                    switch (parts[0]) {
                        case "useSSL" -> "false".equals(parts[1]);
                        case "allowPublicKeyRetrieval" ->
                                Set.of("true", "false").contains(parts[1]);
                        case "serverTimezone" ->
                                Set.of("Asia/Ho_Chi_Minh", "UTC").contains(parts[1]);
                        case "characterEncoding" -> "UTF-8".equals(parts[1]);
                        default -> false;
                    };
            if (!allowed) return false;
        }
        return true;
    }
}
