package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

public final class DevelopmentV13Bootstrap {
    public static final String ENABLED = "sporthub.development.auto-migrate-v13";
    public static final String VALIDATE_ONLY = "sporthub.development.v13-validate-only";

    private DevelopmentV13Bootstrap() {}

    public static boolean validSchema(String s) {
        return s != null
                && s.length() <= 64
                && !s.isBlank()
                && !s.endsWith(" ")
                && s.chars()
                        .allMatch(
                                c ->
                                        c > 31 && c < 65536 && c != 127 && c != '/' && c != '\\'
                                                && c != '.' && c != '`')
                && !Set.of("mysql", "information_schema", "performance_schema", "sys")
                        .contains(s.toLowerCase(Locale.ROOT));
    }

    public static boolean runtime(Environment env) {
        return enabled(env)
                && env.getProperty(
                        "sporthub.development.team-rank-runtime",
                        Boolean.class,
                        env.getProperty("TEAM_RANK_RUNTIME_ENABLED", Boolean.class, false));
    }

    static TournamentResultSchemaVerifier.Target runtimeTarget(Environment env, DataSource ds) {
        var query = new JdbcTemplate(ds);
        return installedTarget(query, identity(env, ds, query), sources(env));
    }

    static boolean venue(Environment env) {
        return env.getProperty(
                "sporthub.development.auto-migrate-v15",
                Boolean.class,
                env.getProperty("DB_AUTO_MIGRATE_V15", Boolean.class, false));
    }

    static int targetVersion(Environment env) {
        return venue(env)
                ? (BatchSchemaVerifier.enabled(env) ? SupportVisibilityMigration.VERSION : 22)
                : (BatchSchemaVerifier.enabled(env) ? 15 : 14);
    }

    static int target(Environment env) {
        return targetVersion(env);
    }

    public static boolean refundsAvailable(Environment env) {
        return CloudRuntime.active(env) || venue(env) && BatchSchemaVerifier.enabled(env)
                || env.matchesProfiles("test")
                        && env.getProperty("spring.datasource.url", "").startsWith("jdbc:h2:mem:")
                        && env.getProperty("sporthub.test.booking-refunds", Boolean.class, false);
    }

    public static boolean enabled(Environment env) {
        return legacy(env) || venue(env);
    }

    private static boolean legacy(Environment env) {
        return env.getProperty(
                ENABLED,
                Boolean.class,
                env.getProperty("DB_AUTO_MIGRATE_V13", Boolean.class, false));
    }

    static PortableDevelopmentGuard.Target configured(Environment env) {
        require(
                enabled(env)
                        && !(legacy(env) && venue(env))
                        && !DevelopmentAutoMigration.enabled(env)
                        && !LocalV12StartupTest.enabled(env)
                        && !LocalV12Application.enabled(env)
                        && !FreshLineageInstallationGate.requested(env)
                        && !env.containsProperty(RuntimeMigrationSelection.LINEAGE)
                        && !env.containsProperty(V12RolloutPreparation.OPERATION),
                "MODE_CONFLICT");
        var target = PortableDevelopmentGuard.configured(env);
        require(
                (venue(env)
                        ? (DevelopmentAutoMigration.allowedSchema(target.schema())
                                || "nhom14".equals(target.schema())
                                || target.schema().matches("sporthub_j2ee_test_shared_[a-z0-9]{8}"))
                        : validSchema(target.schema())),
                "DEDICATED_DEVELOPMENT_SCHEMA_REQUIRED");
        require(
                !"root".equalsIgnoreCase(env.getProperty("spring.datasource.username"))
                        || target.port() == 3306,
                "ROOT_REQUIRES_LOCAL_PORT_3306");
        require(
                !env.containsProperty("spring.flyway.target")
                        || Integer.toString(targetVersion(env))
                                .equals(env.getProperty("spring.flyway.target")),
                "TARGET_MUST_BE_" + targetVersion(env));
        require("never".equals(env.getProperty("spring.sql.init.mode")), "SQL_INIT_FORBIDDEN");
        for (String flag :
                List.of(
                        "sporthub.workflow.v2.enabled",
                        "sporthub.workflow.v2.rollout-approved",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.tournament.results.enabled",
                        "sporthub.tournament.results.rollout-approved",
                        "sporthub.development-demo.enabled"))
            require(
                    !env.getProperty(flag, Boolean.class, false),
                    "BUSINESS_WRITER_REQUIRES_SEPARATE_READINESS");
        return target;
    }

