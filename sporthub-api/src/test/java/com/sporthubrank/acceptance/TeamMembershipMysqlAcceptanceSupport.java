package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.resource.LoadableResource;
import org.flywaydb.core.api.resolver.MigrationResolver;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.core.internal.resource.StringResource;
import org.flywaydb.core.internal.resolver.sql.SqlMigrationResolver;
import org.flywaydb.core.internal.sqlscript.*;
import org.flywaydb.database.mysql.MySQLParser;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

final class TeamMembershipMysqlAcceptanceSupport {
    static final String PROPERTY = "sporthub.team.mysql.acceptance";
    static final String CONSENT = "APPLY_V1_V11_IN_EPHEMERAL_TESTCONTAINER";
    static final String IMAGE = "mysql:8.0.46",
            DATABASE = "membership_acceptance",
            RUNTIME = "membership_runtime";
    static final String MIGRATION = "membership_migration", FIXTURE = "membership_fixture";

    enum Identity {
        BOOTSTRAP("root"),
        MIGRATOR(MIGRATION),
        SETUP(FIXTURE),
        WRITER(RUNTIME);
        final String user;

        Identity(String user) {
            this.user = user;
        }

        static Identity of(String user) {
            return Arrays.stream(values())
                    .filter(identity -> identity.user.equals(user))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Unapproved test identity"));
        }
    }

    static final String V10 = "V10__tournament_roster_snapshot.READY-FOR-REVIEW.sql";
    static final String V11 = "V11__membership_registration_audits.READY-FOR-REVIEW.sql";

    static final Map<String, String> EXTRA_SHA =
            Map.of(
                    V10, "ffc3b888f99921e95c79a3c74988c8f75adc33cec6a7ab8cd7a65648dc5ed1a1",
                    V11, "69d3b6722a7b08c079533b67b1c2552abe7c2183aea79d3ed4b71c533f0d8f8e");

    record Source(String name, byte[] bytes, List<String> statements) {}

    private TeamMembershipMysqlAcceptanceSupport() {}

    static void consent() {
        if (!CONSENT.equals(System.getProperty(PROPERTY)))
            throw new IllegalStateException(
                    "Exact membership ephemeral acceptance consent required");
    }

    static <T> T afterConsent(Supplier<T> startup) {
        consent();
        return startup.get();
    }

    static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static List<Source> sources() throws Exception {
        for (String artifact : List.of("flyway-core", "flyway-mysql")) {
            var props = new Properties();
            try (var in =
                    TeamMembershipMysqlAcceptanceSupport.class.getResourceAsStream(
                            "/META-INF/maven/org.flywaydb/" + artifact + "/pom.properties")) {
                assertNotNull(in);
                props.load(in);
            }
            assertEquals("9.22.3", props.getProperty("version"));
        }

        var result = new ArrayList<Source>();
        for (var input : RankMysqlAcceptanceSupport.sources())
            result.add(new Source(input.name(), input.bytes().clone(), input.statements()));
        Path drafts =
                Path.of(System.getProperty("basedir", "."))
                        .toAbsolutePath()
                        .resolve("../docs/database/drafts/rank-create-season")
                        .normalize();
        for (String name : List.of(V10, V11)) {
            byte[] bytes = Files.readAllBytes(drafts.resolve(name));
            assertEquals(EXTRA_SHA.get(name), sha(bytes), "Unapproved draft bytes: " + name);
            result.add(new Source(name, bytes, parse(name, bytes)));
        }
        inventory(result);
        resolved(result);
        return List.copyOf(result);
    }

    static List<String> names() {
        var result = new ArrayList<>(List.of(RankMysqlAcceptanceSupport.BASE));
        result.addAll(List.of(RankMysqlAcceptanceSupport.DRAFTS));
        result.add(V10);
        result.add(V11);
        return List.copyOf(result);
    }

