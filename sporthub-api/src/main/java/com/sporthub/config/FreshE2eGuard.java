package com.sporthub.config;

import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class FreshE2eGuard {
    private final DataSource dataSource;
    private final Environment env;

    public FreshE2eGuard(DataSource dataSource, Environment env) {
        this.dataSource = dataSource;
        this.env = env;
    }

    public static String authorizedSchema(String jdbc) {
        try {
            if (jdbc == null || !jdbc.startsWith("jdbc:mysql://"))
                throw new IllegalArgumentException();
            URI uri = URI.create(jdbc.substring(5));
            String schema = uri.getPath().substring(1);
            if (uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getFragment() != null
                    || !schema.matches("[A-Za-z0-9_]+")) throw new IllegalArgumentException();

            if (uri.getQuery() != null)
                for (String part : uri.getQuery().split("&")) {
                    String key = part.split("=", 2)[0].toLowerCase(java.util.Locale.ROOT);
                    if (!java.util.Set.of(
                                    "usessl",
                                    "allowpublickeyretrieval",
                                    "servertimezone",
                                    "sslmode",
                                    "characterencoding",
                                    "connectioncollation")
                            .contains(key)) throw new IllegalArgumentException();
                }
            return schema;
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                    "Database URL/target not authorized; no schema write allowed.");
        }
    }

    private boolean developmentProfile() {
        var active = env.getActiveProfiles();
        var profiles = Arrays.asList(active.length == 0 ? env.getDefaultProfiles() : active);
        return (profiles.contains("dev") || profiles.contains("local-e2e"))
                && !profiles.contains("prod")
                && !profiles.contains("production");
    }

    public void verify() {
        verify(false);
    }

    public void verify(boolean seeding) {
        if (PortableDevelopmentGuard.active(env)) {
            PortableDevelopmentGuard.connection(env, dataSource, false);
            return;
        }
        String jdbc = env.getProperty("spring.datasource.url");
        String schema = authorizedSchema(jdbc);
        if (env.containsProperty("spring.datasource.hikari.connection-init-sql"))
            throw new IllegalStateException("Connection initialization SQL is forbidden.");
        boolean dev = developmentProfile();
        if (!"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto")))
            throw new IllegalStateException("Hibernate validate is required.");
        if (seeding && !dev)
            throw new IllegalStateException(
                    "Development seeding is forbidden outside development.");
        if (seeding && !env.getProperty("spring.flyway.enabled", Boolean.class, true))
            throw new IllegalStateException("Development seeding requires Flyway initialization.");
        boolean migration =
                env.acceptsProfiles(org.springframework.core.env.Profiles.of("migrate"))
                        && env.getProperty("sporthub.migration.enabled", Boolean.class, false);
        if (migration
                && env.acceptsProfiles(
                        org.springframework.core.env.Profiles.of("prod", "production"))
                && !env.getProperty("app.migration.production-enabled", Boolean.class, false))
            throw new IllegalStateException(
                    "Production migration still requires explicit deployment opt-in.");
        if (!dev
                && !migration
                && !env.getProperty("app.migration.production-enabled", Boolean.class, false))
            throw new IllegalStateException(
                    "Non-development migration requires explicit deployment opt-in.");
        if (seeding && dev) LocalDevelopmentTargetGuard.verify(env, dataSource);
        try (Connection c = dataSource.getConnection()) {
            if (!jdbc.equals(c.getMetaData().getURL()) || !schema.equals(c.getCatalog()))
                throw new IllegalStateException(
                        "Effective JDBC connection differs from approved configuration.");
            if (migration) {
                String expectedSchema = env.getProperty("sporthub.migration.schema", "");
                String expectedServer = env.getProperty("sporthub.migration.server-uuid", "");
                try (var st = c.createStatement();
                        var rs = st.executeQuery("SELECT @@server_uuid")) {
                    if (!schema.equals(expectedSchema)
                            || expectedServer.isBlank()
                            || !rs.next()
                            || !expectedServer.equals(rs.getString(1)))
                        throw new IllegalStateException(
                                "Migration target identity differs from explicit expectation.");
                }
            }
            try (var st = c.createStatement();
                    var rs =
                            st.executeQuery(
                                    "SELECT @@foreign_key_checks,@@unique_checks,@@sql_mode")) {
                if (!rs.next()
                        || rs.getInt(1) != 1
                        || rs.getInt(2) != 1
                        || !(rs.getString(3).contains("STRICT_TRANS_TABLES")
                                || rs.getString(3).contains("STRICT_ALL_TABLES"))
                        || !rs.getString(3).contains("NO_ENGINE_SUBSTITUTION"))
                    throw new IllegalStateException("Database session safety gate failed.");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Database preflight failed; provider diagnostics withheld.");
        }
    }
}
