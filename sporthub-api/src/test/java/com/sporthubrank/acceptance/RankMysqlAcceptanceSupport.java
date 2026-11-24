package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.net.JarURLConnection;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.zip.CRC32;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.resource.LoadableResource;
import org.flywaydb.core.api.resolver.MigrationResolver;
import org.flywaydb.core.internal.resolver.sql.SqlMigrationResolver;
import org.flywaydb.core.internal.sqlscript.ParserSqlScript;
import org.flywaydb.core.internal.sqlscript.SqlScriptFactory;
import org.flywaydb.core.internal.sqlscript.SqlScriptExecutorFactory;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.core.internal.resource.StringResource;
import org.flywaydb.database.mysql.MySQLParser;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ByteArrayResource;
import org.testcontainers.containers.MySQLContainer;

/** No static container, application configuration, environment credentials or fallback datasource. */
final class RankMysqlAcceptanceSupport {
    static final String PROPERTY = "sporthub.rank.mysql.acceptance";
    static final String CONSENT = "APPLY_V5_V6_IN_EPHEMERAL_TESTCONTAINER";
    static final String IMAGE = "mysql:8.0.46";
    static final String[] BASE = {"V1__core_schema.sql", "V2__password_reset.sql",
        "V3__venue_court_schedule.sql", "V4__court_reservations.sql"};
    static final int[] CRC = {-1525590702, -1355795529, 908248393, 1823476782};
    static final String[] DRAFTS = {"V5__rank_seasons.READY-FOR-REVIEW.sql",
        "V6__season_enrollments.READY-FOR-REVIEW.sql"};
    // Exact raw-byte source pins, NOT approval to apply. LF: dated parser audit;
    // CRLF: existing rank-mysql-harness-prepare evidence / drafts-sha256.txt.
    // Both literal byte variants are explicit for Linux CI / Windows checkout. No normalization.
    static final Map<String, Set<String>> DRAFT_SHA256 = Map.of(
        DRAFTS[0], Set.of("f58dd2293d977f6687e27894bce66206987b41c66c89b9b5cb3f289c4ee1cfd1",
            "00adca3f40e0b7f64cc224ce45747cc418abd5d79ed0bdd701ae6d6901c4e8fb"),
        DRAFTS[1], Set.of("b13cc5079e9036a8b80cbf0947a1778270fbb63b7afebf61a33288df05e6c357",
            "3eb7f2c8f1b742a7dc5c6996f4270a029a7810f6bbb67cb7153012e239f72b91"));

    static void requireDraftHash(String name, byte[] bytes) throws Exception {
        assertTrue(DRAFT_SHA256.getOrDefault(name, Set.of()).contains(sha(bytes)), "Unpinned draft raw SHA256: " + name);
    }

    /** Resource enumeration across every Maven classpath root, including directories and JARs.
     * Read snapshots with noncached JAR handles, closed before returning (Windows-safe).
     * Unsupported protocols and every unexpected file fail closed, including nested paths. */
    static Map<String, Resource> runtimeInventory(ClassLoader loader) throws IOException {
        var roots = loader.getResources("db/migration");
        var seen = new HashSet<String>(); var inventory = new LinkedHashMap<String, Resource>();
        while (roots.hasMoreElements()) {
            var root = roots.nextElement();
            if (!seen.add(root.toExternalForm())) continue;
            if (root.getProtocol().equals("file")) {
                Path directory;
                try { directory = Path.of(root.toURI()); }
                catch (java.net.URISyntaxException invalid) { throw new IOException(invalid); }
                try (var walk = Files.walk(directory)) {
                    for (Path file : walk.filter(Files::isRegularFile).toList()) {
                        String relative = directory.relativize(file).toString().replace('\\', '/');
                        runtimeName(relative);
                        runtimeResource(inventory, relative, Files.readAllBytes(file), file.toString());
                    }
                }
            } else if (root.getProtocol().equals("jar")) {
                var connection = (JarURLConnection) root.openConnection();
                connection.setUseCaches(false);
                try (var jar = connection.getJarFile()) {
                    var entries = jar.entries();
                    String prefix = "db/migration/";
                    while (entries.hasMoreElements()) {
                        var entry = entries.nextElement();
                        if (entry.isDirectory() || !entry.getName().startsWith(prefix)) continue;
                        String relative = entry.getName().substring(prefix.length());
                        runtimeName(relative);
                        try (var stream = jar.getInputStream(entry)) {
                            runtimeResource(inventory, relative, stream.readAllBytes(), root + "!/" + relative);
                        }
                    }
                }
            } else throw new IOException("Unsupported classpath migration protocol: " + root.getProtocol());
        }
        assertEquals(Set.of(BASE), inventory.keySet(), "Runtime migration inventory must be exactly V1-V4");
        return Map.copyOf(inventory);
    }