    static void inventory(List<Source> input) throws Exception {
        assertEquals(
                names(),
                input.stream().map(Source::name).toList(),
                "Exact ordered V1-V11 required");
        for (Source s : input) {
            Set<String> pins = RankMysqlAcceptanceSupport.BASE_SHA256.get(s.name());
            if (pins == null) pins = RankMysqlAcceptanceSupport.DRAFT_SHA256.get(s.name());
            if (pins == null) pins = Set.of(EXTRA_SHA.get(s.name()));
            assertTrue(pins.contains(sha(s.bytes())), "Source hash differs: " + s.name());
        }
    }

    private static final class Counted extends StringResource {
        long count;
        boolean eof;

        Counted(String sql) {
            super(sql);
        }

        @Override
        public Reader read() {
            return new FilterReader(super.read()) {
                @Override
                public int read() throws IOException {
                    int c = super.read();
                    if (c < 0) eof = true;
                    else count++;
                    return c;
                }

                @Override
                public int read(char[] b, int off, int len) throws IOException {
                    int c = super.read(b, off, len);
                    if (c < 0) eof = true;
                    else count += c;
                    return c;
                }
            };
        }
    }

    static List<String> parse(String name, byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        var input = new Counted(text);
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        var statements = new ArrayList<String>();
        try (var iterator = new MySQLParser(config, new ParsingContext()).parse(input)) {
            while (iterator.hasNext()) {
                var statement = iterator.next();
                statements.add(statement.getSql());
                assertFalse(
                        statement
                                .getSql()
                                .lines()
                                .anyMatch(line -> line.stripLeading().startsWith("DELIMITER ")));
            }
        }
        assertTrue(input.eof);
        assertEquals(text.length(), input.count);
        assertEquals(name.equals(V10) ? 10 : 19, statements.size(), name);
        assertEquals(
                name.equals(V10) ? 6 : 8,
                statements.stream().filter(s -> s.contains("CREATE TRIGGER ")).count());
        if (name.equals(V11)) {
            assertTrue(
                    statements
                            .getFirst()
                            .contains("CREATE PROCEDURE sporthub_v11_require_empty_capture"));
            assertTrue(
                    statements.stream()
                            .anyMatch(
                                    s -> s.contains("CALL sporthub_v11_require_empty_capture()")));
            assertTrue(
                    statements.stream()
                            .anyMatch(s -> s.contains("FOLLOWS tr_roster_member_insert")));
        }
        return List.copyOf(statements);
    }

    static final class Input extends StringResource {
        final String name;

        Input(Source s) {
            super(new String(s.bytes(), StandardCharsets.UTF_8));
            name = s.name();
        }

        @Override
        public String getFilename() {
            return name;
        }

        @Override
        public String getRelativePath() {
            return name;
        }

        @Override
        public String getAbsolutePath() {
            return name;
        }
    }

    static void resolved(List<Source> sources) {
        var resources = sources.stream().map(Input::new).toList();
        ResourceProvider provider =
                new ResourceProvider() {
                    @Override
                    public LoadableResource getResource(String name) {
                        return resources.stream()
                                .filter(r -> r.name.equals(name))
                                .findFirst()
                                .orElse(null);
                    }

                    @Override
                    public Collection<LoadableResource> getResources(
                            String prefix, String[] suffixes) {
                        return resources.stream()
                                .filter(
                                        r ->
                                                r.name.startsWith(prefix)
                                                        && Arrays.stream(suffixes)
                                                                .anyMatch(r.name::endsWith))
                                .map(r -> (LoadableResource) r)
                                .toList();
                    }
                };
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        var context = new ParsingContext();
        SqlScriptFactory scripts =
                (resource, mixed, ignored) ->
                        new ParserSqlScript(
                                new MySQLParser(config, context), resource, null, mixed);
        SqlScriptExecutorFactory forbidden =
                (connection, undo, batch, output) -> {
                    throw new AssertionError("Offline resolver cannot execute SQL");
                };
        var migrations =
                new SqlMigrationResolver(provider, forbidden, scripts, config, context)
                        .resolveMigrations(
                                new MigrationResolver.Context(
                                        config, provider, scripts, forbidden, null));
        assertEquals(11, migrations.size());
        int i = 0;
        for (var migration : migrations) {
            assertEquals("" + (i + 1), migration.getVersion().toString());
            assertEquals(names().get(i++), migration.getScript());
        }
    }

