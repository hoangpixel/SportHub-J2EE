package com.sporthubrank.acceptance;

import com.sporthub.config.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

final class V12MysqlSupport {
    static final String PROPERTY = "sporthub.v12.mysql.acceptance";
    static final String CONSENT = "CREATE_DISPOSABLE_MYSQL_AND_VERIFY_V11_TO_V12";
    static final String SCHEMA = "sporthub_dev_v12_disposable", IMAGE = "mysql:8.0.46";
    static final String CANDIDATE =
            "../docs/database/drafts/unranked-match/V12__unranked_match_workflow.READY-FOR-REVIEW.sql";

    static void require(boolean value, String code) {
        if (!value) throw new IllegalStateException(code);
    }

    static void consent(Properties properties) {
        require(
                CONSENT.equals(properties.getProperty(PROPERTY))
                        && SCHEMA.equals(properties.getProperty(PROPERTY + ".schema"))
                        && IMAGE.equals(properties.getProperty(PROPERTY + ".image"))
                        && TournamentUnrankedSchemaVerifier.SHA.equals(
                                properties.getProperty(PROPERTY + ".sha256")),
                "V12_EXACT_DISPOSABLE_CONSENT_REQUIRED");
        for (String key :
                List.of("url", "host", "port", "password", "username", "reuse", "container-id"))
            require(
                    !properties.containsKey(PROPERTY + "." + key),
                    "V12_EXTERNAL_CONNECTION_OR_REUSE_FORBIDDEN");
    }

    static void consent() {
        consent(System.getProperties());
    }

    static <T> T afterConsent(Supplier<T> action) {
        consent();
        return action.get();
    }

    static void endpoint(String host, int port, String schema, boolean running, String id) {
        require(
                Set.of("localhost", "127.0.0.1").contains(host)
                        && port > 0
                        && port <= 65535
                        && port != 3306
                        && SCHEMA.equals(schema)
                        && running
                        && id != null
                        && id.matches("[0-9a-f]{64}"),
                "V12_OWNED_DISPOSABLE_TARGET_REQUIRED");
    }

    static Map<String, byte[]> sources(byte[] candidate, Map<String, byte[]> runtime) {
        var eleven =
                RuntimeMigrationSelection.inventory(
                        runtime.entrySet().stream()
                                .map(
                                        e ->
                                                new RuntimeMigrationSelection.Source(
                                                        e.getKey(), e.getValue()))
                                .toList());
        TournamentUnrankedSchemaVerifier.source(eleven, candidate);
        var all = new LinkedHashMap<>(eleven);
        all.put(TournamentUnrankedSchemaVerifier.SCRIPT, candidate.clone());
        return Collections.unmodifiableMap(all);
    }

    static Map<String, byte[]> sources() throws Exception {
        Path root = Path.of("..").toRealPath(), candidate = Path.of(CANDIDATE).toRealPath();
        require(
                candidate.startsWith(root)
                        && candidate
                                .getParent()
                                .equals(
                                        root.resolve("docs/database/drafts/unranked-match")
                                                .toRealPath()),
                "V12_APPROVED_CANDIDATE_PATH_REQUIRED");
        var runtime =
                runtimeSources(
                        new org.springframework.core.io.support
                                        .PathMatchingResourcePatternResolver()
                                .getResources("classpath*:db/migration/*"));
        for (var e : runtime.entrySet())
            require(
                    Arrays.equals(
                            e.getValue(),
                            Files.readAllBytes(
                                    Path.of("src/main/resources/db/migration")
                                            .resolve(e.getKey()))),
                    "V12_STALE_CLASSPATH_SOURCE");
        return sources(Files.readAllBytes(candidate), runtime);
    }

    static Map<String, byte[]> eleven(Map<String, byte[]> all) {
        var result = new LinkedHashMap<>(all);
        result.remove(TournamentUnrankedSchemaVerifier.SCRIPT);
        return result;
    }

    static Map<String, byte[]> runtimeSources(org.springframework.core.io.Resource[] resources)
            throws Exception {
        var scripts = new ArrayList<RuntimeMigrationSelection.Source>();
        boolean attributes = false;
        for (var resource : resources) {
            String name = resource.getFilename();
            if (".gitattributes".equals(name)) {
                require(!attributes, "V12_DUPLICATE_ATTRIBUTE_RESOURCE");
                attributes = true;
                continue;
            }
            require(name != null && name.endsWith(".sql"), "V12_UNEXPECTED_RUNTIME_RESOURCE");
            try (var in = resource.getInputStream()) {
                scripts.add(new RuntimeMigrationSelection.Source(name, in.readAllBytes()));
            }
        }
        var all = new LinkedHashMap<>(RuntimeMigrationSelection.repositoryInventory(scripts));
        all.remove(TournamentUnrankedSchemaVerifier.SCRIPT);
        return Collections.unmodifiableMap(all);
    }

