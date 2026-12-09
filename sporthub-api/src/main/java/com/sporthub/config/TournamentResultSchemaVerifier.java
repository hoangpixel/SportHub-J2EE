package com.sporthub.config;

import jakarta.persistence.*;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.hibernate.Session;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import static com.sporthub.config.WorkflowSchemaModel.require;

public final class TournamentResultSchemaVerifier {
    public static final String SCRIPT = "V11__tournament_match_results.sql";
    public static final String SHA =
            "9650cc6acc06f60ad80a86f6f6069b2b77775b87160fff63552167eade3bfbf5";
    private static final String PREFIX = "sporthub.tournament.results.";
    static final String IDENTITY =
            "SELECT DATABASE() AS db,@@server_uuid AS uuid,VERSION() AS version,@@port AS port,CURRENT_USER() AS principal,CURRENT_ROLE() AS roles,@@mandatory_roles AS mandatory,@@partial_revokes AS partial,@@foreign_key_checks AS fk,@@unique_checks AS uk,@@sql_mode AS mode,@@session.time_zone AS tz";

    private TournamentResultSchemaVerifier() {}

    public static String source(Map<String, byte[]> prefix, byte[] bytes) {
        ordered(prefix);
        String sql = candidateSource(bytes);
        if (prefix.containsKey(SCRIPT)) require(Arrays.equals(prefix.get(SCRIPT), bytes));
        return sql;
    }

    private static String candidateSource(byte[] bytes) {
        require(bytes != null);
        String s = new String(bytes, StandardCharsets.UTF_8);
        require(
                !s.startsWith(String.valueOf((char) 0xFEFF))
                        && s.indexOf((char) 13) < 0
                        && s.endsWith(String.valueOf((char) 10))
                        && sha(bytes).equals(SHA));
        require(
                SeasonRegistrationCandidate.tables(s).size() == 9
                        && s.stripTrailing().endsWith("DROP TRIGGER tr_start_match_guard;"));
        return s;
    }

    static Map<String, byte[]> ordered(Map<String, byte[]> prefix) {
        require(prefix != null);
        var ten = new LinkedHashMap<>(prefix);
        byte[] promoted = ten.remove(SCRIPT);
        if (prefix.containsKey(SCRIPT)) candidateSource(promoted);
        return RuntimeMigrationSelection.inventoryTen(
                ten.entrySet().stream()
                        .map(e -> new RuntimeMigrationSelection.Source(e.getKey(), e.getValue()))
                        .toList());
    }

    static TournamentResultSchemaModel model(Map<String, byte[]> prefix, byte[] bytes) {
        return new TournamentResultSchemaModel(ordered(prefix), source(prefix, bytes));
    }

    public static void history(
            Map<String, byte[]> prefix,
            byte[] bytes,
            List<SeasonRegistrationCandidate.Applied> facts) {
        String sql = source(prefix, bytes);
        require(facts.size() == 11);
        var nine = new HashMap<>(ordered(prefix));
        byte[] ten = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        TournamentStartSchemaVerifier.history(nine, ten, facts.subList(0, 10));
        var last = facts.getLast();
        require(
                last.rank() == 11
                        && last.version().equals("11")
                        && last.script().equals(SCRIPT)
                        && last.type().equals("SQL")
                        && last.success()
                        && last.checksum() == MembershipMigrationManifest.checksum(SCRIPT, sql));
    }

