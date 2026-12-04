package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import org.springframework.core.env.Environment;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class BatchSchemaVerifier {
    public static final String SCRIPT = "V15__shared_spring_batch.sql";
    public static final String SHA =
            "f786dd2955dafdef8f9c1f9ef1536c00493b3477e9dab1d12430e647f97eefeb";

    public static boolean enabled(Environment env) {
        return env.getProperty("sporthub.batch.enabled", Boolean.class, false);
    }

    public static void verifyInstalled(Environment env, javax.sql.DataSource ds) {
        require(enabled(env) && CloudRuntime.team(env));
        if (CloudRuntime.active(env)) {
            CloudRuntime.verifyInstalled(env, ds);
            return;
        }
        DevelopmentV13Bootstrap.verifyInstalled(env, ds);
        require(
                new org.springframework.jdbc.core.JdbcTemplate(ds)
                                .queryForObject(
                                        "SELECT COUNT(*) FROM flyway_schema_history", Long.class)
                        == DevelopmentV13Bootstrap.targetVersion(env));
    }

    public static byte[] source() {
        try (var in = BatchSchemaVerifier.class.getResourceAsStream("/db/batch/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("V15_SOURCE_IDENTITY_REQUIRED");
        }
    }

    static WorkflowSchemaModel model() {
        String sql =
                new String(source(), StandardCharsets.UTF_8).replaceAll("(?m)--[^\\r\\n]*", "");

        sql =
                sql.replaceAll(
                        "(?im)^(\\s*)(\\w+) (BIGINT)\\s+NOT NULL PRIMARY KEY\\s*([,]?)",
                        "$1$2 $3 NOT NULL, PRIMARY KEY ($2)$4");
        sql =
                sql.replaceAll(
                        "(?im)^(\\s*)(\\w+) (BIGINT|DATETIME\\(6\\)|TEXT|VARCHAR\\(\\d+\\))\\s*([,]?)$",
                        "$1$2 $3 NULL$4");
        sql =
                sql.replaceAll("(?i)constraint ", "CONSTRAINT ")
                        .replaceAll("(?i) foreign key\\s*\\(", " FOREIGN KEY (")
                        .replaceAll(
                                "(?i)references (\\w+)\\(([^)]+)\\)",
                                "REFERENCES $1($2) ON UPDATE RESTRICT ON DELETE RESTRICT")
                        .replaceAll("(?i) unique ", " UNIQUE ");
        sql = sql.replaceAll("\\s+", " ");
        return WorkflowSchemaModel.extension(new TreeMap<>(), sql);
    }

    static WorkflowSchemaModel installedModel(Function<String, List<Map<String, Object>>> query) {
        var rows = query.apply("SELECT @@lower_case_table_names AS lower_case_tables");
        require(rows.size() == 1);
        long mode = WorkflowSchemaVerifier.number(rows.getFirst(), "lower_case_tables");
        require(mode == 0 || mode == 1);
        var batch = model();
        if (mode == 1) {
            var renamed = new LinkedHashMap<String, WorkflowSchemaModel.Table>();
            for (var e : batch.tables.entrySet()) {
                var table = e.getValue();
                table.fks.replaceAll(
                        (key, fk) ->
                                new WorkflowSchemaModel.ForeignKey(
                                        fk.columns(),
                                        fk.parent().toLowerCase(Locale.ROOT),
                                        fk.parentColumns()));
                renamed.put(e.getKey().toLowerCase(Locale.ROOT), table);
            }
            batch.tables.clear();
            batch.tables.putAll(renamed);
        }
        return batch;
    }

    static void extend(
            TournamentResultSchemaModel expected,
            Function<String, List<Map<String, Object>>> query) {
        var batch = installedModel(query);
        require(batch.tables.size() == 11);
        for (var e : batch.tables.entrySet()) {
            require(!expected.model.tables.containsKey(e.getKey()));
            expected.model.tables.put(e.getKey(), e.getValue());
        }
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> facts) {
        require(facts.size() == 15);
        SeasonTimeSchemaVerifier.history(eleven, twelve, facts.subList(0, 14));
        var last = facts.getLast();
        require(
                last.rank() == 15
                        && "15".equals(last.version())
                        && SCRIPT.equals(last.script())
                        && last.success()
                        && "SQL".equals(last.type())
                        && last.checksum()
                                == MembershipMigrationManifest.checksum(
                                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }

    static void storage(Function<String, List<Map<String, Object>>> query) {
        for (var name : model().tables.keySet()) {
            var rows =
                    query.apply(
                            "SELECT ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND LOWER(TABLE_NAME)='"
                                    + name.toLowerCase(Locale.ROOT)
                                    + "'");
            require(
                    rows.size() == 1
                            && "InnoDB"
                                    .equals(WorkflowSchemaVerifier.text(rows.getFirst(), "ENGINE"))
                            && "utf8mb4_0900_ai_ci"
                                    .equals(
                                            WorkflowSchemaVerifier.text(
                                                    rows.getFirst(), "TABLE_COLLATION")));
        }
        for (String name :
                List.of("BATCH_JOB_SEQ", "BATCH_JOB_EXECUTION_SEQ", "BATCH_STEP_EXECUTION_SEQ")) {
            var rows = query.apply("SELECT ID,UNIQUE_KEY FROM " + name);
            require(
                    rows.size() == 1
                            && WorkflowSchemaVerifier.number(rows.getFirst(), "ID") >= 0
                            && "0"
                                    .equals(
                                            WorkflowSchemaVerifier.text(
                                                    rows.getFirst(), "UNIQUE_KEY")));
        }
    }
}