    static void history(
            Map<String, byte[]> all, List<SeasonRegistrationCandidate.Applied> facts, int stage) {
        require(stage == 11 || stage == 12, "V12_EXACT_STAGE_REQUIRED");
        if (stage == 11)
            TournamentResultSchemaVerifier.history(
                    eleven(all), all.get(TournamentResultSchemaVerifier.SCRIPT), facts);
        else
            TournamentUnrankedSchemaVerifier.history(
                    eleven(all), all.get(TournamentUnrankedSchemaVerifier.SCRIPT), facts);
    }

    static final class Attempts {
        int completed;
        boolean poisoned;

        void execute(int stage, Runnable work) {
            require(
                    !poisoned
                            && ((stage == 11 && completed == 0)
                                    || (stage == 12 && completed == 11)),
                    "V12_STAGE_RETRY_OR_ORDER_FORBIDDEN");
            poisoned = true;
            work.run();
            completed = stage;
            poisoned = false;
        }
    }

    static MySQLContainer<?> container() {
        return afterConsent(
                () -> {
                    MySQLContainer<?> created = new MySQLContainer<>(DockerImageName.parse(IMAGE));
                    created.withDatabaseName(SCHEMA);
                    created.withUsername("root");
                    created.withPassword(UUID.randomUUID().toString());
                    created.withReuse(false);
                    created.withCommand(
                            "--log-bin-trust-function-creators=1",
                            "--character-set-server=utf8mb4",
                            "--collation-server=utf8mb4_0900_ai_ci",
                            "--default-time-zone=+00:00",
                            "--sql-mode=STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
                    return created;
                });
    }

    interface Boundary {
        void check();

        String schema();

        String uuid();

        void acceptUuid(String uuid);

        int port();

        int serverPort();

        String url();

        String user(Identity identity);

        boolean principal(Identity identity, String actual);

        String definer();

        void migrationVersion(String version);

        default void connection(Connection connection, Identity identity) throws SQLException {}
    }

    static final class Target implements Boundary {
        final MySQLContainer<?> container;
        final String id;
        String uuid;
        volatile String lastVersion = "NONE";

        Target(MySQLContainer<?> container) {
            consent();
            this.container = Objects.requireNonNull(container);
            id = container.getContainerId();
            check();
        }

        public void check() {
            consent();
            endpoint(
                    container.getHost(),
                    container.getMappedPort(3306),
                    container.getDatabaseName(),
                    container.isRunning(),
                    container.getContainerId());
            require(
                    id.equals(container.getContainerId())
                            && IMAGE.equals(container.getDockerImageName()),
                    "V12_CONTAINER_IDENTITY_CHANGED");
        }

        public String schema() {
            return SCHEMA;
        }

        public String uuid() {
            return uuid;
        }

        public synchronized void acceptUuid(String actual) {
            if (uuid == null) uuid = actual;
            require(uuid.equals(actual), "V12_SERVER_UUID_CHANGED");
        }

        public int port() {
            return container.getMappedPort(3306);
        }

        public int serverPort() {
            return 3306;
        }

        public String url() {
            return "jdbc:mysql://127.0.0.1:"
                    + port()
                    + "/"
                    + SCHEMA
                    + "?serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true";
        }

        public String user(Identity identity) {
            return V12MysqlSupport.user(identity);
        }

        public boolean principal(Identity identity, String actual) {
            return actual.startsWith(user(identity) + "@");
        }

        public String definer() {
            return "v12_migrator@%";
        }

        public void migrationVersion(String v) {
            lastVersion = v;
        }

        void stop() {
            require(
                    id != null
                            && id.matches("[0-9a-f]{64}")
                            && id.equals(container.getContainerId())
                            && SCHEMA.equals(container.getDatabaseName()),
                    "V12_CLEANUP_TARGET_REJECTED");
            container.stop();
        }
    }

    static void cleanup(MySQLContainer<?> container, Target target) {
        if (container == null) {
            require(target == null, "V12_CLEANUP_TARGET_WITHOUT_CONTAINER");
            return;
        }
        String id = container.getContainerId();
        if (id == null) {
            require(target == null, "V12_CLEANUP_OWNERSHIP_ID_LOST");
            return;
        }
        require(
                id.matches("[0-9a-f]{64}")
                        && target != null
                        && target.container == container
                        && id.equals(target.id),
                "V12_CREATED_CONTAINER_REQUIRES_VERIFIED_OWNERSHIP");
        target.stop();
    }

    enum Identity {
        ROOT,
        MIGRATOR,
        RUNTIME
    }

    static String user(Identity id) {
        return switch (id) {
            case ROOT -> "root";
            case MIGRATOR -> "v12_migrator";
            case RUNTIME -> "v12_runtime";
        };
    }

    static final class BoundDataSource extends AbstractDataSource {
        final Boundary target;
        final Identity identity;
        final String url;
        final DriverManagerDataSource delegate;
        boolean retired;
        final Map<Long, Set<Long>> sessions = new java.util.concurrent.ConcurrentHashMap<>();

        BoundDataSource(Boundary target, Identity identity, String password) {
            target.check();
            this.target = target;
            this.identity = identity;
            url = target.url();
            delegate = new DriverManagerDataSource(url, target.user(identity), password);
        }

        @Override
        public Connection getConnection() throws SQLException {
            require(!retired, "V12_DATASOURCE_RETIRED");
            target.check();
            Connection c;
            try {
                c = delegate.getConnection();
            } catch (SQLException error) {
                throw new SQLException(
                        "V12_CONNECTION_FAILED", error.getSQLState(), error.getErrorCode());
            }
            try (var s = c.createStatement();
                    var r =
                            s.executeQuery(
                                    "SELECT DATABASE(),@@server_uuid,VERSION(),@@port,CURRENT_USER(),@@session.time_zone,@@foreign_key_checks,@@unique_checks,@@sql_mode,CONNECTION_ID()")) {
                require(
                        r.next()
                                && target.schema().equals(c.getCatalog())
                                && target.schema().equals(r.getString(1))
                                && "8.0.46".equals(r.getString(3))
                                && r.getInt(4) == target.serverPort()
                                && target.principal(identity, r.getString(5))
                                && "+00:00".equals(r.getString(6))
                                && r.getInt(7) == 1
                                && r.getInt(8) == 1
                                && r.getString(9).contains("STRICT_TRANS_TABLES")
                                && r.getString(9).contains("NO_ENGINE_SUBSTITUTION"),
                        "V12_CONNECTION_IDENTITY_REJECTED");
                String uuid = r.getString(2);
                require(
                        uuid != null && uuid.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"),
                        "V12_SERVER_UUID_REQUIRED");
                target.acceptUuid(uuid);
                target.connection(c, identity);
                sessions.computeIfAbsent(
                                Thread.currentThread().threadId(),
                                k -> java.util.concurrent.ConcurrentHashMap.newKeySet())
                        .add(r.getLong(10));
                return c;
            } catch (Throwable error) {
                try {
                    c.close();
                } catch (SQLException ignored) {
                }
                if (error instanceof RuntimeException e) throw e;
                throw new SQLException("V12_TARGET_GUARD_REJECTED");
            }
        }

        @Override
        public Connection getConnection(String user, String password) throws SQLException {
            throw new SQLFeatureNotSupportedException("V12_CREDENTIAL_OVERRIDE_FORBIDDEN");
        }
    }

    static void provision(BoundDataSource root, String migrator, String runtime)
            throws SQLException {
        require(root.identity == Identity.ROOT, "V12_BOOTSTRAP_ONLY");
        for (String p : List.of(migrator, runtime))
            require(p.matches("[0-9a-f]{32}"), "V12_GENERATED_PRIVATE_CREDENTIAL_REQUIRED");
        try (var c = root.getConnection();
                var s = c.createStatement()) {
            s.execute("CREATE USER 'v12_migrator'@'%' IDENTIFIED BY '" + migrator + "'");
            s.execute("CREATE USER 'v12_runtime'@'%' IDENTIFIED BY '" + runtime + "'");
            s.execute("GRANT ALL PRIVILEGES ON `" + SCHEMA + "`.* TO 'v12_migrator'@'%'");

            s.execute(
                    "GRANT SELECT,INSERT,UPDATE,DELETE,SHOW VIEW,TRIGGER ON `"
                            + SCHEMA
                            + "`.* TO 'v12_runtime'@'%'");
        }
    }

    static List<Map<String, Object>> rows(DataSource ds, String sql) {
        return new JdbcTemplate(ds).queryForList(sql);
    }

    static List<SeasonRegistrationCandidate.Applied> history(DataSource ds) {
        return rows(
                        ds,
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                .stream()
                .map(
                        r ->
                                new SeasonRegistrationCandidate.Applied(
                                        ((Number) r.get("installed_rank")).intValue(),
                                        r.get("version").toString(),
                                        r.get("script").toString(),
                                        ((Number) r.get("checksum")).intValue(),
                                        Boolean.TRUE.equals(r.get("success"))
                                                || r.get("success") instanceof Number n
                                                        && n.intValue() == 1,
                                        r.get("type").toString()))
                .toList();
    }

    static TournamentResultSchemaVerifier.Target metadataTarget(BoundDataSource ds) {
        return new TournamentResultSchemaVerifier.Target(
                ds.target.schema(),
                ds.target.user(ds.identity),
                ds.target.uuid(),
                "8.0.46",
                ds.target.port(),
                ds.url,
                ds.target.definer(),
                ds.target.serverPort());
    }

    static void verifyInstalled(BoundDataSource ds, Map<String, byte[]> sources, int stage) {
        history(sources, history(ds), stage);
        var query = new JdbcTemplate(ds);
        if (stage == 11)
            TournamentResultSchemaVerifier.verify(
                    query::queryForList,
                    eleven(sources),
                    sources.get(TournamentResultSchemaVerifier.SCRIPT),
                    metadataTarget(ds));
        else
            TournamentUnrankedSchemaVerifier.verify(
                    query::queryForList,
                    eleven(sources),
                    sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    metadataTarget(ds));
    }

    static Flyway flyway(BoundDataSource ds, Map<String, byte[]> sources, int stage) {
        ds.target.check();
        require(
                ds.identity == Identity.MIGRATOR && (stage == 11 || stage == 12),
                "V12_SCOPED_MIGRATOR_AND_STAGE_REQUIRED");
        sources(sources.get(TournamentUnrankedSchemaVerifier.SCRIPT), eleven(sources));
        Map<String, LoadableResource> resources = new LinkedHashMap<>();
        sources.forEach(
                (k, v) -> {
                    if (stage == 12 || !k.equals(TournamentUnrankedSchemaVerifier.SCRIPT))
                        resources.put(
                                k,
                                MembershipMigrationManifest.resource(
                                        k, new String(v, StandardCharsets.UTF_8)));
                });
        ResourceProvider provider =
                new ResourceProvider() {
                    public LoadableResource getResource(String name) {
                        return resources.get(name);
                    }

                    public Collection<LoadableResource> getResources(String p, String[] suffix) {
                        return resources.values().stream()
                                .filter(
                                        r ->
                                                r.getFilename().startsWith(p)
                                                        && Arrays.stream(suffix)
                                                                .anyMatch(
                                                                        r.getFilename()::endsWith))
                                .toList();
                    }
                };
        var utc =
                new org.flywaydb.core.api.callback.Callback() {
                    public boolean supports(
                            org.flywaydb.core.api.callback.Event e,
                            org.flywaydb.core.api.callback.Context c) {
                        return e == org.flywaydb.core.api.callback.Event.BEFORE_EACH_MIGRATE;
                    }

                    public boolean canHandleInTransaction(
                            org.flywaydb.core.api.callback.Event e,
                            org.flywaydb.core.api.callback.Context c) {
                        return true;
                    }

                    public String getCallbackName() {
                        return "v12-disposable-exact-connection";
                    }

                    public void handle(
                            org.flywaydb.core.api.callback.Event e,
                            org.flywaydb.core.api.callback.Context context) {
                        ds.target.check();
                        var migration = context.getMigrationInfo();
                        require(
                                migration != null
                                        && migration.getVersion() != null
                                        && sources.containsKey(migration.getScript()),
                                "V12_UNAPPROVED_MIGRATION_CALLBACK");
                        ds.target.migrationVersion(migration.getVersion().getVersion());
                        try (var s = context.getConnection().createStatement();
                                var r =
                                        s.executeQuery(
                                                "SELECT DATABASE(),@@server_uuid,@@session.time_zone")) {
                            require(
                                    r.next()
                                            && ds.target.schema().equals(r.getString(1))
                                            && ds.target.uuid().equals(r.getString(2))
                                            && "+00:00".equals(r.getString(3)),
                                    "V12_MIGRATION_CONNECTION_IDENTITY_OR_UTC_DRIFT");
                        } catch (SQLException error) {
                            throw new IllegalStateException("V12_MIGRATION_PREFLIGHT_FAILED");
                        }
                    }
                };
        return Flyway.configure()
                .dataSource(ds)
                .locations("classpath:v12-disposable-explicit-sources-only")
                .resourceProvider(provider)
                .javaMigrationClassProvider(Collections::emptyList)
                .callbacks(utc)
                .skipDefaultCallbacks(true)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .createSchemas(false)
                .outOfOrder(false)
                .validateOnMigrate(true)
                .validateMigrationNaming(true)
                .placeholderReplacement(false)
                .connectRetries(0)
                .lockRetryCount(0)
                .target(Integer.toString(stage))
                .load();
    }

    static MockEnvironment approvals(BoundDataSource ds) {
        var e = new MockEnvironment();
        e.withProperty(
                "sporthub.workflow.migrations.approved-mysql-port",
                Integer.toString(ds.target.serverPort()));
        e.setActiveProfiles("dev");
        e.withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("spring.datasource.url", ds.url)
                .withProperty("spring.datasource.username", ds.target.user(ds.identity))
                .withProperty("spring.datasource.password", ds.delegate.getPassword());
        if (ds.target instanceof V12ManualMysqlSupport.Target)
            e.withProperty("sporthub.v12.manual.utc-consent", "ACK_EXACT_SANDBOX_UTC_SESSION");
        e.withProperty("sporthub.workflow.v2.enabled", "true")
                .withProperty("sporthub.workflow.v2.rollout-approved", "true")
                .withProperty(
                        "sporthub.workflow.v2.approved-v8-sha256",
                        SeasonRegistrationCandidate.V8_SHA)
                .withProperty(
                        "sporthub.workflow.v2.approved-v9-sha256",
                        SeasonRegistrationCandidate.V9_SHA)
                .withProperty("sporthub.tournament.start.rollout-approved", "true")
                .withProperty(
                        "sporthub.tournament.start.approved-v10-sha256",
                        TournamentStartSchemaVerifier.SHA)
                .withProperty("sporthub.tournament.results.schema-verification-approved", "true")
                .withProperty(
                        "sporthub.tournament.results.approved-v11-sha256",
                        TournamentResultSchemaVerifier.SHA)
                .withProperty("sporthub.workflow.migrations.approved-schema", ds.target.schema())
                .withProperty("sporthub.workflow.migrations.approved-server-uuid", ds.target.uuid())
                .withProperty("sporthub.workflow.migrations.approved-mysql-version", "8.0.46")
                .withProperty("sporthub.workflow.migrations.migrator-definer", ds.target.definer())
                .withProperty("sporthub.tournament.unranked.schema-verification-approved", "true")
                .withProperty(
                        "sporthub.tournament.unranked.approved-v12-sha256",
                        TournamentUnrankedSchemaVerifier.SHA)
                .withProperty("sporthub.tournament.unranked.candidate-file", CANDIDATE);
        return e;
    }

    static long insert(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(s, args);
            s.executeUpdate();
            try (var r = s.getGeneratedKeys()) {
                require(r.next(), "V12_GENERATED_ID_REQUIRED");
                return r.getLong(1);
            }
        }
    }

    static int sql(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            bind(s, args);
            return s.executeUpdate();
        }
    }

    static void bind(PreparedStatement s, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Timestamp timestamp)
                s.setTimestamp(i + 1, timestamp, Calendar.getInstance(TimeZone.getTimeZone("UTC")));
            else s.setObject(i + 1, args[i]);
        }
    }

    static long number(DataSource ds, String sql, Object... args) throws SQLException {
        try (var c = ds.getConnection();
                var s = c.prepareStatement(sql)) {
            bind(s, args);
            try (var r = s.executeQuery()) {
                require(r.next(), "V12_SCALAR_REQUIRED");
                return r.getLong(1);
            }
        }
    }

    static IllegalStateException diagnostic(
            String phase, Throwable error, Collection<String> secrets) {

        return TournamentCurrentMysqlSupport.setupFailure("V12_" + phase, error, secrets);
    }
}