    static void staged(Path directory, List<Source> sources) throws Exception {
        inventory(sources);
        try (var paths = Files.walk(directory)) {
            var files = paths.filter(Files::isRegularFile).toList();
            assertEquals(11, files.size());
            assertTrue(files.stream().allMatch(p -> p.getParent().equals(directory)));
            assertEquals(
                    new HashSet<>(names()),
                    files.stream()
                            .map(p -> p.getFileName().toString())
                            .collect(java.util.stream.Collectors.toSet()));
        }
        for (Source source : sources)
            assertArrayEquals(source.bytes(), Files.readAllBytes(directory.resolve(source.name())));
    }

    private static final class BoundDataSource extends AbstractDataSource {
        final MySQLContainer<?> container;
        final String url;
        final DriverManagerDataSource delegate;
        final Identity identity;
        private boolean retired;

        BoundDataSource(MySQLContainer<?> container, String user, String password) {
            identity = Identity.of(user);
            this.container = Objects.requireNonNull(container);
            url = container.getJdbcUrl();
            verify();
            delegate = new DriverManagerDataSource(url, user, password);
            var properties = new Properties();
            properties.setProperty("connectionTimeZone", "UTC");
            properties.setProperty("forceConnectionTimeZoneToSession", "true");
            properties.setProperty("allowMultiQueries", "false");
            delegate.setConnectionProperties(properties);
        }

        void verify() {
            consent();
            if (retired) throw new IllegalStateException("Privileged test datasource retired");
            if (!container.isRunning()
                    || !IMAGE.equals(container.getDockerImageName())
                    || !DATABASE.equals(container.getDatabaseName()))
                throw new IllegalStateException("Approved live membership container required");
            int port = container.getMappedPort(3306);
            if (port <= 0
                    || port > 65535
                    || port == 3306
                    || url == null
                    || !url.equals(container.getJdbcUrl()))
                throw new IllegalStateException("Dynamic container endpoint required");
            try {
                URI endpoint = URI.create(url.substring("jdbc:".length()));
                if (!url.startsWith("jdbc:mysql://")
                        || !"mysql".equals(endpoint.getScheme())
                        || endpoint.getRawUserInfo() != null
                        || !Objects.equals(container.getHost(), endpoint.getHost())
                        || endpoint.getPort() != port
                        || !('/' + DATABASE).equals(endpoint.getPath()))
                    throw new IllegalArgumentException();
            } catch (RuntimeException invalid) {
                throw new IllegalStateException("Container JDBC endpoint mismatch");
            }
        }

        @Override
        public Connection getConnection() throws SQLException {
            verify();
            return delegate.getConnection();
        }

        @Override
        public Connection getConnection(String user, String password) throws SQLException {
            verify();
            throw new SQLException("Alternate credentials forbidden");
        }
    }

    static DataSource datasource(MySQLContainer<?> container, String user, String password) {
        consent();
        return new BoundDataSource(container, user, password);
    }

    static void provenance(DataSource ds) {
        consent();
        if (!(ds instanceof BoundDataSource bound))
            throw new IllegalStateException("Guard-created container datasource required");
        bound.verify();
    }

    static void requireIdentity(DataSource ds, Identity expected) {
        provenance(ds);
        if (((BoundDataSource) ds).identity != expected)
            throw new IllegalStateException("Incorrect test datasource identity");
    }

    static void retire(DataSource ds) {
        provenance(ds);
        ((BoundDataSource) ds).retired = true;
    }

