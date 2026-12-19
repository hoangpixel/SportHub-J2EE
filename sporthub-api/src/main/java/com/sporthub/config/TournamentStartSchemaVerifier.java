package com.sporthub.config;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import java.util.regex.Pattern;
import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class TournamentStartSchemaVerifier {
    public static final String SCRIPT = "V10__tournament_start.sql",
            SHA = "96ef6e4d811974c5de0a58ea20447f32b737b4a529ef1d4a4b9fbb1cf13f1503";

    private TournamentStartSchemaVerifier() {}

    public static String source(Map<String, byte[]> prefix, byte[] extension) {
        SeasonRegistrationCandidate.inventory(prefix);
        require(extension != null);
        String sql = new String(extension, StandardCharsets.UTF_8);
        require(!sql.contains("\r") && !sql.startsWith("\uFEFF") && sql.endsWith("\n"));
        try {
            require(MembershipMigrationManifest.sha(extension).equals(SHA));
        } catch (Exception e) {
            throw new IllegalStateException("START_CANDIDATE_REJECTED");
        }
        require(SeasonRegistrationCandidate.tables(sql).size() == 9);
        var names =
                Pattern.compile("(?m)^CREATE TRIGGER (\\w+) ")
                        .matcher(sql)
                        .results()
                        .map(m -> m.group(1))
                        .toList();
        require(names.size() == 30 && new HashSet<>(names).size() == 30);
        return sql;
    }

    public static void history(
            Map<String, byte[]> prefix,
            byte[] bytes,
            List<SeasonRegistrationCandidate.Applied> facts) {
        String sql = source(prefix, bytes);
        require(
                facts.size() == 10
                        && SeasonRegistrationCandidate.history(prefix, facts.subList(0, 9)) == 9);
        var row = facts.getLast();
        require(
                row.rank() == 10
                        && row.version().equals("10")
                        && row.script().equals(SCRIPT)
                        && row.type().equals("SQL")
                        && row.success()
                        && row.checksum() == MembershipMigrationManifest.checksum(SCRIPT, sql));
    }

    static WorkflowSchemaModel model(Map<String, byte[]> prefix, byte[] extension) {
        return WorkflowSchemaModel.extension(
                SeasonRegistrationCandidate.inventory(prefix), source(prefix, extension));
    }

    public static void verify(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> prefix,
            byte[] extension,
            String schema,
            String user) {
        verifyInternal(query, prefix, extension, schema, user, false);
    }

    static void verifyResultPrefix(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> prefix,
            byte[] extension,
            String schema,
            String user) {
        verifyInternal(query, prefix, extension, schema, user, true);
    }

    private static void verifyInternal(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> prefix,
            byte[] extension,
            String schema,
            String user,
            boolean verifiedResultReplacement) {
        String sql = source(prefix, extension);
        var base = SeasonRegistrationCandidate.inventory(prefix);
        var rows =
                query.apply(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        require(rows.size() == 10);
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
        require(SeasonRegistrationCandidate.history(prefix, facts.subList(0, 9)) == 9);
        var last = facts.getLast();
        require(
                last.rank() == 10
                        && last.version().equals("10")
                        && last.script().equals(SCRIPT)
                        && last.type().equals("SQL")
                        && last.success()
                        && last.checksum() == MembershipMigrationManifest.checksum(SCRIPT, sql));
        var model = model(prefix, extension);
        if (verifiedResultReplacement) {
            require(
                    model.triggers.stream()
                                    .filter(t -> t.name().equals("tr_start_match_guard"))
                                    .count()
                            == 1);
            model.triggers.removeIf(t -> t.name().equals("tr_start_match_guard"));
        }
        WorkflowSchemaVerifier.verifyModel(query, model, schema);
        Set<String> expected = new HashSet<>();
        var all = new ArrayList<>(base.values());
        all.add(sql);
        for (String text : all)
            Pattern.compile("(?i)CREATE TABLE (?:IF NOT EXISTS )?`?(\\w+)`?\\s*\\(")
                    .matcher(text)
                    .results()
                    .forEach(m -> expected.add(m.group(1)));
        expected.add("flyway_schema_history");

        for (String text : base.values())
            Pattern.compile("(?i)CREATE SQL SECURITY DEFINER VIEW (\\w+)")
                    .matcher(text)
                    .results()
                    .forEach(m -> expected.add(m.group(1)));
        var tables =
                query.apply(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        require(
                tables.size() == expected.size()
                        && tables.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TABLE_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(expected));
        Set<String> extraTriggers =
                Pattern.compile("(?m)^CREATE TRIGGER (\\w+) ")
                        .matcher(sql)
                        .results()
                        .map(m -> m.group(1))
                        .collect(java.util.stream.Collectors.toSet());
        Set<String> extraIndexes =
                Set.of("uk_start_official_scope", "uk_start_round_scope", "uk_start_match_scope");
        Function<String, List<Map<String, Object>>> authenticatedPrefix =
                q -> {
                    var result = query.apply(q);
                    if (q.contains("FROM flyway_schema_history"))
                        return historyForPrefix(q, result);
                    if (q.contains("information_schema.STATISTICS"))
                        return result.stream()
                                .filter(
                                        r ->
                                                !extraIndexes.contains(
                                                        WorkflowSchemaVerifier.text(
                                                                r, "INDEX_NAME")))
                                .toList();
                    if (q.contains("information_schema.TRIGGERS"))
                        return result.stream()
                                .filter(
                                        r ->
                                                !extraTriggers.contains(
                                                        WorkflowSchemaVerifier.text(
                                                                r, "TRIGGER_NAME")))
                                .toList();
                    return result;
                };
        WorkflowSchemaVerifier.verify(authenticatedPrefix, prefix, schema, user);
    }

    static List<Map<String, Object>> historyForPrefix(String sql, List<Map<String, Object>> found) {

        if (!sql.equals(
                "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank"))
            return found;
        require(found.size() == 10);
        return found.subList(0, 9);
    }

    public static void approval(org.springframework.core.env.Environment env) {
        WorkflowRuntimeReady.approval(env);
        require(
                env.getProperty("sporthub.tournament.start.rollout-approved", Boolean.class, false)
                        && SHA.equals(
                                env.getProperty("sporthub.tournament.start.approved-v10-sha256")));
    }

    public static byte[] candidate(org.springframework.core.env.Environment env) {
        try {
            java.nio.file.Path path =
                    java.nio.file.Path.of(
                                    env.getRequiredProperty(
                                            "sporthub.tournament.start.candidate-file"))
                            .toRealPath();
            require(
                    path.getFileName()
                            .toString()
                            .equals("V10__tournament_start.READY-FOR-REVIEW.sql"));
            return java.nio.file.Files.readAllBytes(path);
        } catch (Exception e) {
            throw new IllegalStateException("START_APPROVED_CANDIDATE_REQUIRED");
        }
    }

    public static Ready verifyUnit(
            org.springframework.core.env.Environment env,
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Map<String, byte[]> prefix) {
        approval(env);
        WorkflowSchemaVerifier.unit(em, manager, ds);
        PortableDevelopmentGuard.connection(env, ds, false);
        byte[] bytes = candidate(env);
        String schema = PortableDevelopmentGuard.configured(env).schema(),
                user = env.getRequiredProperty("spring.datasource.username"),
                definer = env.getRequiredProperty("sporthub.tournament.start.migrator-definer");
        Function<String, List<Map<String, Object>>> query =
                new org.springframework.jdbc.core.JdbcTemplate(ds)::queryForList;
        verify(query, prefix, bytes, schema, user);
        verifyDefiners(query, prefix, bytes, definer);
        return new Ready(em, manager, ds, query, prefix, bytes, schema, user, definer);
    }

    static void verifyDefiners(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> prefix,
            byte[] bytes,
            String expectedDefiner) {
        require(
                expectedDefiner != null
                        && expectedDefiner.matches("[A-Za-z0-9_.$-]+@[%A-Za-z0-9_.:-]+"));
        String sql = source(prefix, bytes);
        Set<String> names =
                Pattern.compile("(?m)^CREATE TRIGGER (\\w+) ")
                        .matcher(sql)
                        .results()
                        .map(m -> m.group(1))
                        .collect(java.util.stream.Collectors.toSet());
        var rows =
                query.apply(
                        "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        Set<String> allNames = new HashSet<>(names);
        for (byte[] script : prefix.values())
            Pattern.compile("(?m)^CREATE TRIGGER (\\w+) ")
                    .matcher(new String(script, StandardCharsets.UTF_8))
                    .results()
                    .forEach(m -> allNames.add(m.group(1)));
        require(
                rows.size() == allNames.size()
                        && rows.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TRIGGER_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(allNames));
        for (String name : names) {
            var actual =
                    rows.stream()
                            .filter(
                                    r ->
                                            name.equals(
                                                    WorkflowSchemaVerifier.text(r, "TRIGGER_NAME")))
                            .toList();
            require(
                    actual.size() == 1
                            && expectedDefiner.equals(
                                    WorkflowSchemaVerifier.text(actual.getFirst(), "DEFINER")));
        }
    }

    public static final class Ready implements TournamentStartReadiness {
        private final EntityManager em;
        private final JpaTransactionManager manager;
        private final DataSource ds;
        private final Function<String, List<Map<String, Object>>> query;
        private final Map<String, byte[]> prefix;
        private final byte[] candidate;
        private final String schema, user, definer;

        private Ready(
                EntityManager em,
                JpaTransactionManager manager,
                DataSource ds,
                Function<String, List<Map<String, Object>>> query,
                Map<String, byte[]> prefix,
                byte[] candidate,
                String schema,
                String user,
                String definer) {
            this.definer = definer;
            this.em = em;
            this.manager = manager;
            this.ds = ds;
            this.query = query;
            this.candidate = candidate.clone();
            this.schema = schema;
            this.user = user;
            var copy = new HashMap<String, byte[]>();
            prefix.forEach((k, v) -> copy.put(k, v.clone()));
            this.prefix = Collections.unmodifiableMap(copy);
        }

        public void requireUnit(EntityManager actual, JpaTransactionManager tx) {
            require(actual == em && tx == manager);
            WorkflowSchemaVerifier.unit(em, manager, ds);
        }

        public void verifyHistory(
                EntityManager actual, List<SeasonRegistrationCandidate.Applied> facts) {
            requireUnit(actual, manager);
            require(
                    org.springframework.transaction.support.TransactionSynchronizationManager
                                    .isActualTransactionActive()
                            && !org.springframework.transaction.support
                                    .TransactionSynchronizationManager
                                    .isCurrentTransactionReadOnly());
            history(prefix, candidate, facts);
        }

        public void recheck() {
            verify(query, prefix, candidate, schema, user);
            verifyDefiners(query, prefix, candidate, definer);
        }
    }
}
