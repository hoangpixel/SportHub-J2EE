package com.sporthub.config;

import java.net.URI;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;

public final class LocalDevelopmentTargetGuard {
    public static final String SCHEMA = "sporthub_demo_acceptance_2026";
    public static final String SERVER_UUID = "24841f12-98af-11f1-b17e-047c16aa0506";

    private LocalDevelopmentTargetGuard() {}

    public static boolean isLocal(Environment env) {
        var profiles =
                Arrays.asList(
                        env.getActiveProfiles().length == 0
                                ? env.getDefaultProfiles()
                                : env.getActiveProfiles());
        return profiles.contains("dev") || profiles.contains("local-e2e");
    }

    public static void configured(Environment env) {
        var profiles =
                Arrays.asList(
                        env.getActiveProfiles().length == 0
                                ? env.getDefaultProfiles()
                                : env.getActiveProfiles());
        if (!isLocal(env) || profiles.contains("prod") || profiles.contains("production"))
            throw blocked();
        if (!"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                || !env.getProperty("spring.flyway.enabled", Boolean.class, true)) throw blocked();
        String jdbc = env.getProperty("spring.datasource.url");
        try {
            if (!SCHEMA.equals(FreshE2eGuard.authorizedSchema(jdbc))) throw blocked();
            var uri = URI.create(jdbc.substring(5));
            if (!"localhost".equals(uri.getHost()) || uri.getPort() != 3306) throw blocked();
        } catch (RuntimeException invalid) {
            throw blocked();
        }
        for (String key :
                List.of(
                        "sporthub.rank.seasons.enabled",
                        "sporthub.rank.seasons.rollout-approved",
                        "app.demo-accounts.enabled"))
            if (env.getProperty(key, Boolean.class, false)) throw blocked();
        if (env.getProperty("sporthub.team.membership.enabled", Boolean.class, false)
                || env.getProperty(
                        "sporthub.team.membership.rollout-approved", Boolean.class, false))
            TeamMembershipRuntimePrerequisites.verify(env);
    }

    public static void verify(Environment env, DataSource datasource) {
        configured(env);
        try (var c = datasource.getConnection();
                var s = c.createStatement();
                var r =
                        s.executeQuery(
                                "SELECT VERSION(),@@port,@@server_uuid,DATABASE(),DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME "
                                        + "FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()")) {
            if (!env.getProperty("spring.datasource.url").equals(c.getMetaData().getURL())
                    || !r.next()
                    || !"8.0.46".equals(r.getString(1))
                    || r.getInt(2) != 3306
                    || !SERVER_UUID.equals(r.getString(3))
                    || !SCHEMA.equals(r.getString(4))
                    || !"utf8mb4".equals(r.getString(5))
                    || !"utf8mb4_0900_ai_ci".equals(r.getString(6))) throw blocked();
        } catch (SQLException failure) {
            throw blocked();
        }
    }

    private static IllegalStateException blocked() {
        return new IllegalStateException(
                "Local development bootstrap requires the approved isolated datasource; no default data written");
    }
}
