package com.sporthub.config;

import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.api.MigrationInfo;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class SafeFlywayConfiguration {
    public static final String V5_CONSENT = "APPLY_MEMBERSHIP_V5_ON_SPORT_HUB_DEMO_ACCEPTANCE_2026";

    private static boolean deployV5(Environment env) {
        String value = env.getProperty("sporthub.team.membership.migration-consent");
        if (value == null) return false;
        if (!V5_CONSENT.equals(value))
            throw new IllegalStateException("Invalid Membership migration consent");
        if (!MembershipMigrationManifest.SHA256.equals(
                        env.getProperty("sporthub.team.membership.approved-migration-sha256"))
                || !LocalDevelopmentTargetGuard.SCHEMA.equals(
                        env.getProperty("sporthub.team.membership.migration-approved-schema"))
                || !LocalDevelopmentTargetGuard.SERVER_UUID.equals(
                        env.getProperty("sporthub.team.membership.migration-approved-server-uuid"))
                || !LocalDevelopmentTargetGuard.isLocal(env)
                || env.getProperty("sporthub.team.membership.enabled", Boolean.class, false)
                || env.getProperty(
                        "sporthub.team.membership.rollout-approved", Boolean.class, false))
            throw new IllegalStateException(
                    "V5 migration requires exact explicit development approval with runtime OFF");
        return true;
    }

    @Bean
    FlywayConfigurationCustomizer membershipMigrationTarget(Environment env) {
        return config -> {
            if (BookingParityMigration.enabled(env)) {
                BookingParityMigration.customize(env, config);
                return;
            }
            RuntimeMigrationSelection.customize(env, config);
            String target =
                    DevelopmentV13Bootstrap.enabled(env)
                            ? Integer.toString(DevelopmentV13Bootstrap.targetVersion(env))
                            : RankTerminalSchemaVerifier.enabled(env)
                                    ? "13"
                                    : LocalV12Application.enabled(env)
                                                    || LocalV12StartupTest.enabled(env)
                                            ? "12"
                                            : DevelopmentAutoMigration.enabled(env)
                                                            || FreshLineageInstallationGate
                                                                    .requested(env)
                                                    ? "11"
                                                    : RuntimeMigrationSelection.acceptedTen(env)
                                                            ? "10"
                                                            : PortableDevelopmentGuard.active(env)
                                                                    ? ("7"
                                                                                    .equals(
                                                                                            env
                                                                                                    .getProperty(
                                                                                                            "spring.flyway.target"))
                                                                            ? "7"
                                                                            : "6")
                                                                    : deployV5(env)
                                                                                    || env
                                                                                            .getProperty(
                                                                                                    "sporthub.team.membership.rollout-approved",
                                                                                                    Boolean
                                                                                                            .class,
                                                                                                    false)
                                                                            ? "5"
                                                                            : "4";
            if (env.containsProperty("spring.flyway.target")
                    && !target.equals(env.getProperty("spring.flyway.target")))
                throw new IllegalStateException(
                        "Flyway target conflicts with approved migration scope");
            config.target(target);
        };
    }

    @Bean
    static org.springframework.beans.factory.config.BeanFactoryPostProcessor
            localTargetConfiguration(Environment env) {
        return beans -> {
            if (BookingParityMigration.enabled(env)) {
                BookingParityMigration.configured(env);
                return;
            }
            RuntimeMigrationSelection.acceptedTen(env);
            if (PortableDevelopmentGuard.active(env)) {
                PortableDevelopmentGuard.configured(env);
                return;
            }
            if (LocalDevelopmentTargetGuard.isLocal(env))
                LocalDevelopmentTargetGuard.configured(env);
            deployV5(env);
        };
    }

    @Bean
    public FlywayMigrationStrategy safeMigrationStrategy(
            FreshE2eGuard guard, DataSource dataSource, Environment env) {
        var freshAttempted = new java.util.concurrent.atomic.AtomicBoolean();
        return flyway -> {
            if (BookingParityMigration.enabled(env)) {
                BookingParityMigration.execute(env, dataSource, guard, flyway);
                return;
            }
            RuntimeMigrationSelection.requireSelection(env, flyway.getConfiguration());
            if (DevelopmentV13Bootstrap.enabled(env)) {
                DevelopmentV13Bootstrap.execute(env, dataSource, flyway, freshAttempted);
                return;
            }
            if (LocalV12Application.enabled(env)) {
                LocalV12Application.validate(env, dataSource, flyway);
                return;
            }
            if (LocalV12StartupTest.enabled(env)) {
                LocalV12StartupTest.execute(env, dataSource, flyway, freshAttempted);
                return;
            }
            if (DevelopmentAutoMigration.enabled(env)) {
                DevelopmentAutoMigration.execute(env, dataSource, flyway, freshAttempted);
                return;
            }
            if (LocalDevelopmentV11Upgrade.requested(env)) {
                LocalDevelopmentV11Upgrade.execute(env, dataSource, flyway, freshAttempted);
                return;
            }
            if (FreshLineageInstallationGate.requested(env)) {
                FreshLineageInstallationGate.install(env, dataSource, flyway, freshAttempted);
                return;
            }
            if (RuntimeMigrationSelection.acceptedTen(env)) {
                RuntimeMigrationSelection.validateAccepted(env, dataSource, flyway);
                return;
            }
            if (PortableDevelopmentGuard.active(env)) {
                PortableDevelopmentGuard.migrate(env, dataSource, flyway);
                return;
            }
            var config = flyway.getConfiguration();
            boolean deploy = deployV5(env);
            boolean approvedRuntime =
                    env.getProperty(
                            "sporthub.team.membership.rollout-approved", Boolean.class, false);
            String target = deploy || approvedRuntime ? "5" : "4";
            if (config.getDataSource() != dataSource
                    || !config.isCleanDisabled()
                    || config.isBaselineOnMigrate()
                    || config.isCreateSchemas()
                    || config.isOutOfOrder()
                    || !config.isValidateOnMigrate()
                    || config.getSchemas().length != 0
                    || config.getDefaultSchema() != null
                    || !"flyway_schema_history".equals(config.getTable())
                    || config.getTarget() == null
                    || !target.equals(config.getTarget().getVersion())
                    || env.containsProperty("spring.flyway.url")
                    || env.containsProperty("spring.flyway.user")
                    || env.containsProperty("spring.flyway.password")
                    || env.containsProperty("spring.flyway.init-sqls")
                    || env.getProperty(
                            "spring.flyway.skip-executing-migrations", Boolean.class, false)
                    || config.getLocations().length != 1
                    || !"classpath:db/migration".equals(config.getLocations()[0].getDescriptor()))
                throw new IllegalStateException(
                        "Flyway must retain approved target, validation and shared datasource; clean/baseline/drift forbidden");

            var sources = RuntimeMigrationManifest.all(env);
            var inventory = flyway.info().all();
            requireInventory(inventory, sources);
            boolean local = LocalDevelopmentTargetGuard.isLocal(env);
            if (local) LocalDevelopmentTargetGuard.verify(env, dataSource);
            if (approvedRuntime) {
                guard.verify();
                TeamMembershipRuntimePrerequisites.verifyDatabase(env, dataSource);
                return;
            }
            var applied = flyway.info().applied();
            if (!deploy
                    && Arrays.stream(applied)
                            .anyMatch(
                                    m ->
                                            m.getVersion() == null
                                                    || m.getVersion()
                                                                    .compareTo(
                                                                            org.flywaydb.core.api
                                                                                    .MigrationVersion
                                                                                    .fromVersion(
                                                                                            "4"))
                                                            > 0))
                throw new IllegalStateException(
                        "Applied schema exceeds default V4; explicit Membership runtime approval required");
            if (deploy) {
                if (!local || applied.length != 4)
                    throw new IllegalStateException(
                            "V5 deployment requires existing exact V1-V4 history");
                requireApplied(applied, sources, 4);
                migrationPrivileges(dataSource);
                var pending = flyway.info().pending();
                if (pending.length != 1
                        || !MembershipMigrationManifest.SCRIPT.equals(pending[0].getScript()))
                    throw new IllegalStateException("Exactly V5 must be pending");
            }
            guard.verify();
            var result = flyway.migrate();
            if (deploy) {
                if (result.migrationsExecuted != 1)
                    throw new IllegalStateException(
                            "V5 execution count mismatch; STOP without retry");
                requireApplied(flyway.info().applied(), sources, 5);
            }
            if (local) flyway.validate();
        };
    }

    static void requireInventory(MigrationInfo[] migrations, SortedMap<String, String> sources) {
        RuntimeMigrationManifest.requireSources(sources);
        if (sources.size() != 7 || migrations.length != 7)
            throw new IllegalStateException("Exact V1-V7 source inventory required");
        int i = 0;
        for (var source : sources.entrySet()) {
            var migration = migrations[i++];
            if (migration.getVersion() == null
                    || !Integer.toString(i).equals(migration.getVersion().getVersion())
                    || !source.getKey().equals(migration.getScript())
                    || migration.getChecksum() == null
                    || migration.getChecksum()
                            != MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue()))
                throw new IllegalStateException("Migration source/history checksum mismatch");
        }
    }

    private static void requireApplied(
            MigrationInfo[] applied, SortedMap<String, String> sources, int count) {
        if (applied.length != count)
            throw new IllegalStateException("Unexpected applied migration history");
        int i = 0;
        for (var source : sources.entrySet()) {
            if (i == count) break;
            var migration = applied[i++];
            if (migration.getVersion() == null
                    || !Integer.toString(i).equals(migration.getVersion().getVersion())
                    || !source.getKey().equals(migration.getScript())
                    || migration.getChecksum() == null
                    || migration.getChecksum()
                            != MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue())
                    || !migration.getState().isApplied()
                    || migration.getState().isFailed())
                throw new IllegalStateException("Applied migration checksum/status mismatch");
        }
    }

    private static void migrationPrivileges(DataSource ds) {
        try (var c = ds.getConnection();
                var st = c.createStatement()) {
            try (var r =
                    st.executeQuery(
                            "SELECT CURRENT_USER(),CURRENT_ROLE(),@@mandatory_roles,@@partial_revokes,@@log_bin,@@log_bin_trust_function_creators")) {
                if (!r.next()
                        || r.getString(1).toLowerCase(Locale.ROOT).startsWith("root@")
                        || !r.getString(1).endsWith("@localhost")
                        || !"NONE".equals(r.getString(2))
                        || !Set.of("", "NONE").contains(r.getString(3))
                        || r.getInt(4) != 0
                        || r.getBoolean(5) && !r.getBoolean(6))
                    throw new IllegalStateException(
                            "Restricted migrator or trigger server prerequisites unavailable");
            }
            Set<String> required =
                    Set.of(
                            "CREATE",
                            "ALTER",
                            "INDEX",
                            "REFERENCES",
                            "SELECT",
                            "INSERT",
                            "TRIGGER",
                            "CREATE VIEW",
                            "SHOW VIEW");
            var actual = new HashSet<String>();
            boolean updateHistory = false;
            String tick = String.valueOf((char) 96), schema = LocalDevelopmentTargetGuard.SCHEMA;
            String scope =
                    tick + schema.replace("_", String.valueOf((char) 92) + "_") + tick + ".*";
            try (var rows = st.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (rows.next()) {
                    String grant = rows.getString(1);
                    if (grant.startsWith("GRANT USAGE ON *.* TO ")
                            && !grant.contains("WITH GRANT OPTION")) continue;
                    int on = grant.indexOf(" ON "), to = grant.indexOf(" TO ");
                    if (!grant.startsWith("GRANT ")
                            || on < 0
                            || to < on
                            || grant.contains("WITH GRANT OPTION"))
                        throw new IllegalStateException("Unverifiable migration grant");
                    var permissions =
                            new HashSet<>(Arrays.asList(grant.substring(6, on).split(", ")));
                    String object = grant.substring(on + 4, to);
                    if (object.equals(scope)) {
                        if (!required.containsAll(permissions))
                            throw new IllegalStateException("Excess migration privilege");
                        actual.addAll(permissions);
                    } else {
                        if (!object.equals(
                                        tick
                                                + schema
                                                + tick
                                                + "."
                                                + tick
                                                + "flyway_schema_history"
                                                + tick)
                                || !permissions.equals(Set.of("SELECT", "INSERT", "UPDATE")))
                            throw new IllegalStateException(
                                    "Migration grant outside approved scope");
                        updateHistory = true;
                    }
                }
            }
            if (!actual.equals(required) || !updateHistory)
                throw new IllegalStateException("Missing scoped migration privileges");
            try (var r =
                    st.executeQuery(
                            "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND TRIGGER_NAME LIKE 'tr_membership%'")) {
                if (!r.next() || r.getInt(1) != 0)
                    throw new IllegalStateException(
                            "V5 triggers already exist; STOP without repair");
            }
            try (var r =
                    st.executeQuery(
                            "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('team_members','team_membership_audits','team_membership_schema_triggers')")) {
                if (!r.next() || r.getInt(1) != 0)
                    throw new IllegalStateException(
                            "V5 objects already exist; STOP without repair");
            }
        } catch (SQLException failure) {
            throw new IllegalStateException(
                    "V5 migration preflight failed; provider details withheld", failure);
        }
    }
}