    static Map<String, byte[]> sources() {
        var sources = new LinkedHashMap<>(RuntimeMigrationSelection.repositorySources());
        require(
                sources.putIfAbsent(
                                RankTerminalSchemaVerifier.SCRIPT,
                                RankTerminalSchemaVerifier.source())
                        == null,
                "DUPLICATE_V13");
        require(
                sources.putIfAbsent(
                                SeasonTimeSchemaVerifier.SCRIPT, SeasonTimeSchemaVerifier.source())
                        == null,
                "DUPLICATE_V14");
        require(sources.size() == 14, "EXACT_FOURTEEN_SOURCES_REQUIRED");
        return Collections.unmodifiableMap(sources);
    }

    static Map<String, byte[]> sources(Environment env) {
        if (!venue(env)) {
            var all = new LinkedHashMap<>(sources());
            if (BatchSchemaVerifier.enabled(env))
                all.put(BatchSchemaVerifier.SCRIPT, BatchSchemaVerifier.source());
            return Collections.unmodifiableMap(all);
        }
        return integratedSources(BatchSchemaVerifier.enabled(env));
    }

    static Map<String, byte[]> integratedSources(boolean batch) {
        var all = new LinkedHashMap<>(sources());
        all.put(VenueMigration.SCRIPT, VenueMigration.source());
        all.put(OpenPlayMigration.SCRIPT, OpenPlayMigration.source());
        all.put(OpenPlayManagementMigration.SCRIPT, OpenPlayManagementMigration.source());
        all.put(TournamentOperationsMigration.SCRIPT, TournamentOperationsMigration.source());
        all.put(OpenPlayDirectGuestsMigration.SCRIPT, OpenPlayDirectGuestsMigration.source());
        all.put(ContractPaymentsMigration.SCRIPT, ContractPaymentsMigration.source());
        all.put(SalaryReceiptMigration.SCRIPT, SalaryReceiptMigration.source());
        all.put(TournamentImageMigration.SCRIPT, TournamentImageMigration.source());
        if (batch) {
            all.put(VenueBatchMigration.SCRIPT, VenueBatchMigration.source());
            all.put(BookingSchemaMigration.SCRIPT, BookingSchemaMigration.source());
            all.put(BookingAttendanceMigration.SCRIPT, BookingAttendanceMigration.source());
            all.put(RecurringBookingMigration.SCRIPT, RecurringBookingMigration.source());
            all.put(
                    RecurringBookingRequestMigration.SCRIPT,
                    RecurringBookingRequestMigration.source());
            all.put(BookingRefundRequestMigration.SCRIPT, BookingRefundRequestMigration.source());
            all.put(BookingRefundRequestMigration.TRANSFER_SCRIPT, BookingRefundRequestMigration.transferSource());
            all.put(SupportVisibilityMigration.SCRIPT, SupportVisibilityMigration.source());
        }
        return Collections.unmodifiableMap(all);
    }