    static void currentIdentity(DataSource ds, Identity expected) throws SQLException {
        requireIdentity(ds, expected);
        assertEquals(expected.user + "@%", rows(ds, "SELECT CURRENT_USER()").getFirst().getFirst());
    }

    static Flyway flyway(DataSource ds, String target, Path directory, List<Source> sources)
            throws Exception {
        requireIdentity(ds, Identity.MIGRATOR);
        if (!Set.of("9", "10", "11").contains(target))
            throw new IllegalArgumentException("Unsupported test target");
        staged(directory, sources);
        resolved(sources);
        return Flyway.configure()
                .dataSource(ds)
                .locations("filesystem:" + directory.toAbsolutePath().toString().replace('\\', '/'))
                .target(target)
                .cleanDisabled(true)
                .createSchemas(false)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .outOfOrder(false)
                .placeholderReplacement(false)
                .skipDefaultCallbacks(true)
                .load();
    }

    static void history(DataSource ds, List<Source> sources, int count) throws SQLException {
        try (var c = ds.getConnection();
                var p = c.createStatement();
                var rows =
                        p.executeQuery(
                                "SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
            int i = 0;
            while (rows.next()) {
                assertTrue(i < count);
                Source source = sources.get(i);
                assertEquals("" + (++i), rows.getString(1));
                assertEquals(source.name(), rows.getString(2));
                assertTrue(rows.getBoolean(4));
                assertEquals(
                        org.flywaydb.core.internal.resolver.ChecksumCalculator.calculate(
                                new Input(source)),
                        rows.getInt(3));
            }
            assertEquals(count, i);
        }
    }

    static int sql(DataSource ds, String query, Object... args) throws SQLException {
        try (var c = ds.getConnection();
                var p = c.prepareStatement(query)) {
            bind(p, args);
            return p.executeUpdate();
        }
    }

    static void bind(PreparedStatement p, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
    }

    static List<List<String>> rows(DataSource ds, String query, Object... args)
            throws SQLException {
        try (var c = ds.getConnection();
                var p = c.prepareStatement(query)) {
            bind(p, args);
            try (var r = p.executeQuery()) {
                var result = new ArrayList<List<String>>();
                while (r.next()) {
                    var row = new ArrayList<String>();
                    for (int i = 1; i <= r.getMetaData().getColumnCount(); i++)
                        row.add(r.getString(i));
                    result.add(row);
                }
                return result;
            }
        }
    }

    static long number(DataSource ds, String query, Object... args) throws SQLException {
        return Long.parseLong(rows(ds, query, args).getFirst().getFirst());
    }

    static String databaseScope() {
        return "`" + DATABASE.replace("_", "\\_") + "`.*";
    }

    static String table(String name) {
        if (!name.matches("[a-z_]+"))
            throw new IllegalArgumentException("Fixed table identifier required");
        return "`" + DATABASE + "`.`" + name + "`";
    }

    static String account(Identity identity) {
        return "'" + identity.user + "'@'%'";
    }

    static final Set<String> MIGRATION_PRIVILEGES =
            Set.of(
                    "CREATE",
                    "ALTER",
                    "INSERT",
                    "REFERENCES",
                    "TRIGGER",
                    "CREATE ROUTINE",
                    "ALTER ROUTINE",
                    "EXECUTE",
                    "SELECT");

    static List<String> migrationGrants() {

        return List.of(
                "GRANT CREATE,ALTER,INSERT,REFERENCES,TRIGGER,CREATE ROUTINE,ALTER ROUTINE,EXECUTE,SELECT ON "
                        + databaseScope()
                        + " TO "
                        + account(Identity.MIGRATOR),
                "GRANT CREATE,UPDATE ON "
                        + table("court_schedules")
                        + " TO "
                        + account(Identity.MIGRATOR),
                "GRANT CREATE,UPDATE ON "
                        + table("flyway_schema_history")
                        + " TO "
                        + account(Identity.MIGRATOR));
    }

    static List<String> scenarioGrants() {
        var grants = new ArrayList<String>();
        grants.add("GRANT SELECT ON " + databaseScope() + " TO " + account(Identity.SETUP));
        Map<String, String> fixtureDml =
                Map.ofEntries(
                        Map.entry("users", "INSERT,UPDATE"),
                        Map.entry("sports", "INSERT"),
                        Map.entry("teams", "INSERT,UPDATE"),
                        Map.entry("tournaments", "INSERT,UPDATE"),
                        Map.entry("tournament_teams", "INSERT"),
                        Map.entry("user_sport_ranks", "INSERT"),
                        Map.entry("team_members", "INSERT,UPDATE,DELETE"),
                        Map.entry("team_membership_audits", "UPDATE,DELETE"),
                        Map.entry("tournament_roster_submissions", "INSERT,UPDATE"),
                        Map.entry("tournament_team_members", "INSERT"));
        fixtureDml.forEach(
                (name, privileges) ->
                        grants.add(
                                "GRANT "
                                        + privileges
                                        + " ON "
                                        + table(name)
                                        + " TO "
                                        + account(Identity.SETUP)));

        for (String name : List.of("data_locks", "data_lock_waits", "threads"))
            grants.add(
                    "GRANT SELECT ON `performance_schema`.`"
                            + name
                            + "` TO "
                            + account(Identity.SETUP));
        grants.add("GRANT SELECT ON " + databaseScope() + " TO " + account(Identity.WRITER));
        grants.add(
                "GRANT INSERT,UPDATE ON "
                        + table("team_members")
                        + " TO "
                        + account(Identity.WRITER));
        grants.add(
                "GRANT INSERT ON "
                        + table("team_membership_audits")
                        + " TO "
                        + account(Identity.WRITER));
        return List.copyOf(grants);
    }

    static void bootstrapAccounts(DataSource bootstrap, Map<Identity, String> passwords)
            throws SQLException {
        requireIdentity(bootstrap, Identity.BOOTSTRAP);
        assertEquals(DATABASE, rows(bootstrap, "SELECT DATABASE()").getFirst().getFirst());
        assertEquals(
                0,
                number(bootstrap, "SELECT @@partial_revokes"),
                "Database GRANT pattern escaping requires default partial_revokes=OFF");
        assertEquals(
                Set.of(Identity.MIGRATOR, Identity.SETUP, Identity.WRITER), passwords.keySet());
        for (var entry : passwords.entrySet()) {
            assertTrue(entry.getValue().matches("[0-9a-f]{32}"));
            sql(
                    bootstrap,
                    "CREATE USER "
                            + account(entry.getKey())
                            + " IDENTIFIED BY '"
                            + entry.getValue()
                            + "'");
        }
        for (String grant : migrationGrants()) sql(bootstrap, grant);
    }

    static void finishProvisioning(DataSource bootstrap) throws SQLException {
        requireIdentity(bootstrap, Identity.BOOTSTRAP);

        for (String grant : scenarioGrants()) sql(bootstrap, grant);
    }

    static void migrationPrivileges(DataSource ds) throws SQLException {
        currentIdentity(ds, Identity.MIGRATOR);
        assertEquals(
                0,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.user_privileges WHERE grantee=? AND privilege_type<>'USAGE'",
                        account(Identity.MIGRATOR)));
        var schema =
                rows(
                        ds,
                        "SELECT REPLACE(table_schema,CHAR(92),''),privilege_type,is_grantable FROM information_schema.schema_privileges WHERE grantee=?",
                        account(Identity.MIGRATOR));
        assertEquals(
                MIGRATION_PRIVILEGES,
                schema.stream()
                        .map(row -> row.get(1))
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(MIGRATION_PRIVILEGES.size(), schema.size());
        assertTrue(
                schema.stream()
                        .allMatch(row -> row.get(0).equals(DATABASE) && row.get(2).equals("NO")));
        assertEquals(
                Set.of(
                        List.of("court_schedules", "CREATE", "NO"),
                        List.of("court_schedules", "UPDATE", "NO"),
                        List.of("flyway_schema_history", "CREATE", "NO"),
                        List.of("flyway_schema_history", "UPDATE", "NO")),
                new HashSet<>(
                        rows(
                                ds,
                                "SELECT table_name,privilege_type,is_grantable FROM information_schema.table_privileges WHERE grantee=?",
                                account(Identity.MIGRATOR))));
    }

    static void evidence(Path directory, Throwable failure, DataSource admin) throws Exception {
        var text =
                new StringBuilder("DDL implicit commit: no transactional DDL rollback assumed.\n");
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            text.append("type=").append(cause.getClass().getName()).append('\n');
            if (cause instanceof SQLException sql)
                text.append("SQLState=")
                        .append(sql.getSQLState())
                        .append(" vendor=")
                        .append(sql.getErrorCode())
                        .append('\n');
            if (cause
                    instanceof org.flywaydb.core.internal.sqlscript.FlywaySqlScriptException script)
                script.getMessage()
                        .lines()
                        .filter(
                                line ->
                                        line.startsWith("Line ")
                                                || line.startsWith("Location")
                                                || line.startsWith("Migration V"))
                        .forEach(line -> text.append(line).append('\n'));
        }
        Files.writeString(directory.resolve("failure-" + UUID.randomUUID() + ".txt"), text);
        if (admin != null)
            for (String query :
                    List.of(
                            "SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank",
                            "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name",
                            "SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema=DATABASE() ORDER BY trigger_name")) {
                try {
                    Files.writeString(
                            directory.resolve("partial-" + UUID.randomUUID() + ".txt"),
                            query + "\n" + rows(admin, query));
                } catch (SQLException unavailable) {
                    failure.addSuppressed(unavailable);
                }
            }
    }