    public static void verify(
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> prefix,
            byte[] bytes,
            Target target) {
        var expected = model(prefix, bytes);
        identity(query.apply(IDENTITY), target);
        var charset =
                query.apply(
                        "SELECT DEFAULT_CHARACTER_SET_NAME AS charset,DEFAULT_COLLATION_NAME AS collation FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()");
        require(
                charset.size() == 1
                        && "utf8mb4".equals(text(charset.getFirst(), "charset"))
                        && "utf8mb4_0900_ai_ci".equals(text(charset.getFirst(), "collation")));
        var rows =
                query.apply(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        history(
                prefix,
                bytes,
                rows.stream()
                        .map(
                                r ->
                                        new SeasonRegistrationCandidate.Applied(
                                                Math.toIntExact(number(r, "installed_rank")),
                                                text(r, "version"),
                                                text(r, "script"),
                                                Math.toIntExact(number(r, "checksum")),
                                                number(r, "success") == 1,
                                                text(r, "type")))
                        .toList());
        verifyObjects(query, expected, target.schema());
        var all = new ArrayList<String>();
        ordered(prefix).values().forEach(b -> all.add(new String(b, StandardCharsets.UTF_8)));
        all.add(source(prefix, bytes));
        Set<String> names = new HashSet<>();
        for (String sql : all) {
            String plain = sql.replace(String.valueOf((char) 96), "");
            Pattern.compile("(?i)CREATE TABLE (?:IF NOT EXISTS )?(\\w+)\\s*\\(")
                    .matcher(plain)
                    .results()
                    .forEach(m -> names.add(m.group(1)));
            Pattern.compile("(?i)CREATE SQL SECURITY DEFINER VIEW (\\w+)")
                    .matcher(plain)
                    .results()
                    .forEach(m -> names.add(m.group(1)));
        }
        names.add("flyway_schema_history");
        var tables =
                query.apply(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        require(
                tables.size() == names.size()
                        && tables.stream()
                                .map(r -> text(r, "TABLE_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(names));
        var triggers =
                query.apply(
                        "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        require(
                triggers.size() == expected.allTriggers.size()
                        && triggers.stream()
                                .map(r -> text(r, "TRIGGER_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(expected.allTriggers));
        for (var row : triggers) require(target.definer().equals(text(row, "DEFINER")));

        Function<String, List<Map<String, Object>>> previous =
                sql -> {
                    var found = query.apply(sql);
                    if (sql.contains("FROM flyway_schema_history"))
                        return historyForPrefix(sql, found);
                    if (sql.contains("information_schema.STATISTICS"))
                        return found.stream()
                                .filter(
                                        r ->
                                                !TournamentResultSchemaModel.ADDITIVE_KEYS.contains(
                                                        text(r, "INDEX_NAME")))
                                .toList();
                    if (sql.contains("information_schema.TRIGGERS"))
                        return found.stream()
                                .filter(
                                        r ->
                                                !expected.newTriggers.contains(
                                                        text(r, "TRIGGER_NAME")))
                                .toList();
                    if (sql.equals(
                            "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"))
                        return found.stream()
                                .filter(
                                        r ->
                                                !TournamentResultSchemaModel.TABLES.contains(
                                                        text(r, "TABLE_NAME")))
                                .toList();
                    return found;
                };
        var nine = new HashMap<>(ordered(prefix));
        byte[] ten = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        TournamentStartSchemaVerifier.verifyResultPrefix(
                previous, nine, ten, target.schema(), target.user());
    }

    static List<Map<String, Object>> historyForPrefix(String sql, List<Map<String, Object>> found) {

        if (!sql.equals(
                "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank"))
            return found;
        require(found.size() == 11);
        return found.subList(0, 10);
    }

    static void verifyObjects(
            Function<String, List<Map<String, Object>>> query,
            TournamentResultSchemaModel expected,
            String schema) {
        Function<String, List<Map<String, Object>>> syntax =
                sql -> {
                    var rows = query.apply(sql);
                    if (sql.contains("information_schema.KEY_COLUMN_USAGE"))
                        return rows.stream()
                                .map(
                                        r -> {
                                            if (!expected.defaultForeignKeys.contains(
                                                            text(r, "CONSTRAINT_NAME"))
                                                    && !(SupportVisibilityMigration.TABLE.equals(text(r, "TABLE_NAME"))
                                                            && expected.model.tables.containsKey(SupportVisibilityMigration.TABLE)
                                                            && SupportVisibilityMigration.DEFAULT_FOREIGN_KEYS.contains(
                                                                    text(r, "CONSTRAINT_NAME")))
                                                    && !(expected.model.tables.containsKey(
                                                                    "payments")
                                                            && BookingSchemaMigration
                                                                    .defaultForeignKey(
                                                                            text(
                                                                                    r,
                                                                                    "CONSTRAINT_NAME")))
                                                    && !((expected.model.tables.containsKey(
                                                                            "BATCH_JOB_INSTANCE")
                                                                    || expected.model.tables
                                                                            .containsKey(
                                                                                    "batch_job_instance"))
                                                            && BatchSchemaVerifier.model()
                                                                    .tables
                                                                    .values()
                                                                    .stream()
                                                                    .anyMatch(
                                                                            t ->
                                                                                    t.fks
                                                                                            .containsKey(
                                                                                                    text(
                                                                                                            r,
                                                                                                            "CONSTRAINT_NAME")))))
                                                return r;
                                            require(
                                                    Set.of("RESTRICT", "NO ACTION")
                                                                    .contains(
                                                                            text(r, "UPDATE_RULE"))
                                                            && Set.of("RESTRICT", "NO ACTION")
                                                                    .contains(
                                                                            text(
                                                                                    r,
                                                                                    "DELETE_RULE")));
                                            var copy = new HashMap<String, Object>(r);
                                            copy.put("UPDATE_RULE", "RESTRICT");
                                            copy.put("DELETE_RULE", "RESTRICT");
                                            return (Map<String, Object>) copy;
                                        })
                                .toList();
                    if (sql.contains("information_schema.TRIGGERS"))
                        return rows.stream()
                                .map(
                                        r -> {
                                            if (!expected.simpleTriggers.contains(
                                                    text(r, "TRIGGER_NAME"))) return r;
                                            var copy = new HashMap<String, Object>(r);
                                            copy.put(
                                                    "ACTION_STATEMENT",
                                                    TournamentResultSchemaModel.singleStatement(
                                                            text(r, "ACTION_STATEMENT")));
                                            return (Map<String, Object>) copy;
                                        })
                                .toList();
                    return rows;
                };
        WorkflowSchemaVerifier.verifyModel(syntax, expected.model, schema);
    }

    public record Target(
            String schema,
            String user,
            String uuid,
            String version,
            int port,
            String url,
            String definer,
            int serverPort,
            boolean installedRuntime) {
        public Target(
                String schema,
                String user,
                String uuid,
                String version,
                int port,
                String url,
                String definer,
                int serverPort) {
            this(schema, user, uuid, version, port, url, definer, serverPort, false);
        }

        public Target(
                String schema,
                String user,
                String uuid,
                String version,
                int port,
                String url,
                String definer) {
            this(schema, user, uuid, version, port, url, definer, port);
        }

        public Target {
            require(
                    schema != null
                            && (DevelopmentV13Bootstrap.validSchema(schema))
                            && user != null
                            && user.matches("[A-Za-z][A-Za-z0-9_]{2,31}")
                            && uuid != null
                            && uuid.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                            && version != null
                            && version.matches("8[.]0[.][0-9]+")
                            && Integer.parseInt(version.substring(4)) >= 16
                            && port > 0
                            && port <= 65535
                            && definer != null
                            && definer.matches("[A-Za-z0-9_.$-]+@[%A-Za-z0-9_.:-]+"));
            require(serverPort > 0 && serverPort <= 65535);
            try {
                require(url != null && url.startsWith("jdbc:mysql://"));
                var uri = java.net.URI.create(url.substring(5));
                int actualPort = uri.getPort() == -1 ? 3306 : uri.getPort();
                require(
                        (installedRuntime
                                        ? "mysql".equals(uri.getHost()) && port == 3306
                                        : Set.of("localhost", "127.0.0.1").contains(uri.getHost()))
                                && uri.getUserInfo() == null
                                && uri.getFragment() == null
                                && uri.getPath().equals("/" + schema)
                                && actualPort == port);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException("V11_TARGET_REJECTED");
            }
        }

        @Override
        public String toString() {
            return "Approved V11 target (connection details withheld)";
        }
    }

    static Target approval(Environment env) {
        TournamentStartSchemaVerifier.approval(env);
        var configured = PortableDevelopmentGuard.configured(env);
        require(
                env.getProperty(PREFIX + "schema-verification-approved", Boolean.class, false)
                        && SHA.equals(env.getProperty(PREFIX + "approved-v11-sha256"))
                        && configured
                                .schema()
                                .equals(
                                        env.getProperty(
                                                "sporthub.workflow.migrations.approved-schema")));
        return new Target(
                configured.schema(),
                env.getRequiredProperty("spring.datasource.username"),
                env.getRequiredProperty("sporthub.workflow.migrations.approved-server-uuid"),
                env.getRequiredProperty("sporthub.workflow.migrations.approved-mysql-version"),
                configured.port(),
                configured.url(),
                env.getRequiredProperty("sporthub.workflow.migrations.migrator-definer"),
                env.getProperty(
                        "sporthub.workflow.migrations.approved-mysql-port",
                        Integer.class,
                        configured.port()));
    }

    static void identity(List<Map<String, Object>> rows, Target target) {
        require(rows.size() == 1);
        var row = rows.getFirst();
        Set<String> mode = new HashSet<>(Arrays.asList(text(row, "mode").split(",")));
        require(
                target.schema().equals(text(row, "db"))
                        && target.uuid().equals(text(row, "uuid"))
                        && target.version().equals(text(row, "version"))
                        && target.serverPort() == number(row, "port")
                        && text(row, "principal").startsWith(target.user() + "@")
                        && "NONE".equals(text(row, "roles"))
                        && WorkflowSchemaVerifier.value(row, "mandatory") != null
                        && Set.of("", "NONE").contains(text(row, "mandatory"))
                        && number(row, "partial") == 0
                        && number(row, "fk") == 1
                        && number(row, "uk") == 1
                        && mode.contains("NO_ENGINE_SUBSTITUTION")
                        && (mode.contains("STRICT_TRANS_TABLES")
                                || mode.contains("STRICT_ALL_TABLES"))
                        && Set.of("+00:00", "UTC").contains(text(row, "tz")));
    }

    static byte[] candidate(Environment env) {
        try {
            byte[] runtime = RuntimeMigrationSelection.sources().get(SCRIPT);
            candidateSource(runtime);
            if (env.containsProperty(PREFIX + "candidate-file")) {
                Path p = Path.of(env.getRequiredProperty(PREFIX + "candidate-file")).toRealPath();
                require(
                        p.getFileName()
                                        .toString()
                                        .equals(
                                                "V11__tournament_match_results.READY-FOR-REVIEW.sql")
                                || p.getFileName().toString().equals(SCRIPT));
                require(Arrays.equals(runtime, Files.readAllBytes(p)));
            }
            return runtime.clone();
        } catch (Exception invalid) {
            throw new IllegalStateException("APPROVED_V11_RUNTIME_SOURCE_REQUIRED");
        }
    }

    public static Ready verifyUnit(
            Environment env,
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Map<String, byte[]> prefix) {
        Target target = approval(env);
        unit(em, manager, ds);
        byte[] bytes = candidate(env);
        source(prefix, bytes);
        var snapshot = new LinkedHashMap<String, byte[]>();
        ordered(prefix).forEach((k, v) -> snapshot.put(k, v.clone()));
        production(em, manager, ds, target, snapshot, bytes);
        return new Ready(env, em.getEntityManagerFactory(), manager, ds, target, snapshot);
    }

    private static void production(
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Target target,
            Map<String, byte[]> prefix,
            byte[] bytes) {
        production(em, manager, ds, target, query -> verify(query, prefix, bytes, target));
    }

    static void production(
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Target target,
            java.util.function.Consumer<Function<String, List<Map<String, Object>>>> verifySchema) {
        production(em, manager, ds, target, verifySchema, false);
    }

    static void productionSnapshot(
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Target target,
            java.util.function.Consumer<Function<String, List<Map<String, Object>>>> verifySchema) {
        production(em, manager, ds, target, verifySchema, true);
    }

    private static void production(
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Target target,
            java.util.function.Consumer<Function<String, List<Map<String, Object>>>> verifySchema,
            boolean snapshot) {
        WorkflowSchemaVerifier.unit(em, manager, ds);
        Runnable verification =
                () -> {
                    require(
                            TransactionSynchronizationManager.isActualTransactionActive()
                                    && TransactionSynchronizationManager.isSynchronizationActive()
                                    && Integer.valueOf(
                                                    snapshot
                                                            ? TransactionDefinition
                                                                    .ISOLATION_REPEATABLE_READ
                                                            : TransactionDefinition
                                                                    .ISOLATION_READ_COMMITTED)
                                            .equals(
                                                    TransactionSynchronizationManager
                                                            .getCurrentTransactionIsolationLevel())
                                    && (!snapshot
                                            || TransactionSynchronizationManager
                                                    .isCurrentTransactionReadOnly())
                                    && em.isJoinedToTransaction());
                    Object
                            resource =
                                    TransactionSynchronizationManager.getResource(
                                            em.getEntityManagerFactory()),
                            jdbc = TransactionSynchronizationManager.getResource(ds);
                    EntityManager actual =
                            em instanceof EntityManagerProxy proxy
                                    ? proxy.getTargetEntityManager()
                                    : em;
                    require(
                            resource instanceof EntityManagerHolder holder
                                    && holder.getEntityManager() == actual
                                    && holder.isSynchronizedWithTransaction()
                                    && jdbc instanceof ConnectionHolder connection
                                    && connection.getConnectionHandle() != null
                                    && actual.isOpen());
                    var holder = (ConnectionHolder) jdbc;
                    var handle = holder.getConnectionHandle();
                    boolean[] connectionVerified = {false};
                    Session session = em.unwrap(Session.class);
                    require(session != null);
                    session.doWork(
                            connection -> {
                                require(
                                        connection == holder.getConnection()
                                                && target.url()
                                                        .equals(connection.getMetaData().getURL())
                                                && target.schema().equals(connection.getCatalog()));
                                connectionVerified[0] = true;
                            });
                    require(connectionVerified[0]);
                    Function<String, List<Map<String, Object>>> query =
                            sql -> {
                                @SuppressWarnings("unchecked")
                                List<Tuple> result =
                                        em.createNativeQuery(sql, Tuple.class).getResultList();
                                return result.stream()
                                        .map(
                                                t -> {
                                                    Map<String, Object> row = new LinkedHashMap<>();
                                                    for (var col : t.getElements())
                                                        row.put(col.getAlias(), t.get(col));
                                                    return row;
                                                })
                                        .toList();
                            };
                    verifySchema.accept(query);
                    require(
                            TransactionSynchronizationManager.getResource(
                                                    em.getEntityManagerFactory())
                                            == resource
                                    && TransactionSynchronizationManager.getResource(ds) == jdbc
                                    && holder.getConnectionHandle() == handle
                                    && em.isJoinedToTransaction());
                };
        if (TransactionSynchronizationManager.isActualTransactionActive()) verification.run();
        else {
            require(!snapshot);
            var tx = new TransactionTemplate(manager);
            tx.setReadOnly(true);
            tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(
                    status -> {
                        require(status.isNewTransaction());
                        verification.run();
                    });
        }
    }

    static void verifyLocalWorkflowUnit(
            Environment env,
            EntityManager em,
            JpaTransactionManager manager,
            DataSource ds,
            Target target) {
        LocalV11WorkflowConfiguration.approval(env);
        var configured = PortableDevelopmentGuard.configured(env);
        require(
                LocalV11WorkflowConfiguration.SERVER_UUID.equals(target.uuid())
                        && LocalDevelopmentV11Upgrade.SCHEMA.equals(target.schema())
                        && configured.url().equals(target.url())
                        && configured.port() == target.port()
                        && env.getRequiredProperty("spring.datasource.username")
                                .equals(target.user()));
        var sources = RuntimeMigrationSelection.sources();
        var bytes = candidate(env);
        source(sources, bytes);
        unit(em, manager, ds);
        production(em, manager, ds, target, ordered(sources), bytes);
    }

    public static final class Ready
            implements com.sporthub.service.JpaTournamentResultStore.InstalledSchema {
        private final Environment env;
        private final EntityManagerFactory factory;
        private final JpaTransactionManager manager;
        private final DataSource ds;
        private final Target target;
        private final Map<String, byte[]> prefix;

        private Ready(
                Environment env,
                EntityManagerFactory factory,
                JpaTransactionManager manager,
                DataSource ds,
                Target target,
                Map<String, byte[]> prefix) {
            this.env = env;
            this.factory = factory;
            this.manager = manager;
            this.ds = ds;
            this.target = target;
            this.prefix = prefix;
        }

        @Override
        public void require(EntityManager actual, JpaTransactionManager tx) {
            requireApproval(actual, tx);
            production(actual, manager, ds, target, prefix, candidate(env));
        }

        @Override
        public void requireReadSnapshot(EntityManager actual, JpaTransactionManager tx) {
            requireApproval(actual, tx);
            var bytes = candidate(env);
            productionSnapshot(actual, manager, ds, target, q -> verify(q, prefix, bytes, target));
        }

        private void requireApproval(EntityManager actual, JpaTransactionManager tx) {
            WorkflowSchemaModel.require(
                    actual != null
                            && actual.getEntityManagerFactory() == factory
                            && tx == manager
                            && tx.getDataSource() == ds
                            && target.equals(approval(env)));
        }
    }

    static void unit(EntityManager em, JpaTransactionManager manager, DataSource ds) {
        WorkflowSchemaVerifier.unit(em, manager, ds);
        if (em.getEntityManagerFactory() instanceof EntityManagerFactoryInfo info)
            require(info.getDataSource() == ds);
    }

    private static String sha(byte[] bytes) {
        try {
            return MembershipMigrationManifest.sha(bytes);
        } catch (Exception failure) {
            throw new IllegalStateException("V11_SOURCE_HASH_REJECTED");
        }
    }

    private static String text(Map<String, Object> row, String key) {
        return WorkflowSchemaVerifier.text(row, key);
    }

    private static long number(Map<String, Object> row, String key) {
        return WorkflowSchemaVerifier.number(row, key);
    }
}
