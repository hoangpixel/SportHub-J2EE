package com.sporthub.config;

import java.util.Map;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** One-shot DBA entry point. The server startup path never invokes it. */
public final class CloudSchemaUpgrade {
    private CloudSchemaUpgrade() {}

    public static void main(String[] args) {
        String stage = "INPUT";
        try {
            var env = System.getenv();
            var target = target(args, env);
            var password = env.getOrDefault("SPORTHUB_UPGRADE_PASSWORD", "");
            CloudRuntime.require(!password.isBlank(), "UPGRADE_PASSWORD_REQUIRED");
            var ds = new DriverManagerDataSource(target.url(), target.user(), password);
            var jdbc = new JdbcTemplate(ds);
            stage = "PREFLIGHT";
            try (var connection = ds.getConnection()) {
                LocalDevelopmentV11Upgrade.verifyMigrationConnection(connection, target);
            }
            var before = LocalDevelopmentV11Upgrade.history(jdbc);
            CloudRuntime.require(before.size() == 24, "UPGRADE_REQUIRES_EXACT_V24_HISTORY");
            DevelopmentV13Bootstrap.history(CloudRuntime.sources(), before);
            CloudRuntime.require(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='booking_attendance'",
                    Integer.class) == 0, "ATTENDANCE_OBJECT_ALREADY_EXISTS");
            var flyway = RuntimeMigrationSelection.cloudFlyway(ds).callbacks(new Callback() {
                public String getCallbackName() { return "cloud-upgrade-exact-target"; }
                public boolean supports(Event event, Context context) { return event == Event.BEFORE_EACH_MIGRATE; }
                public boolean canHandleInTransaction(Event event, Context context) { return true; }
                public void handle(Event event, Context context) {
                    var migration = context.getMigrationInfo();
                    CloudRuntime.require(migration != null && BookingAttendanceMigration.SCRIPT.equals(migration.getScript())
                            && "25".equals(migration.getVersion().getVersion()), "UNEXPECTED_CLOUD_MIGRATION");
                    LocalDevelopmentV11Upgrade.verifyMigrationConnection(context.getConnection(), target);
                }
            }).load();
            var pending = flyway.info().pending();
            CloudRuntime.require(pending.length == 1 && pending[0].getState() == MigrationState.PENDING
                    && BookingAttendanceMigration.SCRIPT.equals(pending[0].getScript())
                    && "25".equals(pending[0].getVersion().getVersion()), "EXACTLY_V25_MUST_BE_PENDING");
            stage = "MIGRATION";
            CloudRuntime.require(flyway.migrate().migrationsExecuted == 1, "EXPECTED_ONE_MIGRATION");
            stage = "POSTFLIGHT";
            CloudRuntime.verifyHistory(LocalDevelopmentV11Upgrade.history(jdbc));
            flyway.validate();
            System.out.println("CLOUD_V25_UPGRADE_PASS");
        } catch (Exception failure) {
            String state = "UNKNOWN";
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql && sql.getSQLState() != null
                        && sql.getSQLState().matches("[A-Z0-9]{5}")) {
                    state = sql.getSQLState();
                }
            }
            System.err.println("CLOUD_V25_UPGRADE_STOP stage=" + stage + " type="
                    + failure.getClass().getSimpleName() + " sqlState=" + state);
            System.exit(1);
        }
    }

    static TournamentResultSchemaVerifier.Target target(String[] args, Map<String,String> env) {
        var schema = env.getOrDefault("SPORTHUB_RUNTIME_SCHEMA", "");
        var uuid = env.getOrDefault("SPORTHUB_RUNTIME_SERVER_UUID", "");
        CloudRuntime.require(args.length == 3 && "V24_TO_V25".equals(args[0]) && schema.equals(args[1])
                && uuid.equals(args[2]) && schema.matches("sporthub_[a-z0-9_]{1,50}"), "UPGRADE_CONSENT_REQUIRED");
        var url = "jdbc:mysql://mysql:3306/" + schema
                + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&sslMode=DISABLED&allowPublicKeyRetrieval=true";
        return new TournamentResultSchemaVerifier.Target(schema, "sporthub_migrator", uuid,
                env.get("SPORTHUB_RUNTIME_MYSQL_VERSION"), 3306, url, "sporthub_migrator@%", 3306, true);
    }
}
