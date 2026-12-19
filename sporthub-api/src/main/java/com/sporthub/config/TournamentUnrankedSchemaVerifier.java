package com.sporthub.config;

import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class TournamentUnrankedSchemaVerifier {
    public static final String SCRIPT = "V12__unranked_match_workflow.sql";
    public static final String SHA =
            "dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da";
    static final Set<String> REPLACED =
            Set.of(
                    "tr_result_actual_insert",
                    "tr_result_qualification_insert",
                    "tr_result_effect_insert",
                    "tr_result_match_guard",
                    "tr_result_state_update",
                    "tr_result_receipt_insert",
                    "tr_result_participant_insert",
                    "tr_fair_play_report_insert");
    private static final String PREFIX = "sporthub.tournament.unranked.";

    private TournamentUnrankedSchemaVerifier() {}

    public static String source(Map<String, byte[]> eleven, byte[] bytes) {
        require(eleven != null && eleven.size() == 11);
        TournamentResultSchemaVerifier.source(
                eleven, eleven.get(TournamentResultSchemaVerifier.SCRIPT));
        require(bytes != null);
        String sql = new String(bytes, StandardCharsets.UTF_8);
        try {
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
        } catch (Exception invalid) {
            throw new IllegalStateException("V12_SOURCE_IDENTITY_REQUIRED");
        }
        require(!sql.contains("\r") && !sql.startsWith("\uFEFF") && sql.endsWith("\n"));
        var drops =
                Pattern.compile("(?m)^DROP TRIGGER (\\w+);")
                        .matcher(sql)
                        .results()
                        .map(m -> m.group(1))
                        .toList();
        var creates =
                Pattern.compile("(?m)^CREATE TRIGGER (\\w+)")
                        .matcher(sql)
                        .results()
                        .map(m -> m.group(1))
                        .toList();
        require(
                drops.size() == 8
                        && new HashSet<>(drops).equals(REPLACED)
                        && creates.size() == 9
                        && new HashSet<>(creates).size() == 9
                        && creates.containsAll(REPLACED)
                        && creates.contains("tr_unranked_mode_guard"));
        return sql;
    }

    public static void history(
            Map<String, byte[]> eleven,
            byte[] bytes,
            List<SeasonRegistrationCandidate.Applied> facts) {
        String sql = source(eleven, bytes);
        require(facts.size() == 12);
        TournamentResultSchemaVerifier.history(
                eleven, eleven.get(TournamentResultSchemaVerifier.SCRIPT), facts.subList(0, 11));
        var last = facts.getLast();
        require(
                last.rank() == 12
                        && last.version().equals("12")
                        && last.script().equals(SCRIPT)
                        && last.type().equals("SQL")
                        && last.success()
                        && last.checksum() == MembershipMigrationManifest.checksum(SCRIPT, sql));
    }

    static TournamentResultSchemaModel model(Map<String, byte[]> eleven, byte[] bytes) {
        String sql = source(eleven, bytes);
        var ten = new LinkedHashMap<>(TournamentResultSchemaVerifier.ordered(eleven));
        var nine = new LinkedHashMap<>(ten);
        byte[] v10 = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        var result =
                TournamentResultSchemaVerifier.model(
                        eleven, eleven.get(TournamentResultSchemaVerifier.SCRIPT));
        var workflow = new WorkflowSchemaModel(SeasonRegistrationCandidate.inventory(nine));
        var start = TournamentStartSchemaVerifier.model(nine, v10);
        var merged = new LinkedHashMap<>(workflow.tables);
        for (var extension : List.of(start, result.model))
            for (var e : extension.tables.entrySet()) {
                var old = merged.get(e.getKey());
                if (old == null) {
                    merged.put(e.getKey(), e.getValue());
                    continue;
                }
                old.columns.putAll(e.getValue().columns);
                old.keys.putAll(e.getValue().keys);
                old.fks.putAll(e.getValue().fks);
                old.checks.putAll(e.getValue().checks);
            }
        result.model.tables.clear();
        result.model.tables.putAll(merged);
        var check =
                Pattern.compile("(?s)ADD CONSTRAINT ck_match_season_provenance CHECK \\((.*?)\\);")
                        .matcher(sql);
        require(check.find());
        require(
                result.model
                                .tables
                                .get("matches")
                                .checks
                                .replace("ck_match_season_provenance", check.group(1))
                        != null);

        var installed = new LinkedHashMap<String, WorkflowSchemaModel.Trigger>();
        var scripts = new ArrayList<String>();
        ten.values().forEach(b -> scripts.add(new String(b, StandardCharsets.UTF_8)));
        scripts.add(
                new String(
                        eleven.get(TournamentResultSchemaVerifier.SCRIPT), StandardCharsets.UTF_8));
        scripts.add(sql);
        Pattern ops =
                Pattern.compile(
                        "(?is)CREATE TRIGGER (\\w+) BEFORE (INSERT|UPDATE|DELETE) ON (\\w+) FOR EACH ROW\\s*(?:FOLLOWS (\\w+)\\s*)?(.*?)\\$\\$|DROP TRIGGER (\\w+);");
        for (String script : scripts) {
            var m = ops.matcher(script);
            while (m.find()) {
                if (m.group(6) != null) {
                    require(installed.remove(m.group(6)) != null);
                    continue;
                }
                require(!installed.containsKey(m.group(1)));
                var group =
                        installed.values().stream()
                                .filter(
                                        t ->
                                                t.table().equals(m.group(3))
                                                        && t.event().equals(m.group(2)))
                                .toList();
                if (m.group(4) != null)
                    require(!group.isEmpty() && group.getLast().name().equals(m.group(4)));
                String body = m.group(5).strip();
                if (body.startsWith("SIGNAL "))
                    body = TournamentResultSchemaModel.singleStatement(body);
                installed.put(
                        m.group(1),
                        new WorkflowSchemaModel.Trigger(
                                m.group(1), m.group(3), m.group(2), body, group.size() + 1));
            }
        }
        result.model.triggers.clear();
        var orders = new HashMap<String, Integer>();
        for (var tr : installed.values()) {
            int order = orders.merge(tr.table() + ":" + tr.event(), 1, Integer::sum);
            if (result.model.tables.containsKey(tr.table()))
                result.model.triggers.add(
                        new WorkflowSchemaModel.Trigger(
                                tr.name(), tr.table(), tr.event(), tr.body(), order));
        }
        return result;
    }

    public static void verify(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] bytes,
            TournamentResultSchemaVerifier.Target target) {
        verifyForward(query, eleven, bytes, target, null);
    }

    static void verifyForward(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] bytes,
            TournamentResultSchemaVerifier.Target target,
            String terminal) {
        verifyForward(query, eleven, bytes, target, terminal, false);
    }

    static void verifyForward(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] bytes,
            TournamentResultSchemaVerifier.Target target,
            String terminal,
            boolean seasonTime) {
        verifyForward(query, eleven, bytes, target, terminal, seasonTime, false);
    }

    static void verifyForward(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] bytes,
            TournamentResultSchemaVerifier.Target target,
            String terminal,
            boolean seasonTime,
            boolean venue) {
        verifyForward(query, eleven, bytes, target, terminal, seasonTime, venue, false);
    }

    static void verifyForward(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> eleven,
            byte[] bytes,
            TournamentResultSchemaVerifier.Target target,
            String terminal,
            boolean seasonTime,
            boolean venue,
            boolean batch) {
        require(!batch || seasonTime && terminal != null);
        var expected = model(eleven, bytes);
        WorkflowSchemaModel extension =
                terminal == null ? null : RankTerminalSchemaVerifier.extend(expected, terminal);
        if (seasonTime) {
            require(terminal != null);
            SeasonTimeSchemaVerifier.extend(expected);
        }
        if (batch) BatchSchemaVerifier.extend(expected, query);
        TournamentResultSchemaVerifier.identity(
                query.apply(TournamentResultSchemaVerifier.IDENTITY), target);
        var charset =
                query.apply(
                        "SELECT DEFAULT_CHARACTER_SET_NAME AS charset,DEFAULT_COLLATION_NAME AS collation FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()");
        require(
                charset.size() == 1
                        && "utf8mb4"
                                .equals(WorkflowSchemaVerifier.text(charset.getFirst(), "charset"))
                        && "utf8mb4_0900_ai_ci"
                                .equals(
                                        WorkflowSchemaVerifier.text(
                                                charset.getFirst(), "collation")));
        var rows =
                query.apply(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        var facts =
                rows.stream()
                        .map(
                                r ->
                                        new SeasonRegistrationCandidate.Applied(
                                                (int)
                                                        WorkflowSchemaVerifier.number(
                                                                r, "installed_rank"),
                                                WorkflowSchemaVerifier.text(r, "version"),
                                                WorkflowSchemaVerifier.text(r, "script"),
                                                (int) WorkflowSchemaVerifier.number(r, "checksum"),
                                                WorkflowSchemaVerifier.number(r, "success") == 1,
                                                WorkflowSchemaVerifier.text(r, "type")))
                        .toList();
        if (venue) {
            require(seasonTime);
            if (batch) {
                if (facts.size() >= 24)
                    SupportVisibilityMigration.history(eleven, bytes, facts);
                else VenueBatchMigration.history(eleven, bytes, facts);
            } else VenueMigration.history(eleven, bytes, facts);
        } else if (batch) BatchSchemaVerifier.history(eleven, bytes, facts);
        else if (seasonTime) SeasonTimeSchemaVerifier.history(eleven, bytes, facts);
        else if (terminal == null) history(eleven, bytes, facts);
        else RankTerminalSchemaVerifier.history(eleven, bytes, facts);
        if (venue && batch && facts.size() >= 24) BookingSchemaMigration.extend(expected);
        if (venue && batch && facts.size() >= 25) BookingAttendanceMigration.extend(expected);
        if (venue && batch && facts.size() >= RecurringBookingMigration.VERSION)
            RecurringBookingMigration.extend(expected);
        if (venue && batch && facts.size() >= RecurringBookingRequestMigration.VERSION)
            RecurringBookingRequestMigration.extend(expected);
        if (venue && batch && facts.size() >= BookingRefundRequestMigration.VERSION)
            BookingRefundRequestMigration.extend(expected, facts.size());
        if (venue && batch && facts.size() >= SupportVisibilityMigration.VERSION)
            SupportVisibilityMigration.extend(expected);
        TournamentResultSchemaVerifier.verifyObjects(query, expected, target.schema());
        var names = new HashSet<>(expected.allTriggers);
        names.add("tr_unranked_mode_guard");
        if (extension != null) extension.triggers.forEach(t -> names.add(t.name()));
        if (venue && facts.size() >= 18) names.addAll(TournamentOperationsMigration.TRIGGERS);
        if (venue && facts.size() >= 21) names.addAll(SalaryReceiptMigration.TRIGGERS);
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        require(
                triggers.size() == names.size()
                        && triggers.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TRIGGER_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(names));
        for (var r : triggers)
            require(target.definer().equals(WorkflowSchemaVerifier.text(r, "DEFINER")));
        Set<String> tables = new HashSet<>();
        for (byte[] b : eleven.values()) {
            String s = new String(b, StandardCharsets.UTF_8).replace("`", "");
            Pattern.compile("(?i)CREATE TABLE (?:IF NOT EXISTS )?(\\w+)\\s*\\(")
                    .matcher(s)
                    .results()
                    .forEach(m -> tables.add(m.group(1)));
            Pattern.compile("(?i)CREATE SQL SECURITY DEFINER VIEW (\\w+)")
                    .matcher(s)
                    .results()
                    .forEach(m -> tables.add(m.group(1)));
        }
        tables.add("flyway_schema_history");
        if (extension != null) tables.addAll(extension.tables.keySet());
        if (venue) tables.addAll(VenueMigration.TABLES);
        if (venue && batch && facts.size() >= 24) tables.addAll(BookingSchemaMigration.TABLES);
        if (venue && batch && facts.size() >= 25) tables.add(BookingAttendanceMigration.TABLE);
        if (venue && batch && facts.size() >= RecurringBookingMigration.VERSION)
            tables.add(RecurringBookingMigration.TABLE);
        if (venue && batch && facts.size() >= RecurringBookingRequestMigration.VERSION)
            tables.add(RecurringBookingRequestMigration.TABLE);
        if (venue && batch && facts.size() >= BookingRefundRequestMigration.VERSION)
            tables.add(BookingRefundRequestMigration.TABLE);
        if (venue && batch && facts.size() >= SupportVisibilityMigration.VERSION)
            tables.add(SupportVisibilityMigration.TABLE);
        if (venue && facts.size() >= 18) tables.add(TournamentOperationsMigration.TABLE);
        if (venue && facts.size() >= 19) tables.add(OpenPlayDirectGuestsMigration.TABLE);
        if (venue && facts.size() >= 20) tables.add("contract_receiving_accounts");
        if (venue && facts.size() >= 21) tables.add(SalaryReceiptMigration.TABLE);
        if (venue && facts.size() >= 22) tables.add(TournamentImageMigration.TABLE);
        if (batch) {
            tables.addAll(BatchSchemaVerifier.installedModel(query).tables.keySet());
            BatchSchemaVerifier.storage(query);
        }
        if (target.installedRuntime()) tables.add(CloudRuntime.TRIGGER_VIEW);
        var actual =
                query.apply(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        require(
                actual.size() == tables.size()
                        && actual.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TABLE_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(tables));
        var base = new TreeMap<String, String>();
        eleven.forEach(
                (k, v) -> {
                    if (Integer.parseInt(k.substring(1, k.indexOf("__"))) <= 7)
                        base.put(k, new String(v, StandardCharsets.UTF_8));
                });
        WorkflowSchemaVerifier.verifyBase(
                q ->
                        q.equals(
                                        "SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                                ? rows.subList(0, 7)
                                : query.apply(q),
                base,
                target.schema(),
                target.user(),
                target.definer(),
                target.installedRuntime());
    }

    private static byte[] approved(Environment env) {
        require(
                demoApproved(env)
                        || env.getProperty(
                                        PREFIX + "schema-verification-approved",
                                        Boolean.class,
                                        false)
                                && SHA.equals(env.getProperty(PREFIX + "approved-v12-sha256")));
        try {
            byte[] runtime = RuntimeMigrationSelection.repositorySources().get(SCRIPT);
            if (env.containsProperty(PREFIX + "candidate-file")) {
                Path file =
                        Path.of(env.getRequiredProperty(PREFIX + "candidate-file")).toRealPath();
                require(
                        file.getFileName()
                                .toString()
                                .equals("V12__unranked_match_workflow.READY-FOR-REVIEW.sql"));
                require(Arrays.equals(runtime, Files.readAllBytes(file)));
            }
            return runtime.clone();
        } catch (Exception invalid) {
            throw new IllegalStateException("V12_APPROVED_SOURCE_REQUIRED");
        }
    }

    private static boolean demoApproved(Environment env) {
        return CloudRuntime.team(env)
                || RankDemoMode.enabled(env)
                        && env.getProperty(
                                "sporthub.development.rank-demo-matches", Boolean.class, false);
    }

    private static TournamentResultSchemaVerifier.Target target(Environment env, DataSource ds) {
        if (CloudRuntime.active(env)) return CloudRuntime.configured(env);
        if (DevelopmentV13Bootstrap.runtime(env)) {
            DevelopmentV13Bootstrap.configured(env);
            return DevelopmentV13Bootstrap.runtimeTarget(env, ds);
        }
        if (demoApproved(env)) {
            LocalV12Application.configured(env);
            return LocalV12Application.target(env);
        }
        return TournamentResultSchemaVerifier.approval(env);
    }

    public static Ready verifyUnit(
            Environment env, EntityManager em, JpaTransactionManager manager, DataSource ds) {
        var target = target(env, ds);
        var bytes = approved(env);
        var sources = RuntimeMigrationSelection.sources();
        source(sources, bytes);
        TournamentResultSchemaVerifier.unit(em, manager, ds);
        TournamentResultSchemaVerifier.production(
                em,
                manager,
                ds,
                target,
                q -> RankTerminalSchemaVerifier.verifySelected(env, q, sources, bytes, target));
        return new Ready(env, em, manager, ds, target);
    }

    public static final class Ready
            implements com.sporthub.service.JpaTournamentResultStore.InstalledSchema,
                    TournamentStartReadiness {
        private final Environment env;
        private final jakarta.persistence.EntityManagerFactory factory;
        private final JpaTransactionManager manager;
        private final DataSource ds;
        private final TournamentResultSchemaVerifier.Target target;
        private final EntityManager entityManager;

        private Ready(
                Environment env,
                EntityManager em,
                JpaTransactionManager manager,
                DataSource ds,
                TournamentResultSchemaVerifier.Target target) {
            this.env = env;
            this.entityManager = em;
            this.factory = em.getEntityManagerFactory();
            this.manager = manager;
            this.ds = ds;
            this.target = target;
        }

        @Override
        public void require(EntityManager em, JpaTransactionManager tx) {
            requireUnit(em, tx);
            byte[] bytes = approved(env);
            var sources = RuntimeMigrationSelection.sources();
            TournamentResultSchemaVerifier.production(
                    em,
                    manager,
                    ds,
                    target,
                    q -> RankTerminalSchemaVerifier.verifySelected(env, q, sources, bytes, target));
        }

        @Override
        public void requireReadSnapshot(EntityManager em, JpaTransactionManager tx) {
            requireUnit(em, tx);
            byte[] bytes = approved(env);
            var sources = RuntimeMigrationSelection.sources();
            TournamentResultSchemaVerifier.productionSnapshot(
                    em,
                    manager,
                    ds,
                    target,
                    q -> RankTerminalSchemaVerifier.verifySelected(env, q, sources, bytes, target));
        }

        @Override
        public void requireUnit(EntityManager em, JpaTransactionManager tx) {
            WorkflowSchemaModel.require(
                    em != null
                            && em.getEntityManagerFactory() == factory
                            && tx == manager
                            && tx.getDataSource() == ds
                            && target.equals(target(env, ds)));
        }

        @Override
        public void recheck() {
            require(entityManager, manager);
        }

        public boolean terminalDemo() {
            return RankTerminalSchemaVerifier.enabled(env);
        }
    }
}