    private static void runtimeName(String name) {
        assertTrue(Arrays.asList(BASE).contains(name), "Unexpected classpath migration resource: " + name);
    }
    private static void runtimeResource(Map<String, Resource> inventory, String name, byte[] bytes, String origin) {
        Resource resource = new ByteArrayResource(bytes, origin) {
            @Override public String getFilename() { return name; }
        };
        assertNull(inventory.putIfAbsent(name, resource), "Duplicate classpath migration: " + name);
    }

    static void requireConsent(String value) {
        if (!CONSENT.equals(value)) throw new IllegalStateException("Explicit ephemeral MySQL acceptance consent required");
    }

    record Source(String name, byte[] bytes, String sha256, List<String> statements) {}

    /** Reads exact bytes; no rewriting, renaming, regex SQL splitter or JDBC. */
    static List<Source> sources() throws Exception {
        var result = new ArrayList<Source>();
        var runtime = runtimeInventory(RankMysqlAcceptanceSupport.class.getClassLoader());
        for (int i = 0; i < BASE.length; i++) {
            try (var in = runtime.get(BASE[i]).getInputStream()) {
                byte[] bytes = in.readAllBytes();
                var crc = new CRC32();
                new String(bytes, StandardCharsets.UTF_8).replace("\uFEFF", "").lines()
                    .forEach(line -> crc.update(line.getBytes(StandardCharsets.UTF_8)));
                assertEquals(CRC[i], (int) crc.getValue(), BASE[i] + " Flyway checksum");
                result.add(new Source(BASE[i], bytes, sha(bytes), List.of()));
            }
        }
        Path module = Path.of(System.getProperty("basedir", ".")).toAbsolutePath().normalize();
        Path drafts = module.resolve("../docs/database/drafts/rank-create-season").normalize();
        String[][] identities = {{"CREATE TABLE rank_seasons", "CREATE TRIGGER tr_rank_season_activation_proof"},
            {"ALTER TABLE user_sport_ranks", "CREATE TABLE user_season_enrollments",
                "CREATE TRIGGER tr_season_enrollment_immutable", "CREATE TRIGGER tr_season_enrollment_insert"}};
        for (int i = 0; i < DRAFTS.length; i++) {
            byte[] bytes = Files.readAllBytes(drafts.resolve(DRAFTS[i]));
            requireDraftHash(DRAFTS[i], bytes); // hard fail before parser/Docker on any other bytes
            String sql = new String(bytes, StandardCharsets.UTF_8);
            var input = new CountedInput(sql);
            var config = new ClassicConfiguration();
            config.setPlaceholderReplacement(false);
            var parsed = new ArrayList<String>();
            try (var iterator = new MySQLParser(config, new ParsingContext()).parse(input)) {
                while (iterator.hasNext()) {
                    var statement = iterator.next();
                    String body = statement.getSql().lines()
                        .dropWhile(line -> line.isBlank() || line.stripLeading().startsWith("--"))
                        .collect(java.util.stream.Collectors.joining("\n")).strip();
                    assertTrue(parsed.size() < identities[i].length);
                    assertTrue(body.startsWith(identities[i][parsed.size()]), DRAFTS[i]);
                    assertFalse(body.lines().anyMatch(line -> line.stripLeading().startsWith("DELIMITER ")));
                    if (body.startsWith("CREATE TRIGGER")) {
                        assertEquals("$$", statement.getDelimiter());
                        assertTrue(body.contains("BEGIN") && body.endsWith("END"));
                        assertTrue(body.contains("SIGNAL SQLSTATE '45000'"));
                        if (!body.startsWith("CREATE TRIGGER tr_season_enrollment_immutable"))
                            assertTrue(body.contains("END IF;"));
                    }
                    parsed.add(statement.getSql());
                }
            }
            assertEquals(identities[i].length, parsed.size());
            assertEquals(sql.length(), input.count);
            assertTrue(input.eof, "Entire source must be consumed");
            result.add(new Source(DRAFTS[i], bytes, sha(bytes), List.copyOf(parsed)));
        }
        resolvedInventory(result); // real Flyway SQL resolver, no JDBC
        return List.copyOf(result);
    }

