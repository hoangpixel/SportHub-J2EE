package com.sporthubrank.acceptance;

import com.sporthub.config.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.*;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

final class TournamentCurrentMysqlSupport {
    static final String PROPERTY = "sporthub.tournament.mysql.acceptance",
            CONSENT = "APPLY_REPLACEMENT_V2_V1_V9_IN_EPHEMERAL_MYSQL";
    static final String IMAGE = "mysql:8.0.46",
            SCHEMA = "tournament_registration_acceptance",
            TICK = String.valueOf((char) 96);
    static final Instant NOW = Instant.parse("2026-11-29T10:00:00.123456Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    enum Identity {
        BOOTSTRAP,
        MIGRATOR,
        FIXTURE,
        RUNTIME
    }

    static String user(Identity id) {
        return switch (id) {
            case BOOTSTRAP -> "root";
            case MIGRATOR -> "tc_tr_migrator";
            case FIXTURE -> "tc_tr_fixture";
            case RUNTIME -> "tc_tr_runtime";
        };
    }

    static void consent() {
        require(
                CONSENT.equals(System.getProperty(PROPERTY)),
                "EXPLICIT_CURRENT_LINEAGE_CONSENT_REQUIRED");
    }

    static <T> T afterConsent(Supplier<T> action) {
        consent();
        return action.get();
    }

    static void endpoint(
            String host, int port, String schema, boolean running, String containerId) {
        require(
                Set.of("localhost", "127.0.0.1").contains(host)
                        && port > 0
                        && port <= 65535
                        && port != 3306
                        && SCHEMA.equals(schema)
                        && running
                        && containerId != null
                        && containerId.matches("[0-9a-f]{64}"),
                "EPHEMERAL_CONTAINER_TARGET_REQUIRED");
    }

    static SortedMap<String, byte[]> sources() throws Exception {
        var runtime =
                runtimeSources(
                        new PathMatchingResourcePatternResolver()
                                .getResources("classpath*:db/migration/*"));
        Path root = Path.of("..").toRealPath(),
                drafts = root.resolve("docs/database/drafts/season-registration-v2").toRealPath();
        require(drafts.startsWith(root), "CANDIDATE_PATH_OUTSIDE_WORKSPACE");
        var sources =
                acceptanceSources(
                        runtime,
                        candidate(drafts, "V8__season_enrollment_workflow.READY-FOR-REVIEW.sql"),
                        candidate(
                                drafts, "V9__registration_approval_workflow.READY-FOR-REVIEW.sql"));
        for (var entry : runtime.entrySet()) {
            Path file =
                    Path.of("src/main/resources/db/migration")
                            .toRealPath()
                            .resolve(entry.getKey())
                            .toRealPath();
            require(
                    Arrays.equals(Files.readAllBytes(file), entry.getValue()),
                    "STALE_CLASSPATH_MIGRATION_BYTES");
        }
        return sources;
    }

    static Map<String, byte[]> runtimeSources(org.springframework.core.io.Resource[] resources)
            throws Exception {
        var discovered = new ArrayList<RuntimeMigrationSelection.Source>();
        boolean attributes = false;
        for (var resource : resources) {
            String name = resource.getFilename();
            if (".gitattributes".equals(name)) {
                require(!attributes, "DUPLICATE_RUNTIME_RESOURCE");
                attributes = true;
                continue;
            }
            require(name != null && name.endsWith(".sql"), "UNEXPECTED_RUNTIME_RESOURCE");
            try (var in = resource.getInputStream()) {
                discovered.add(new RuntimeMigrationSelection.Source(name, in.readAllBytes()));
            }
        }
        var all = new LinkedHashMap<>(RuntimeMigrationSelection.repositoryInventory(discovered));
        all.remove(TournamentUnrankedSchemaVerifier.SCRIPT);
        return Collections.unmodifiableMap(all);
    }