    static final class Unit implements AutoCloseable {
        final LocalContainerEntityManagerFactoryBean factory =
                new LocalContainerEntityManagerFactoryBean();
        final EntityManagerFactory emf;
        final EntityManager em;
        final JpaTransactionManager manager;
        final TransactionTemplate tx;
        final Identity identity;

        Unit(DataSource ds) {
            provenance(ds);
            identity = ((BoundDataSource) ds).identity;
            if (identity != Identity.SETUP && identity != Identity.WRITER)
                throw new IllegalStateException("Fixture/runtime JPA identity required");
            factory.setDataSource(ds);
            factory.setPersistenceUnitName("membership-v11-acceptance-only");
            factory.setPackagesToScan("com.sporthub.entity", "com.sporthubrank.persistence");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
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
                RankMysqlAcceptanceSupport.cleanup(failure, factory::destroy, () -> {});
                throw failure;
            }
            em = SharedEntityManagerCreator.createSharedEntityManager(emf);
            manager = new JpaTransactionManager(emf);
            tx = new TransactionTemplate(manager);
        }

        JpaSportTransactionRunner runner(EntityManager context) {
            var repos = new JpaRepositoryFactory(context);
            return new JpaSportTransactionRunner(
                    context,
                    manager,
                    repos.getRepository(SportRepository.class),
                    repos.getRepository(RankSeasonJpaRepository.class),
                    repos.getRepository(UserRepository.class),
                    repos.getRepository(UserSportRankRepository.class));
        }

        JpaTeamMembershipWriter writer(Clock clock) {
            return writer(em, clock);
        }

        JpaTeamMembershipWriter writer(EntityManager context, Clock clock) {
            if (identity != Identity.WRITER)
                throw new IllegalStateException("Membership writer requires runtime-test identity");
            return new JpaTeamMembershipWriter(
                    new com.sporthubrank.persistence.JpaTeamMembershipTransaction(
                            context,
                            manager,
                            new JpaRepositoryFactory(context).getRepository(SportRepository.class)),
                    context,
                    clock);
        }

        @Override
        public void close() {
            factory.destroy();
        }
    }
}