    private static final class NamedInput extends StringResource {
        private final String name;
        NamedInput(Source source) { super(new String(source.bytes(), StandardCharsets.UTF_8)); name = source.name(); }
        @Override public String getFilename() { return name; }
        @Override public String getRelativePath() { return name; }
        @Override public String getAbsolutePath() { return name; }
    }

    /** Actual Flyway 9.22.3 resolver validates versions/scripts/checksums without a connection. */
    static List<String> resolvedInventory(List<Source> input) {
        var resources = input.stream().map(NamedInput::new).toList();
        ResourceProvider provider = new ResourceProvider() {
            @Override public LoadableResource getResource(String name) {
                return resources.stream().filter(r -> r.getRelativePath().equals(name)).findFirst().orElse(null);
            }
            @Override public Collection<LoadableResource> getResources(String prefix, String[] suffixes) {
                return resources.stream().filter(r -> r.getFilename().startsWith(prefix)
                    && Arrays.stream(suffixes).anyMatch(s -> r.getFilename().endsWith(s)))
                    .map(r -> (LoadableResource) r).toList();
            }
        };
        var config = new ClassicConfiguration(); config.setPlaceholderReplacement(false);
        var context = new ParsingContext();
        SqlScriptFactory scripts = (resource, mixed, ignored) ->
            new ParserSqlScript(new MySQLParser(config, context), resource, null, mixed);
        SqlScriptExecutorFactory forbidden = (connection, undo, batch, output) -> {
            throw new AssertionError("Offline resolver must never create a SQL executor");
        };
        var resolved = new SqlMigrationResolver(provider, forbidden, scripts, config, context)
            .resolveMigrations(new MigrationResolver.Context(config, provider, scripts, forbidden, null));
        var expected = new ArrayList<>(List.of(BASE)); expected.addAll(List.of(DRAFTS));
        assertEquals(expected.size(), resolved.size(), "Only V1-V6 may resolve");
        for (int i = 0; i < expected.size(); i++) {
            var migration = resolved.get(i);
            assertNotNull(migration.getVersion(), "No repeatable migrations permitted");
            assertEquals(Integer.toString(i + 1), migration.getVersion().toString(), "Unexpected/duplicate version");
            assertEquals(expected.get(i), migration.getScript(), "Unexpected migration source");
            if (i < 4) assertEquals(CRC[i], migration.getChecksum());
        }
        return resolved.stream().map(m -> m.getVersion() + ":" + m.getScript()).toList();
    }

