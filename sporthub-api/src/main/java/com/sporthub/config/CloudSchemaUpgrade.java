package com.sporthub.config;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

public final class CloudSchemaUpgrade {
    private static final List<String> SCRIPTS =
            List.of(
                    BookingAttendanceMigration.SCRIPT,
                    RecurringBookingMigration.SCRIPT,
                    RecurringBookingRequestMigration.SCRIPT,
                    BookingRefundRequestMigration.SCRIPT,
                    BookingRefundRequestMigration.TRANSFER_SCRIPT,
                    SupportVisibilityMigration.SCRIPT);

    private CloudSchemaUpgrade() {}

    static int baseline(String command) {
        return switch (command) {
            case "V24_TO_V28", "V24_TO_V29" -> 24;
            case "V25_TO_V28", "V25_TO_V29" -> 25;
            case "V27_TO_V28", "V27_TO_V29" -> 27;
            case "V28_TO_V29" -> 28;
            case "V29_TO_V30" -> 29;
            default -> throw new IllegalStateException("CLOUD_RUNTIME:UPGRADE_CONSENT_REQUIRED");
        };
    }

    private static boolean matches(org.flywaydb.core.api.MigrationInfo migration, int version) {
        return migration != null
                && migration.getVersion() != null
                && Integer.toString(version).equals(migration.getVersion().getVersion())
                && SCRIPTS.get(version - 25).equals(migration.getScript());
    }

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
            int baseline = baseline(args[0]);
            int destination = Integer.parseInt(args[0].substring(args[0].lastIndexOf('V') + 1));
            CloudRuntime.require(
                    before.size() == baseline, "UPGRADE_REQUIRES_EXACT_BASELINE_HISTORY");
            DevelopmentV13Bootstrap.history(CloudRuntime.sources(), before);
            requireShape(jdbc, baseline);
            int count = destination - baseline;
            var next = new AtomicInteger(baseline + 1);
            var flyway =
                    RuntimeMigrationSelection.cloudFlyway(ds, destination)
                            .callbacks(
                                    new Callback() {
                                        public String getCallbackName() {
                                            return "cloud-upgrade-exact-target";
                                        }

                                        public boolean supports(Event event, Context context) {
                                            return event == Event.BEFORE_EACH_MIGRATE;
                                        }

                                        public boolean canHandleInTransaction(
                                                Event event, Context context) {
                                            return true;
                                        }

                                        public void handle(Event event, Context context) {
                                            var migration = context.getMigrationInfo();
                                            int version = next.getAndIncrement();
                                            CloudRuntime.require(
                                                    version <= destination
                                                            && matches(migration, version),
                                                    "UNEXPECTED_CLOUD_MIGRATION");
                                            LocalDevelopmentV11Upgrade.verifyMigrationConnection(
                                                    context.getConnection(), target);
                                        }
                                    })
                            .load();
            var pending = flyway.info().pending();
            CloudRuntime.require(pending.length == count, "CLOUD_PENDING_COUNT_MISMATCH");
            for (int index = 0; index < count; index++) {
                CloudRuntime.require(
                        pending[index].getState() == MigrationState.PENDING
                                && matches(pending[index], baseline + index + 1),
                        "CLOUD_PENDING_SEQUENCE_MISMATCH");
            }
            stage = "MIGRATION";
            CloudRuntime.require(
                    flyway.migrate().migrationsExecuted == count
                            && next.get() == destination + 1,
                    "CLOUD_EXECUTED_SEQUENCE_MISMATCH");
            stage = "POSTFLIGHT";
            var after = LocalDevelopmentV11Upgrade.history(jdbc);
            CloudRuntime.require(after.size() == destination, "CLOUD_DESTINATION_HISTORY_MISMATCH");
            DevelopmentV13Bootstrap.history(CloudRuntime.sources(), after);
            requireShape(jdbc, destination);
            flyway.validate();
            System.out.println("CLOUD_V" + destination + "_UPGRADE_PASS");
        } catch (Exception failure) {
            String state = "UNKNOWN";
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql
                        && sql.getSQLState() != null
                        && sql.getSQLState().matches("[A-Z0-9]{5}")) {
                    state = sql.getSQLState();
                }
            }
            System.err.println(
                    "CLOUD_UPGRADE_STOP stage="
                            + stage
                            + " type="
                            + failure.getClass().getSimpleName()
                            + " sqlState="
                            + state);
            System.exit(1);
        }
    }

    private static void requireShape(JdbcTemplate jdbc, int version) {
        for (var entry :
                Map.of(
                                BookingAttendanceMigration.TABLE,
                                25,
                                RecurringBookingMigration.TABLE,
                                26,
                                RecurringBookingRequestMigration.TABLE,
                                27,
                                BookingRefundRequestMigration.TABLE,
                                28,
                                SupportVisibilityMigration.TABLE,
                                SupportVisibilityMigration.VERSION)
                        .entrySet()) {
            int expected = version >= entry.getValue() ? 1 : 0;
            CloudRuntime.require(
                    jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM information_schema.TABLES "
                                            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE' AND TABLE_NAME=?",
                                    Integer.class,
                                    entry.getKey())
                            == expected,
                    "UPGRADE_TABLE_STATE_MISMATCH");
        }
        int columns =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                                + "AND ((TABLE_NAME='courts' AND COLUMN_NAME IN ('recurring_enabled','recurring_discount_one',"
                                + "'recurring_discount_two','recurring_discount_three','recurring_min_sessions')) "
                                + "OR (TABLE_NAME IN ('bookings','payments') AND COLUMN_NAME='booking_group_id'))",
                        Integer.class);
        CloudRuntime.require(columns == (version >= 26 ? 7 : 0), "UPGRADE_COLUMN_STATE_MISMATCH");
        int transferColumns = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='booking_refund_requests'
                  AND COLUMN_NAME IN ('transfer_started_at','confirmed_by','transfer_workflow')
                """, Integer.class);
        CloudRuntime.require(transferColumns == (version >= 29 ? 3 : 0), "UPGRADE_REFUND_COLUMN_STATE_MISMATCH");
    }

    static TournamentResultSchemaVerifier.Target target(String[] args, Map<String, String> env) {
        var schema = env.getOrDefault("SPORTHUB_RUNTIME_SCHEMA", "");
        var uuid = env.getOrDefault("SPORTHUB_RUNTIME_SERVER_UUID", "");
        CloudRuntime.require(
                args.length == 3
                        && schema.equals(args[1])
                        && uuid.equals(args[2])
                        && schema.matches("sporthub_[a-z0-9_]{1,50}"),
                "UPGRADE_CONSENT_REQUIRED");
        baseline(args[0]);
        var url =
                "jdbc:mysql://mysql:3306/"
                        + schema
                        + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&sslMode=DISABLED&allowPublicKeyRetrieval=true";
        return new TournamentResultSchemaVerifier.Target(
                schema,
                "sporthub_migrator",
                uuid,
                env.get("SPORTHUB_RUNTIME_MYSQL_VERSION"),
                3306,
                url,
                "sporthub_migrator@%",
                3306,
                true);
    }
}