    static SortedMap<String, byte[]> acceptanceSources(
            Map<String, byte[]> runtime, byte[] eight, byte[] nine) {
        var authenticated =
                RuntimeMigrationSelection.inventory(
                        runtime.entrySet().stream()
                                .map(
                                        e ->
                                                new RuntimeMigrationSelection.Source(
                                                        e.getKey(), e.getValue()))
                                .toList());
        require(
                Arrays.equals(eight, authenticated.get(SeasonRegistrationCandidate.V8))
                        && Arrays.equals(nine, authenticated.get(SeasonRegistrationCandidate.V9)),
                "REVIEWED_CANDIDATE_RUNTIME_MISMATCH");
        var sources = new TreeMap<String, byte[]>();
        for (String name : SeasonCompatibilityCandidate.baseline().keySet())
            sources.put(name, authenticated.get(name));
        sources.put(SeasonRegistrationCandidate.V8, eight);
        sources.put(SeasonRegistrationCandidate.V9, nine);
        sourceInventory(sources);
        return sources;
    }

    static SortedMap<String, String> sourceInventory(Map<String, byte[]> sources) {
        return SeasonRegistrationCandidate.inventory(sources);
    }

    static int historyStage(
            SortedMap<String, byte[]> sources,
            List<SeasonRegistrationCandidate.Applied> facts,
            int stage) {
        sourceInventory(sources);
        require(
                Set.of(7, 8, 9).contains(stage) && facts.size() == stage,
                "EXACT_STAGE_HISTORY_REQUIRED");
        int i = 0;
        for (var e : sources.entrySet()) {
            if (i == stage) break;
            var f = facts.get(i++);
            require(
                    f.rank() == i
                            && Integer.toString(i).equals(f.version())
                            && e.getKey().equals(f.script())
                            && f.success()
                            && "SQL".equals(f.type())
                            && f.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            e.getKey(),
                                            new String(e.getValue(), StandardCharsets.UTF_8)),
                    "STAGE_HISTORY_DRIFT");
        }
        return stage;
    }

    private static byte[] candidate(Path dir, String name) throws Exception {
        Path f = dir.resolve(name).toRealPath();
        require(f.getParent().equals(dir), "CANDIDATE_SYMLINK_REJECTED");
        return Files.readAllBytes(f);
    }

    static MySQLContainer<?> container() {
        return afterConsent(
                () -> {
                    MySQLContainer<?> c = new MySQLContainer<>(DockerImageName.parse(IMAGE));
                    c.withDatabaseName(SCHEMA);
                    c.withUsername("root");
                    c.withPassword(UUID.randomUUID().toString());
                    c.withReuse(false);
                    c.withCommand(
                            "--log-bin-trust-function-creators=1",
                            "--performance-schema=ON",
                            "--character-set-server=utf8mb4",
                            "--collation-server=utf8mb4_0900_ai_ci",
                            "--default-time-zone=+00:00",
                            "--sql-mode=STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
                    return c;
                });
    }

    static final class Target {
        final MySQLContainer<?> container;
        final AtomicReference<String> uuid = new AtomicReference<>();

        Target(MySQLContainer<?> c) {
            consent();
            container = Objects.requireNonNull(c);
            check();
        }

        void check() {
            consent();
            endpoint(
                    container.getHost(),
                    container.getMappedPort(3306),
                    container.getDatabaseName(),
                    container.isRunning(),
                    container.getContainerId());
            require(IMAGE.equals(container.getDockerImageName()), "PINNED_IMAGE_REQUIRED");
        }
    }

    static final class BoundDataSource extends AbstractDataSource {
        private final Target target;
        private final Identity identity;
        private final DriverManagerDataSource delegate;
        private boolean retired;
        final Map<Long, Long> connections = new ConcurrentHashMap<>();

        BoundDataSource(Target t, Identity id, String password) {
            t.check();
            target = t;
            identity = id;
            delegate =
                    new DriverManagerDataSource(
                            "jdbc:mysql://"
                                    + t.container.getHost()
                                    + ":"
                                    + t.container.getMappedPort(3306)
                                    + "/"
                                    + SCHEMA
                                    + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true",
                            user(id),
                            password);
        }

        void retire() {
            retired = true;
        }

        @Override
        public Connection getConnection() throws SQLException {
            require(!retired, "RETIRED_DATASOURCE");
            target.check();
            Connection c;
            try {
                c = delegate.getConnection();
            } catch (SQLException failure) {
                throw new SQLException(
                        "EPHEMERAL_CONNECTION_REJECTED",
                        failure.getSQLState(),
                        failure.getErrorCode());
            }
            try (var s = c.createStatement();
                    var r =
                            s.executeQuery(
                                    "SELECT DATABASE(),VERSION(),@@server_uuid,CURRENT_USER(),@@foreign_key_checks,@@unique_checks,@@session.time_zone,CONNECTION_ID(),@@session.sql_mode")) {
                require(
                        r.next()
                                && SCHEMA.equals(c.getCatalog())
                                && SCHEMA.equals(r.getString(1))
                                && "8.0.46".equals(r.getString(2))
                                && r.getString(4).startsWith(user(identity) + "@")
                                && r.getInt(5) == 1
                                && r.getInt(6) == 1
                                && "+00:00".equals(r.getString(7))
                                && r.getString(9).contains("STRICT_TRANS_TABLES")
                                && r.getString(9).contains("NO_ENGINE_SUBSTITUTION"),
                        "CONNECTION_IDENTITY_REJECTED");
                String uuid = r.getString(3);
                require(uuid != null && uuid.matches("[0-9a-f-]{36}"), "SERVER_UUID_REQUIRED");
                target.uuid.compareAndSet(null, uuid);
                require(uuid.equals(target.uuid.get()), "SERVER_UUID_CHANGED");
                connections.put(Thread.currentThread().threadId(), r.getLong(8));
                return c;
            } catch (Throwable failure) {
                try {
                    c.close();
                } catch (SQLException suppressed) {
                    failure.addSuppressed(suppressed);
                }
                if (failure instanceof SQLException sql) throw sql;
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new SQLException("CONNECTION_GUARD_FAILED");
            }
        }

        @Override
        public Connection getConnection(String u, String p) throws SQLException {
            throw new SQLFeatureNotSupportedException("CREDENTIAL_OVERRIDE_FORBIDDEN");
        }
    }

    static BoundDataSource datasource(Target t, Identity id, String password) {
        return new BoundDataSource(t, id, password);
    }

    static List<List<Object>> rows(DataSource ds, String sql, Object... args) throws SQLException {
        try (var c = ds.getConnection()) {
            return rows(c, sql, args);
        }
    }

    static List<List<Object>> rows(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            bind(s, args);
            try (var r = s.executeQuery()) {
                var all = new ArrayList<List<Object>>();
                while (r.next()) {
                    var row = new ArrayList<Object>();
                    for (int i = 1; i <= r.getMetaData().getColumnCount(); i++)
                        row.add(r.getObject(i));
                    all.add(Collections.unmodifiableList(row));
                }
                return List.copyOf(all);
            }
        }
    }

    static long number(DataSource ds, String sql, Object... args) throws SQLException {
        return ((Number) rows(ds, sql, args).getFirst().getFirst()).longValue();
    }

    static int sql(DataSource ds, String sql, Object... args) throws SQLException {
        try (var c = ds.getConnection()) {
            return sql(c, sql, args);
        }
    }

    static int sql(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            bind(s, args);
            return s.executeUpdate();
        }
    }

    static long insert(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(s, args);
            s.executeUpdate();
            try (var r = s.getGeneratedKeys()) {
                require(r.next(), "GENERATED_ID_REQUIRED");
                return r.getLong(1);
            }
        }
    }

    private static void bind(PreparedStatement s, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
    }

    static String table(String name) {
        require(name.matches("[a-z_]+"), "INVALID_TABLE");
        return TICK + SCHEMA + TICK + "." + TICK + name + TICK;
    }

    static String scope() {
        return TICK + SCHEMA.replace("_", "\\_") + TICK + ".*";
    }

    static String account(Identity id) {
        return "'" + user(id) + "'@'%'";
    }

    static void provision(BoundDataSource root, Map<Identity, String> passwords)
            throws SQLException {
        require(root.identity == Identity.BOOTSTRAP, "BOOTSTRAP_ONLY");
        require(number(root, "SELECT @@partial_revokes") == 0, "PARTIAL_REVOKES_UNSUPPORTED");
        for (Identity id : List.of(Identity.MIGRATOR, Identity.FIXTURE, Identity.RUNTIME)) {
            String password = passwords.get(id);
            require(
                    password != null && password.matches("[0-9a-f]{32}"),
                    "EPHEMERAL_PASSWORD_REQUIRED");
            sql(root, "CREATE USER " + account(id) + " IDENTIFIED BY '" + password + "'");
        }
        sql(
                root,
                "GRANT CREATE,ALTER,INDEX,REFERENCES,SELECT,INSERT,TRIGGER,CREATE VIEW,SHOW VIEW ON "
                        + scope()
                        + " TO "
                        + account(Identity.MIGRATOR));
        for (String name : List.of("court_schedules", "flyway_schema_history"))
            sql(
                    root,
                    "GRANT CREATE,UPDATE ON " + table(name) + " TO " + account(Identity.MIGRATOR));
    }

    static final Map<String, Set<String>> WRITES =
            Map.ofEntries(
                    Map.entry("team_members", Set.of("INSERT", "UPDATE")),
                            Map.entry("team_membership_audits", Set.of("INSERT")),
                    Map.entry("tournament_registration_requests", Set.of("INSERT", "UPDATE")),
                            Map.entry("tournament_registration_nominations", Set.of("INSERT")),
                    Map.entry("tournament_approved_rosters", Set.of("INSERT", "UPDATE")),
                            Map.entry("tournament_approved_players", Set.of("INSERT")),
                    Map.entry("registration_workflow_commands", Set.of("INSERT")),
                            Map.entry("tournament_teams", Set.of("INSERT")),
                    Map.entry("tournament_official_entries", Set.of("INSERT")),
                            Map.entry("tournament_materialization_receipts", Set.of("INSERT")),
                    Map.entry("tournament_season_bindings", Set.of("UPDATE")),
                            Map.entry("tournament_registration_closures", Set.of("INSERT")));

    static List<String> fixtureTables() {
        return List.of(
                "users",
                "sports",
                "teams",
                "roles",
                "permissions",
                "user_roles",
                "role_permissions",
                "user_sport_ranks",
                "rank_seasons",
                "user_season_enrollments",
                "rank_season_lifecycle_audits",
                "tournaments",
                "tournament_season_bindings",
                "tournament_teams",
                "tournament_registration_requests",
                "tournament_registration_nominations",
                "registration_workflow_commands",
                "tournament_approved_rosters",
                "tournament_approved_players",
                "tournament_official_entries",
                "tournament_materialization_receipts",
                "team_members",
                "team_membership_audits");
    }

    static void scenarioGrants(BoundDataSource root) throws SQLException {
        require(root.identity == Identity.BOOTSTRAP, "BOOTSTRAP_ONLY");
        for (Identity id : List.of(Identity.FIXTURE, Identity.RUNTIME))
            for (var entry : expectedGrants(id).entrySet())
                if (!entry.getKey().equals("*.*")) {
                    String[] object = entry.getKey().split("\\.");
                    sql(
                            root,
                            "GRANT "
                                    + String.join(",", entry.getValue())
                                    + " ON "
                                    + TICK
                                    + object[0]
                                    + TICK
                                    + "."
                                    + TICK
                                    + object[1]
                                    + TICK
                                    + " TO "
                                    + account(id));
                }
    }

    static void verifyGrants(BoundDataSource ds) throws SQLException {
        grantFacts(
                ds.identity,
                rows(ds, "SHOW GRANTS").stream().map(r -> r.getFirst().toString()).toList());
    }

    static Map<String, Set<String>> expectedGrants(Identity id) {
        require(id != Identity.BOOTSTRAP, "SCOPED_IDENTITY_REQUIRED");
        var expected = new TreeMap<String, Set<String>>();
        expected.put("*.*", Set.of("USAGE"));
        if (id == Identity.MIGRATOR) {
            expected.put(
                    SCHEMA + ".*",
                    Set.of(
                            "CREATE",
                            "ALTER",
                            "INDEX",
                            "REFERENCES",
                            "SELECT",
                            "INSERT",
                            "TRIGGER",
                            "CREATE VIEW",
                            "SHOW VIEW"));
            for (String t : List.of("court_schedules", "flyway_schema_history"))
                expected.put(SCHEMA + "." + t, Set.of("CREATE", "UPDATE"));
        } else if (id == Identity.FIXTURE) {
            for (String t :
                    TournamentCurrentMysqlMetadata.model(uncheckedSources()).tables().keySet())
                expected.put(SCHEMA + "." + t, Set.of("SELECT"));
            expected.put(SCHEMA + ".flyway_schema_history", Set.of("SELECT"));
            for (String t : fixtureTables())
                expected.put(SCHEMA + "." + t, Set.of("SELECT", "INSERT", "UPDATE", "DELETE"));
            for (String t : List.of("data_locks", "data_lock_waits", "threads"))
                expected.put("performance_schema." + t, Set.of("SELECT"));
        } else
            for (String t :
                    TournamentCurrentMysqlMetadata.model(uncheckedSources()).tables().keySet()) {
                var rights = new TreeSet<String>(Set.of("SELECT"));
                rights.addAll(WRITES.getOrDefault(t, Set.of()));
                expected.put(SCHEMA + "." + t, Set.copyOf(rights));
            }
        return expected;
    }

    private static SortedMap<String, byte[]> uncheckedSources() {
        try {
            return sources();
        } catch (Exception e) {
            throw new IllegalStateException("CURRENT_SOURCE_REQUIRED");
        }
    }

    static void grantFacts(Identity id, List<String> grants) {
        var actual = new TreeMap<String, Set<String>>();
        for (String grant : grants) {
            var m = java.util.regex.Pattern.compile("^GRANT (.+) ON (.+) TO (.+)$").matcher(grant);
            require(m.matches(), "ROLE_OR_UNVERIFIABLE_GRANT_REJECTED");
            String object = m.group(2).replace(TICK, "").replace("\\_", "_");
            String recipient = m.group(3).replace(TICK, "").replace("'", "");
            require(recipient.equals(user(id) + "@%"), "GRANT_IDENTITY_REJECTED");
            var rights = new TreeSet<>(Arrays.asList(m.group(1).split(",\\s*")));
            require(actual.put(object, rights) == null, "DUPLICATE_GRANT_SCOPE_REJECTED");
        }
        require(actual.equals(expectedGrants(id)), "EXACT_SCOPED_GRANTS_REQUIRED");
    }

    static Flyway flyway(DataSource ds, SortedMap<String, byte[]> sources, int target) {
        consent();
        require(Set.of(7, 8, 9).contains(target), "EXACT_MIGRATION_TARGET_REQUIRED");
        require(
                ds instanceof BoundDataSource b && b.identity == Identity.MIGRATOR,
                "MIGRATOR_REQUIRED");
        sourceInventory(sources);
        var resources = new TreeMap<String, LoadableResource>();
        sources.forEach(
                (n, b) ->
                        resources.put(
                                n,
                                MembershipMigrationManifest.resource(
                                        n, new String(b, StandardCharsets.UTF_8))));
        ResourceProvider provider =
                new ResourceProvider() {
                    public LoadableResource getResource(String n) {
                        return resources.get(n);
                    }

                    public Collection<LoadableResource> getResources(String p, String[] s) {
                        return resources.values().stream()
                                .filter(
                                        r ->
                                                r.getFilename().startsWith(p)
                                                        && Arrays.stream(s)
                                                                .anyMatch(
                                                                        r.getFilename()::endsWith))
                                .toList();
                    }
                };
        return Flyway.configure()
                .dataSource(ds)
                .locations("classpath:current-tournament-acceptance-only")
                .resourceProvider(provider)
                .javaMigrationClassProvider(() -> List.of())
                .callbacks(new org.flywaydb.core.api.callback.Callback[0])
                .skipDefaultCallbacks(true)
                .placeholderReplacement(false)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .createSchemas(false)
                .outOfOrder(false)
                .validateOnMigrate(true)
                .validateMigrationNaming(true)
                .target(Integer.toString(target))
                .load();
    }

    static List<SeasonRegistrationCandidate.Applied> history(DataSource ds) throws SQLException {
        return rows(
                        ds,
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                .stream()
                .map(
                        r ->
                                new SeasonRegistrationCandidate.Applied(
                                        ((Number) r.get(0)).intValue(),
                                        (String) r.get(1),
                                        (String) r.get(2),
                                        ((Number) r.get(3)).intValue(),
                                        Boolean.TRUE.equals(r.get(4))
                                                || r.get(4) instanceof Number n
                                                        && n.intValue() == 1,
                                        (String) r.get(5)))
                .toList();
    }

    static final class CommitManager extends JpaTransactionManager {
        final AtomicBoolean loseAcknowledgment = new AtomicBoolean(),
                failBeforeCommit = new AtomicBoolean();

        CommitManager(EntityManagerFactory emf, DataSource ds) {
            super(emf);
            setDataSource(ds);
            setRollbackOnCommitFailure(true);
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (failBeforeCommit.compareAndSet(true, false))
                throw new TransactionSystemException("INJECTED_BEFORE_COMMIT");
            super.doCommit(status);
            if (loseAcknowledgment.compareAndSet(true, false))
                throw new TransactionSystemException("INJECTED_ACK_LOSS_AFTER_REAL_COMMIT");
        }
    }

    static final class Unit implements AutoCloseable {
        final LocalContainerEntityManagerFactoryBean factory =
                new LocalContainerEntityManagerFactoryBean();
        final EntityManagerFactory emf;
        final EntityManager em;
        final CommitManager manager;

        Unit(BoundDataSource ds) {
            consent();
            require(ds.identity == Identity.RUNTIME, "RUNTIME_UNIT_ONLY");
            var origin = User.class.getProtectionDomain().getCodeSource().getLocation();
            var scanner =
                    new PersistenceManagedTypesScanner(
                            new DefaultResourceLoader(),
                            name -> {
                                try {
                                    return origin.equals(
                                            Class.forName(name, false, User.class.getClassLoader())
                                                    .getProtectionDomain()
                                                    .getCodeSource()
                                                    .getLocation());
                                } catch (ClassNotFoundException e) {
                                    throw new IllegalStateException("MANAGED_TYPE_UNAVAILABLE");
                                }
                            });
            var base =
                    SeasonRegistrationCandidate.managedTypes(scanner.scan("com.sporthub.entity"));
            var names = new ArrayList<>(base.getManagedClassNames());
            factory.setManagedTypes(PersistenceManagedTypes.of(names, base.getManagedPackages()));
            factory.setPersistenceUnitName("current-tournament-v1-v9-only");
            factory.setDataSource(ds);
            var vendor = new HibernateJpaVendorAdapter();
            vendor.setDatabasePlatform("org.hibernate.dialect.MySQLDialect");
            vendor.setGenerateDdl(false);
            factory.setJpaVendorAdapter(vendor);
            factory.setJpaPropertyMap(
                    Map.of(
                            "hibernate.hbm2ddl.auto",
                            "validate",
                            "hibernate.jdbc.time_zone",
                            "UTC",
                            "hibernate.physical_naming_strategy",
                            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            try {
                factory.afterPropertiesSet();
                emf = Objects.requireNonNull(factory.getObject());
            } catch (RuntimeException | Error failure) {
                factory.destroy();
                throw failure;
            }
            em = SharedEntityManagerCreator.createSharedEntityManager(emf);
            manager = new CommitManager(emf, ds);
            WorkflowSchemaVerifier.unit(em, manager, ds);
            require(
                    emf.getMetamodel().entity(UserSeasonEnrollmentEntity.class) != null
                            && emf.getMetamodel()
                                            .entity(
                                                    com.sporthubrank.workflow
                                                            .WorkflowOfficialEntryEntity.class)
                                    != null,
                    "EXACT_CURRENT_MANAGED_TYPES_REQUIRED");
        }

        RegistrationWorkflowV2 writer(EntityManager context) {
            return new RegistrationWorkflowV2(
                    context, new WorkflowTransaction(context, manager), CLOCK);
        }

        JpaTeamMembershipWriter membership() {
            return new JpaTeamMembershipWriter(
                    new JpaTeamMembershipTransaction(
                            em,
                            manager,
                            new JpaRepositoryFactory(em).getRepository(SportRepository.class)),
                    em,
                    CLOCK);
        }

        @Override
        public void close() {
            factory.destroy();
        }
    }

    @FunctionalInterface
    interface Hook {
        void after(String method, Object[] args, Object result);
    }

    static EntityManager intercept(EntityManager delegate, Hook hook) {
        return (EntityManager)
                Proxy.newProxyInstance(
                        EntityManager.class.getClassLoader(),
                        new Class<?>[] {EntityManager.class, EntityManagerProxy.class},
                        (proxy, method, args) -> {
                            try {
                                Object value = method.invoke(delegate, args);
                                if (value instanceof Query q
                                        && method.getName().startsWith("create"))
                                    return queryHook(q, args[0].toString(), hook);
                                hook.after(
                                        method.getName(),
                                        args == null ? new Object[0] : args,
                                        value);
                                return value;
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                        });
    }

    static Query queryHook(Query delegate, String sql, Hook hook) {
        Class<?> type = delegate instanceof TypedQuery ? TypedQuery.class : Query.class;
        return (Query)
                Proxy.newProxyInstance(
                        Query.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> {
                            try {
                                Object value = method.invoke(delegate, args);
                                hook.after(method.getName(), new Object[] {sql}, value);
                                return value == delegate ? proxy : value;
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                        });
    }

    static IllegalStateException setupFailure(
            String phase, Throwable failure, Collection<String> secrets) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var details = new ArrayList<String>();
        String category = phase;
        int depth = 0;
        for (Throwable cause = failure;
                cause != null && depth < 12 && seen.add(cause);
                cause = cause.getCause()) {
            String type = cause.getClass().getName();
            if (type.contains("ImagePull")
                    || type.contains("ImageFetch")
                    || type.contains("ContainerFetch")
                    || type.contains("NotFoundException")
                            && Objects.toString(cause.getMessage(), "")
                                    .toLowerCase(Locale.ROOT)
                                    .contains("image")) category = "IMAGE_ACQUISITION";
            if (cause instanceof SQLException e
                    && e.getSQLState() != null
                    && e.getSQLState().startsWith("08")) category = "JDBC_CONNECTION";
            if (Objects.toString(cause.getMessage(), "").contains("CONNECTION_IDENTITY_REJECTED"))
                category = "TARGET_IDENTITY";
            String sql =
                    cause instanceof SQLException e
                            ? " SQLState="
                                    + Objects.toString(e.getSQLState(), "unknown")
                                    + " vendorCode="
                                    + e.getErrorCode()
                            : "";
            details.add(
                    "cause["
                            + (depth++)
                            + "]="
                            + type
                            + sql
                            + ": "
                            + redactDiagnostic(cause.getMessage(), secrets));
        }
        return new IllegalStateException(
                "CURRENT_V2_INSTALL_FAILED_STOP_WITHOUT_RETRY phase="
                        + phase
                        + " category="
                        + category
                        + " "
                        + String.join(" | ", details));
    }

    static String redactDiagnostic(String message, Collection<String> secrets) {
        String safe = Objects.toString(message, "<no message>");
        for (String secret :
                secrets.stream()
                        .filter(v -> v != null && !v.isEmpty())
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .toList()) safe = safe.replace(secret, "[REDACTED]");
        safe =
                safe.replaceAll(
                                "(?i)(?:jdbc:[a-z0-9]+:|https?://|tcp://|unix://|npipe://)[^\\s\\\"'<>]+",
                                "[REDACTED_ENDPOINT]")
                        .replaceAll("(?i)Bearer\\s+[^\\s,;]+", "Bearer [REDACTED]")
                        .replaceAll(
                                "(?i)\\b[\\w.-]*(?:password|passwd|pwd|secret|token|credential|username|authorization|api[_-]?key)[\\w.-]*\\s*[:=]\\s*(?:'[^']*'|\"[^\"]*\"|[^\\s,;]+)",
                                "[REDACTED_CREDENTIAL]")
                        .replaceAll(
                                "(?i)\\b(?:host|port|database|schema|server_uuid|user|url)\\s*[:=]\\s*(?:'[^']*'|\"[^\"]*\"|[^\\s,;]+)",
                                "[REDACTED_CONNECTION]")
                        .replaceAll("(?i)IDENTIFIED\\s+BY\\s+[^\\s,;]+", "IDENTIFIED BY [REDACTED]")
                        .replaceAll("'[^']*'@'[^']*'", "[REDACTED_IDENTITY]")
                        .replaceAll("'[^']*'|\"[^\"]*\"", "[REDACTED_QUOTED]")
                        .replaceAll(
                                "\\b[A-Za-z0-9_-]{12,}\\.[A-Za-z0-9_-]{12,}\\.[A-Za-z0-9_-]{12,}\\b",
                                "[REDACTED_TOKEN]")
                        .replaceAll(
                                "\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?::[0-9]+)?\\b",
                                "[REDACTED_ADDRESS]")
                        .replaceAll("(?i)\\b[a-z][a-z0-9.-]*:[0-9]{2,5}\\b", "[REDACTED_ADDRESS]")
                        .replaceAll("(?i)[a-z]:\\\\[^\\r\\n,;]+", "[REDACTED_PATH]")
                        .replaceAll("[\\r\\n\\t\\p{Cntrl}]", " ");
        return safe.length() > 2000 ? safe.substring(0, 2000) + " [TRUNCATED]" : safe;
    }

    static void require(boolean ok, String code) {
        if (!ok) throw new IllegalStateException(code);
    }
}