    static List<Source> stagedInventory(Path directory, List<Source> approved) throws Exception {
        try (var paths = Files.walk(directory)) {
            var files = paths.filter(Files::isRegularFile).toList();
            assertEquals(2, files.size());
            assertTrue(files.stream().allMatch(p -> p.getParent().equals(directory)));
            assertEquals(Set.of(DRAFTS), files.stream().map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
        var combined = new ArrayList<>(approved.subList(0, 4));
        for (String name : DRAFTS) {
            byte[] bytes = Files.readAllBytes(directory.resolve(name));
            requireDraftHash(name, bytes);
            Source source = approved.stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
            assertArrayEquals(source.bytes(), bytes, "Staged source changed: " + name);
            combined.add(new Source(name, bytes, sha(bytes), source.statements()));
        }
        resolvedInventory(combined);
        return List.copyOf(combined);
    }

    static void actualFlywayInventory(Flyway flyway, List<Source> approved) {
        var expected = resolvedInventory(approved);
        var actual = flyway.info().all(); // only called after explicit opt-in, against the container
        assertEquals(expected.size(), actual.length);
        for (int i = 0; i < actual.length; i++) {
            assertNotNull(actual[i].getVersion());
            assertEquals(expected.get(i), actual[i].getVersion() + ":" + actual[i].getScript());
            assertEquals(org.flywaydb.core.internal.resolver.ChecksumCalculator.calculate(new NamedInput(approved.get(i))),
                actual[i].getChecksum(), "Actual Flyway source differs");
        }
    }

    /** Preserve primary failure, aggregate cleanup errors, always attempt stop even if close fails. */
    static Throwable cleanup(Throwable primary, AutoCloseable resource, Runnable stop) {
        Throwable result = primary;
        try {
            if (resource != null) resource.close();
        } catch (Throwable close) {
            if (result == null) result = close; else if (close != result) result.addSuppressed(close);
        } finally {
            try { stop.run(); }
            catch (Throwable stopping) {
                if (result == null) result = stopping; else if (stopping != result) result.addSuppressed(stopping);
            }
        }
        return result;
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static final class CountedInput extends StringResource {
        long count; boolean eof;
        CountedInput(String sql) { super(sql); }
        @Override public Reader read() {
            return new FilterReader(super.read()) {
                @Override public int read() throws IOException {
                    int c = super.read(); if (c < 0) eof = true; else count++; return c;
                }
                @Override public int read(char[] b, int o, int n) throws IOException {
                    int c = super.read(b, o, n); if (c < 0) eof = true; else count += c; return c;
                }
            };
        }
    }

    /** Only this factory can create the private, immutable container binding. */
    static DataSource datasource(MySQLContainer<?> container, String user, String password) {
        requireConsent(System.getProperty(PROPERTY));
        if (container == null) throw new IllegalStateException("Ephemeral MySQL container required");
        return new ContainerBoundDataSource(container, user, password);
    }

    /** No mutable datasource setters, delegate exposure, or global provenance registry. */
    private static final class ContainerBoundDataSource extends AbstractDataSource {
        private final MySQLContainer<?> container;
        private final String capturedUrl;
        private final DriverManagerDataSource delegate;

        private ContainerBoundDataSource(MySQLContainer<?> container, String user, String password) {
            this.container = container;
            verifyContainer();
            capturedUrl = container.getJdbcUrl();
            verifyProvenance();
            delegate = new DriverManagerDataSource(capturedUrl, user, password);
            var properties = new Properties();
            properties.setProperty("connectionTimeZone", "UTC");
            properties.setProperty("forceConnectionTimeZoneToSession", "true");
            properties.setProperty("allowMultiQueries", "false");
            delegate.setConnectionProperties(properties);
        }

        private void verifyContainer() {
            requireConsent(System.getProperty(PROPERTY));
            if (!container.isRunning()) throw new IllegalStateException("Bound MySQL container must be running");
            if (!IMAGE.equals(container.getDockerImageName()))
                throw new IllegalStateException("Bound MySQL container image is not approved");
            int port = container.getMappedPort(3306);
            if (port <= 0 || port > 65535 || port == 3306)
                throw new IllegalStateException("Ephemeral MySQL port required; local service port forbidden");
        }

        private void verifyProvenance() {
            verifyContainer();
            if (capturedUrl == null || capturedUrl.isBlank() || !capturedUrl.equals(container.getJdbcUrl()))
                throw new IllegalStateException("Bound MySQL JDBC URL changed or is missing");
        }

        @Override public Connection getConnection() throws SQLException {
            verifyProvenance(); // also reject revocation/change after Flyway was configured
            return delegate.getConnection();
        }

        @Override public Connection getConnection(String user, String password) throws SQLException {
            verifyProvenance();
            throw new SQLException("Caller-supplied connection credentials are not supported");
        }
    }

    static Flyway flyway(DataSource ds, String target, Path drafts) {
        requireConsent(System.getProperty(PROPERTY));
        if (!(ds instanceof ContainerBoundDataSource bound))
            throw new IllegalStateException("Datasource must originate from the guarded ephemeral MySQL factory");
        bound.verifyProvenance(); // fail before Flyway configuration, discovery or any connection
        var config = Flyway.configure().dataSource(ds).createSchemas(false)
            .cleanDisabled(true).baselineOnMigrate(false).validateOnMigrate(true).outOfOrder(false)
            .placeholderReplacement(false).skipDefaultCallbacks(true).target(target);
        if (drafts == null) config.locations("classpath:db/migration");
        else config.locations("classpath:db/migration", "filesystem:" + drafts.toString().replace('\\', '/'));
        return config.load();
    }

    static void history(DataSource ds, int versions) throws SQLException {
        try (var c = ds.getConnection(); var s = c.createStatement();
             var rows = s.executeQuery("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
            int count = 0;
            while (rows.next()) {
                assertEquals(Integer.toString(++count), rows.getString(1));
                if (count <= 4) assertEquals(CRC[count - 1], rows.getInt(2));
                assertTrue(rows.getBoolean(3));
            }
            assertEquals(versions, count);
        }
    }

    /** Standalone test PU, no SpringApplication/main, auto-configuration, HTTP server or seeder. */
    static final class Unit implements AutoCloseable {
        final LocalContainerEntityManagerFactoryBean factory;
        final EntityManagerFactory emf;
        final EntityManager em;
        final JpaTransactionManager manager;
        final TransactionTemplate tx;
        final JpaRankCreationStore store;
        Unit(DataSource ds) {
            this(ds, true);
        }
        // Only the deliberate V1-V4/missing-Season negative fixture omits startup validation.
        // It must reach the real adapter query and prove failure, never accept that schema.
        Unit(DataSource ds, boolean completeSchema) {
            factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setPersistenceUnitName("rank-mysql-acceptance-only");
            factory.setPackagesToScan("com.sporthub.entity", "com.sporthubrank.persistence");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", completeSchema ? "validate" : "none", "hibernate.jdbc.time_zone", "UTC",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            try {
                factory.afterPropertiesSet();
                emf = Objects.requireNonNull(factory.getObject());
                em = SharedEntityManagerCreator.createSharedEntityManager(emf);
                manager = new JpaTransactionManager(emf);
                tx = new TransactionTemplate(manager);
                var repos = new JpaRepositoryFactory(em);
                store = new JpaRankCreationStore(em, manager, repos.getRepository(SportRepository.class),
                    repos.getRepository(UserRepository.class), repos.getRepository(UserSportRankRepository.class),
                    repos.getRepository(RankSeasonJpaRepository.class), repos.getRepository(UserSeasonEnrollmentJpaRepository.class));
            } catch (RuntimeException | Error failure) {
                cleanup(failure, factory::destroy, () -> {});
                throw failure;
            }
        }
        long[] identities() {
            return tx.execute(status -> {
                var sport = new Sport(); sport.setName("acceptance-" + UUID.randomUUID()); sport.setDefaultMatchDurationMinutes(15);
                var user = new User(); user.setUsername("acceptance-" + UUID.randomUUID()); user.setEmail(user.getUsername() + "@test.invalid");
                em.persist(sport); em.persist(user); em.flush();
                return new long[]{user.getId(), sport.getId()};
            });
        }
        @Override public void close() { factory.destroy(); }
    }
}