    static void history(
            Map<String, byte[]> sources, List<SeasonRegistrationCandidate.Applied> rows) {
        if (sources.containsKey(SupportVisibilityMigration.SCRIPT)) {
            var prefix = new LinkedHashMap<>(sources);
            require(Arrays.equals(prefix.remove(SupportVisibilityMigration.SCRIPT),
                    SupportVisibilityMigration.source()), "SUPPORT_VISIBILITY_SOURCE_CHANGED");
            history(prefix, SupportVisibilityMigration.verifyTail(rows));
            return;
        }
        if (sources.containsKey(BookingRefundRequestMigration.TRANSFER_SCRIPT)) {
            require(rows.size() <= BookingRefundRequestMigration.CURRENT_VERSION, "UNEXPECTED_REFUND_HISTORY");
            var prefix = new LinkedHashMap<>(sources);
            require(Arrays.equals(prefix.remove(BookingRefundRequestMigration.TRANSFER_SCRIPT),
                    BookingRefundRequestMigration.transferSource()), "BOOKING_V29_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(BookingRefundRequestMigration.VERSION, rows.size())));
            if (rows.size() == BookingRefundRequestMigration.CURRENT_VERSION)
                BookingRefundRequestMigration.lastTransfer(rows.getLast());
            return;
        }
        if (sources.containsKey(BookingRefundRequestMigration.SCRIPT)) {
            require(rows.isEmpty() || rows.size() >= 14 && rows.size() <= BookingRefundRequestMigration.VERSION,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(Arrays.equals(prefix.remove(BookingRefundRequestMigration.SCRIPT),
                    BookingRefundRequestMigration.source()), "BOOKING_V28_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(27, rows.size())));
            if (rows.size() == BookingRefundRequestMigration.VERSION) BookingRefundRequestMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(RecurringBookingRequestMigration.SCRIPT)) {
            require(
                    rows.isEmpty()
                            || rows.size() >= 14
                                    && rows.size() <= RecurringBookingRequestMigration.VERSION,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(RecurringBookingRequestMigration.SCRIPT),
                            RecurringBookingRequestMigration.source()),
                    "BOOKING_V27_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(26, rows.size())));
            if (rows.size() == RecurringBookingRequestMigration.VERSION)
                RecurringBookingRequestMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(RecurringBookingMigration.SCRIPT)) {
            require(
                    rows.isEmpty()
                            || rows.size() >= 14
                                    && rows.size() <= RecurringBookingMigration.VERSION,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(RecurringBookingMigration.SCRIPT),
                            RecurringBookingMigration.source()),
                    "BOOKING_V26_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(25, rows.size())));
            if (rows.size() == RecurringBookingMigration.VERSION)
                RecurringBookingMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(BookingAttendanceMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 25,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(BookingAttendanceMigration.SCRIPT),
                            BookingAttendanceMigration.source()),
                    "BOOKING_V25_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(24, rows.size())));
            if (rows.size() == 25) BookingAttendanceMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(BookingSchemaMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 24,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(BookingSchemaMigration.SCRIPT),
                            BookingSchemaMigration.source()),
                    "BOOKING_V24_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(23, rows.size())));
            if (rows.size() == 24) BookingSchemaMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(VenueBatchMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 23,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(VenueBatchMigration.SCRIPT),
                            VenueBatchMigration.source()),
                    "V23_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(22, rows.size())));
            if (rows.size() == 23) VenueBatchMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(BatchSchemaVerifier.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() == 13 || rows.size() == 14 || rows.size() == 15,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(BatchSchemaVerifier.SCRIPT),
                            BatchSchemaVerifier.source()),
                    "BATCH_V15_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(14, rows.size())));
            if (rows.size() == 15)
                BatchSchemaVerifier.history(
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        rows);
            return;
        }
        if (sources.containsKey(TournamentImageMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 22,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(TournamentImageMigration.SCRIPT),
                            TournamentImageMigration.source()),
                    "V22_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(21, rows.size())));
            if (rows.size() == 22) TournamentImageMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(SalaryReceiptMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 21,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(SalaryReceiptMigration.SCRIPT),
                            SalaryReceiptMigration.source()),
                    "V21_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(20, rows.size())));
            if (rows.size() == 21) SalaryReceiptMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(ContractPaymentsMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 20,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(ContractPaymentsMigration.SCRIPT),
                            ContractPaymentsMigration.source()),
                    "V20_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(19, rows.size())));
            if (rows.size() == 20) ContractPaymentsMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(OpenPlayDirectGuestsMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 19,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(OpenPlayDirectGuestsMigration.SCRIPT),
                            OpenPlayDirectGuestsMigration.source()),
                    "V19_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(18, rows.size())));
            if (rows.size() == 19) OpenPlayDirectGuestsMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(TournamentOperationsMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 18,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(TournamentOperationsMigration.SCRIPT),
                            TournamentOperationsMigration.source()),
                    "V18_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(17, rows.size())));
            if (rows.size() == 18) TournamentOperationsMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(OpenPlayManagementMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() >= 14 && rows.size() <= 17,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(OpenPlayManagementMigration.SCRIPT),
                            OpenPlayManagementMigration.source()),
                    "V17_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(16, rows.size())));
            if (rows.size() == 17) OpenPlayManagementMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(OpenPlayMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() == 14 || rows.size() == 15 || rows.size() == 16,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(
                            prefix.remove(OpenPlayMigration.SCRIPT), OpenPlayMigration.source()),
                    "V16_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(15, rows.size())));
            if (rows.size() == 16) OpenPlayMigration.last(rows.getLast());
            return;
        }
        if (sources.containsKey(VenueMigration.SCRIPT)) {
            require(
                    rows.isEmpty() || rows.size() == 14 || rows.size() == 15,
                    "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            var prefix = new LinkedHashMap<>(sources);
            require(
                    Arrays.equals(prefix.remove(VenueMigration.SCRIPT), VenueMigration.source()),
                    "V15_SOURCE_CHANGED");
            history(prefix, rows.subList(0, Math.min(14, rows.size())));
            if (rows.size() == 15) VenueMigration.last(rows.getLast());
            return;
        }
        require(
                sources.keySet().equals(sources().keySet())
                        && sources.entrySet().stream()
                                .allMatch(
                                        e ->
                                                Arrays.equals(
                                                        e.getValue(), sources().get(e.getKey()))),
                "SOURCE_IDENTITY_CHANGED");
        require(
                rows.isEmpty() || rows.size() == 13 || rows.size() == 14,
                "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
        int i = 0;
        for (var entry : sources.entrySet()) {
            if (i == rows.size()) break;
            var row = rows.get(i++);
            require(
                    row.rank() == i
                            && Integer.toString(i).equals(row.version())
                            && entry.getKey().equals(row.script())
                            && row.success()
                            && "SQL".equals(row.type())
                            && row.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            entry.getKey(),
                                            new String(entry.getValue(), StandardCharsets.UTF_8)),
                    "HISTORY_CHECKSUM_OR_STATUS_MISMATCH");
        }
    }

    private static TournamentResultSchemaVerifier.Target identity(
            Environment env, DataSource ds, JdbcTemplate query) {
        var configured = configured(env);
        PortableDevelopmentGuard.connection(env, ds, false);
        var row = query.queryForMap(TournamentResultSchemaVerifier.IDENTITY);
        var target =
                new TournamentResultSchemaVerifier.Target(
                        configured.schema(),
                        env.getRequiredProperty("spring.datasource.username"),
                        WorkflowSchemaVerifier.text(row, "uuid"),
                        WorkflowSchemaVerifier.text(row, "version"),
                        configured.port(),
                        configured.url(),
                        WorkflowSchemaVerifier.text(row, "principal"));
        FreshLineageInstallationGate.identity(query, target);
        var grants = query.query("SHOW GRANTS FOR CURRENT_USER()", (r, n) -> r.getString(1));
        requireGrants(grants, target.schema(), target.user());

        return target;
    }

    static void requireGrants(List<String> grants, String schema, String user) {
        if (!"root".equals(user)) {
            require(
                    grants.stream().noneMatch(g -> g.contains("WITH GRANT OPTION")),
                    "GRANT_OPTION_FORBIDDEN");
            requireExactSchemaGrants(grants, schema);
        }
        PortableDevelopmentGuard.developmentPrivileges(grants, schema, "root".equals(user), true);
    }

    static TournamentResultSchemaVerifier.Target installedTarget(
            JdbcTemplate query, TournamentResultSchemaVerifier.Target target) {
        return installedTarget(query, target, sources());
    }

    private static TournamentResultSchemaVerifier.Target installedTarget(
            JdbcTemplate query,
            TournamentResultSchemaVerifier.Target target,
            Map<String, byte[]> sources) {
        if (!"root".equals(target.user())) return target;

        var rows = DevelopmentAutoMigration.history(query);
        history(sources, rows);
        require(!rows.isEmpty(), "COMPLETE_INSTALLED_HISTORY_REQUIRED");
        var views =
                query.queryForList(
                        "SELECT DEFINER FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='team_membership_schema_triggers'");
        require(views.size() == 1, "METADATA_VIEW_REQUIRED");
        return new TournamentResultSchemaVerifier.Target(
                target.schema(),
                target.user(),
                target.uuid(),
                target.version(),
                target.port(),
                target.url(),
                WorkflowSchemaVerifier.text(views.getFirst(), "DEFINER"),
                target.serverPort());
    }

    static void requireExactSchemaGrants(List<String> grants, String schema) {
        String exact = "`" + schema.replace("%", "\\%").replace("_", "\\_") + "`.*";
        for (String grant : grants) {
            if (grant.startsWith("GRANT USAGE ON *.* TO ") && !grant.contains("WITH GRANT OPTION"))
                continue;
            int on = grant.indexOf(" ON "), to = grant.indexOf(" TO ");
            require(
                    on > 0
                            && to > on
                            && exact.equals(grant.substring(on + 4, to))
                            && !grant.contains("WITH GRANT OPTION"),
                    "EXACT_ESCAPED_SCHEMA_GRANT_REQUIRED");
        }
    }

    public static void verifyInstalled(Environment env, DataSource ds) {
        var query = new JdbcTemplate(ds);
        var target = identity(env, ds, query);
        var sources = sources(env);
        var rows = DevelopmentAutoMigration.history(query);
        history(sources, rows);
        require(!rows.isEmpty(), "COMPLETE_INSTALLED_HISTORY_REQUIRED");
        verifyInstalled(env, query, target, sources, rows);
    }

    private static void verifyInstalled(
            Environment env, JdbcTemplate query, TournamentResultSchemaVerifier.Target target,
            Map<String, byte[]> sources, List<SeasonRegistrationCandidate.Applied> rows) {
        FreshLineageInstallationGate.developmentPrivileges(
                query, target, !verifiedRefundTail(env, sources, rows.size()));
        target = installedTarget(query, target, sources);
        TournamentUnrankedSchemaVerifier.verifyForward(
                query::queryForList,
                RuntimeMigrationSelection.sources(),
                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                target,
                new String(sources.get(RankTerminalSchemaVerifier.SCRIPT), StandardCharsets.UTF_8),
                rows.size() >= 14,
                venue(env) && rows.size() >= 15,
                !venue(env) && rows.size() == 15 || venue(env) && rows.size() >= 23);
        if (venue(env)) verifyVenueExtensions(query, rows.size());
    }

    // The pinned refund and support tail contains only CREATE TABLE and ALTER TABLE.
    // Session reads history/metadata and rechecks the migration connection before each script.
    static boolean verifiedRefundTail(Environment env, Map<String, byte[]> sources, int installed) {
        return env.matchesProfiles("dev & !runtime & !prod & !production & !migrate")
                && venue(env) && BatchSchemaVerifier.enabled(env)
                && targetVersion(env) == SupportVisibilityMigration.VERSION
                && installed >= RecurringBookingRequestMigration.VERSION
                && installed <= SupportVisibilityMigration.VERSION
                && sources.size() == SupportVisibilityMigration.VERSION
                && Arrays.equals(sources.get(BookingRefundRequestMigration.SCRIPT),
                        BookingRefundRequestMigration.source())
                && Arrays.equals(sources.get(BookingRefundRequestMigration.TRANSFER_SCRIPT),
                        BookingRefundRequestMigration.transferSource())
                && Arrays.equals(sources.get(SupportVisibilityMigration.SCRIPT),
                        SupportVisibilityMigration.source());
    }

    static void requireRefundPending(MigrationInfo[] pending, int installed, Map<String, byte[]> sources) {
        var suffix = List.of(BookingRefundRequestMigration.SCRIPT, BookingRefundRequestMigration.TRANSFER_SCRIPT,
                SupportVisibilityMigration.SCRIPT);
        require(installed >= RecurringBookingRequestMigration.VERSION && installed < SupportVisibilityMigration.VERSION,
                "REFUND_BASELINE_REQUIRED");
        require(pending.length == SupportVisibilityMigration.VERSION - installed,
                "REFUND_PENDING_COUNT_CHANGED");
        for (int index = 0; index < pending.length; index++) {
            int version = installed + index + 1;
            var row = pending[index];
            String script = suffix.get(version - BookingRefundRequestMigration.VERSION);
            require(row.getVersion() != null
                            && Integer.toString(version).equals(row.getVersion().getVersion())
                            && script.equals(row.getScript())
                            && row.getState() == MigrationState.PENDING
                            && Objects.equals(row.getChecksum(), MembershipMigrationManifest.checksum(
                                    script, new String(sources.get(script), StandardCharsets.UTF_8))),
                    "REFUND_PENDING_SOURCE_CHANGED");
        }
    }

    static void verifyVenueExtensions(JdbcTemplate query, int version) {
        if (version >= 15) VenueOperationsSchemaVerifier.verify(query);
        if (version >= 16) OpenPlayMigration.verify(query);
        if (version >= 17) OpenPlayManagementMigration.verify(query);
        if (version >= 18) TournamentOperationsMigration.verify(query);
        if (version >= 19) OpenPlayDirectGuestsMigration.verify(query);
        if (version >= 20) ContractPaymentsMigration.verify(query);
        if (version >= 21) SalaryReceiptMigration.verify(query);
        if (version >= 22) TournamentImageMigration.verify(query);
    }

    static void execute(Environment env, DataSource ds, Flyway flyway, AtomicBoolean attempted) {
        require(attempted.compareAndSet(false, true), "ATTEMPT_USED_STOP_WITHOUT_RETRY");
        String stage = "CONFIGURATION";
        try {
            int version = targetVersion(env);
            configured(env);
            var c = flyway.getConfiguration();
            RuntimeMigrationSelection.requireSelection(env, c);
            require(
                    c.getDataSource() == ds
                            && c.isCleanDisabled()
                            && !c.isBaselineOnMigrate()
                            && !c.isCreateSchemas()
                            && !c.isOutOfOrder()
                            && c.isValidateOnMigrate()
                            && !c.isSkipExecutingMigrations()
                            && !c.isMixed()
                            && !c.isGroup()
                            && (c.getInitSql() == null || c.getInitSql().isBlank())
                            && (c.getCherryPick() == null || c.getCherryPick().length == 0)
                            && c.getSchemas().length == 0
                            && c.getDefaultSchema() == null
                            && "flyway_schema_history".equals(c.getTable())
                            && c.getTarget() != null
                            && Integer.toString(version).equals(c.getTarget().getVersion())
                            && c.getLocations().length == 1
                            && "classpath:db/migration".equals(c.getLocations()[0].getDescriptor())
                            && c.getIgnoreMigrationPatterns().length == 0
                            && c.getConnectRetries() == 0
                            && c.getLockRetryCount() == 0
                            && !env.containsProperty("spring.flyway.ignore-migration-patterns"),
                    "FLYWAY_CONFIGURATION_CHANGED");
            stage = "IDENTITY";
            var query = new JdbcTemplate(ds);
            var target = identity(env, ds, query);
            var sources = sources(env);
            stage = "HISTORY";
            var rows = DevelopmentAutoMigration.history(query);
            history(sources, rows);
            if (!rows.isEmpty()) {
                stage = "VERIFY_INSTALLED";
                verifyInstalled(env, query, target, sources, rows);
                if (validateIfComplete(flyway, rows.size(), version)) return;
                require(
                        !env.getProperty(VALIDATE_ONLY, Boolean.class, false),
                        "VALIDATE_ONLY_BLOCKS_V" + version + "_UPGRADE");
                if (verifiedRefundTail(env, sources, rows.size()))
                    requireRefundPending(flyway.info().pending(), rows.size(), sources);
                target = installedTarget(query, target, sources);
                FreshLineageInstallationGate.identity(query, target);
                ((Session) c.getCallbacks()[0]).bind(target, rows.size() + 1);
                stage = "UPGRADE_V" + version;
                require(
                        flyway.migrate().migrationsExecuted == version - rows.size(),
                        "EXACT_FORWARD_V" + version + "_REQUIRED");
                verifyInstalled(env, ds);
                require(
                        DevelopmentAutoMigration.history(query).size() == version,
                        "INCOMPLETE_V" + version);
                flyway.validate();
                return;
            }
            require(
                    !env.getProperty(VALIDATE_ONLY, Boolean.class, false),
                    "VALIDATE_ONLY_REQUIRES_INSTALLED_HISTORY");
            FreshLineageInstallationGate.privileges(query, target);
            stage = "EMPTY_SCHEMA";
            FreshLineageInstallationGate.empty(query);
            stage = "SOURCE_INVENTORY";
            var inventory = flyway.info().all();
            require(
                    inventory.length == version && flyway.info().applied().length == 0,
                    "SOURCE_INVENTORY_CHANGED");
            int i = 0;
            for (var e : sources.entrySet()) {
                var row = inventory[i++];
                require(
                        row.getVersion() != null
                                && Integer.toString(i).equals(row.getVersion().getVersion())
                                && e.getKey().equals(row.getScript())
                                && row.getState() == MigrationState.PENDING
                                && Objects.equals(
                                        row.getChecksum(),
                                        MembershipMigrationManifest.checksum(
                                                e.getKey(),
                                                new String(e.getValue(), StandardCharsets.UTF_8))),
                        "PENDING_SOURCE_CHANGED");
            }
            FreshLineageInstallationGate.identity(query, target);
            FreshLineageInstallationGate.empty(query);
            ((Session) c.getCallbacks()[0]).bind(target, 1);
            stage = "MIGRATE";
            require(flyway.migrate().migrationsExecuted == version, "MIGRATION_COUNT_MISMATCH");
            stage = "VERIFY_V" + version;
            verifyInstalled(env, ds);
            flyway.validate();
        } catch (RuntimeException failure) {
            throw FreshLineageInstallationGate.diagnostic(
                    (venue(env) ? "DEV_V15_" : "DEV_V13_") + stage, failure);
        }
    }

    static Callback callback(Environment env) {
        configured(env);
        return new Session();
    }

    static boolean validateIfComplete(Flyway flyway, int installed) {
        return validateIfComplete(flyway, installed, 14);
    }

    static boolean validateIfComplete(Flyway flyway, int installed, int target) {
        require(
                installed == target - 1
                        || installed == target
                        || target >= 16
                                && target <= SupportVisibilityMigration.VERSION
                                && installed >= 14
                                && installed < target,
                "COMPLETE_INSTALLED_HISTORY_REQUIRED");
        if (installed < target) return false;
        flyway.validate();
        return true;
    }

    static boolean callbackMatches(Callback[] callbacks) {
        return callbacks.length == 1 && callbacks[0] instanceof Session;
    }

    private static final class Session implements Callback {
        private TournamentResultSchemaVerifier.Target target;
        private int next = 1;

        void bind(TournamentResultSchemaVerifier.Target value, int first) {
            require(target == null, "SESSION_ALREADY_BOUND");
            target = value;
            next = first;
        }

        public String getCallbackName() {
            return "team-dev-v13-verified-session";
        }

        public boolean supports(Event event, Context c) {
            return event == Event.BEFORE_EACH_MIGRATE;
        }

        public boolean canHandleInTransaction(Event event, Context c) {
            return true;
        }

        public void handle(Event event, Context c) {
            require(
                    target != null
                            && c.getMigrationInfo() != null
                            && Integer.toString(next)
                                    .equals(c.getMigrationInfo().getVersion().getVersion()),
                    "MIGRATION_SESSION_OR_ORDER_CHANGED");
            LocalDevelopmentV11Upgrade.verifyMigrationConnection(c.getConnection(), target);
            var query =
                    new JdbcTemplate(
                            new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                                    c.getConnection(), true));
            if (next == 12)
                TournamentResultSchemaVerifier.verify(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.sources()
                                .get(TournamentResultSchemaVerifier.SCRIPT),
                        target);
            if (next == 13)
                TournamentUnrankedSchemaVerifier.verify(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target);
            if (next == 14)
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8));
            if (next == 15)
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true);
            if (next == 16) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
            }
            if (next == 17) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
            }
            if (next == 18) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
            }
            if (next == 19) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
            }
            if (next == 20) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
                OpenPlayDirectGuestsMigration.verify(query);
            }
            if (next == 21) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
                OpenPlayDirectGuestsMigration.verify(query);
                ContractPaymentsMigration.verify(query);
            }
            if (next >= 24 && next <= SupportVisibilityMigration.VERSION) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
                OpenPlayDirectGuestsMigration.verify(query);
                ContractPaymentsMigration.verify(query);
                SalaryReceiptMigration.verify(query);
                TournamentImageMigration.verify(query);
            }
            if (next == 23) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
                OpenPlayDirectGuestsMigration.verify(query);
                ContractPaymentsMigration.verify(query);
                SalaryReceiptMigration.verify(query);
                TournamentImageMigration.verify(query);
            }
            if (next == 22) {
                TournamentUnrankedSchemaVerifier.verifyForward(
                        query::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target,
                        new String(RankTerminalSchemaVerifier.source(), StandardCharsets.UTF_8),
                        true,
                        true);
                VenueOperationsSchemaVerifier.verify(query);
                OpenPlayMigration.verify(query);
                OpenPlayManagementMigration.verify(query);
                TournamentOperationsMigration.verify(query);
                OpenPlayDirectGuestsMigration.verify(query);
                ContractPaymentsMigration.verify(query);
                SalaryReceiptMigration.verify(query);
            }
            next++;
        }
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw new IllegalStateException("DEV_V13:" + code);
    }
}
