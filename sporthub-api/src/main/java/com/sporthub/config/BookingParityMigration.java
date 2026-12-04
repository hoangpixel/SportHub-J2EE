package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

public final class BookingParityMigration {
    public static final String ENABLED = "sporthub.booking.parity-migration";
    public static final String SCRIPT = "V14__booking_payment_voucher_review.sql";
    public static final String PAYOS_SCRIPT = "V15__payos_payment_intent.sql";

    private BookingParityMigration() {}

    public static boolean enabled(Environment env) {
        return env.getProperty(ENABLED, Boolean.class, false);
    }

    static void configured(Environment env) {
        if (!env.acceptsProfiles(org.springframework.core.env.Profiles.of("migrate"))
                || env.acceptsProfiles(
                        org.springframework.core.env.Profiles.of("dev", "prod", "production"))
                || !env.getProperty("sporthub.migration.enabled", Boolean.class, false)
                || !env.getProperty("sporthub.migration.schema", "")
                        .matches("(?:sporthub_j2ee_test_parity_|sporthub_dev_booking_)[a-z0-9_]+")
                || !env.getProperty("spring.datasource.url", "")
                        .matches(
                                "jdbc:mysql://(?:localhost|127[.]0[.]0[.]1):[0-9]+/(?:sporthub_j2ee_test_parity_|sporthub_dev_booking_)[a-z0-9_]+(?:[?].*)?")
                || !"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                || env.getProperty("sporthub.seed.enabled", Boolean.class, false)
                || DevelopmentV13Bootstrap.enabled(env)
                || DevelopmentAutoMigration.enabled(env)
                || LocalV12Application.enabled(env)
                || LocalV12StartupTest.enabled(env))
            throw new IllegalStateException(
                    "Booking parity requires an explicit isolated migrate target with seeders OFF");
    }

    static Map<String, byte[]> sources() {

        var sources = new LinkedHashMap<>(RuntimeMigrationSelection.repositorySources());
        sources.put(RankTerminalSchemaVerifier.SCRIPT, RankTerminalSchemaVerifier.source());
        try (var in = new ClassPathResource("db/dat-migration/" + SCRIPT).getInputStream()) {
            sources.put(SCRIPT, in.readAllBytes());
        } catch (Exception e) {
            throw new IllegalStateException("Booking V14 source unavailable", e);
        }
        try (var in = new ClassPathResource("db/dat-migration/" + PAYOS_SCRIPT).getInputStream()) {
            sources.put(PAYOS_SCRIPT, in.readAllBytes());
        } catch (Exception e) {
            throw new IllegalStateException("Booking V15 source unavailable", e);
        }
        return Collections.unmodifiableMap(sources);
    }

    static void customize(Environment env, FluentConfiguration config) {
        configured(env);
        var resources = new LinkedHashMap<String, LoadableResource>();
        sources()
                .forEach(
                        (name, bytes) ->
                                resources.put(
                                        name,
                                        MembershipMigrationManifest.resource(
                                                name, new String(bytes, StandardCharsets.UTF_8))));
        config.resourceProvider(
                        new ResourceProvider() {
                            public LoadableResource getResource(String name) {
                                return resources.get(name);
                            }

                            public Collection<LoadableResource> getResources(
                                    String prefix, String[] suffixes) {
                                return resources.values().stream()
                                        .filter(
                                                r ->
                                                        r.getFilename().startsWith(prefix)
                                                                && Arrays.stream(suffixes)
                                                                        .anyMatch(
                                                                                r.getFilename()
                                                                                        ::endsWith))
                                        .toList();
                            }
                        })
                .target("15")
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .createSchemas(false)
                .outOfOrder(false)
                .validateOnMigrate(true)
                .ignoreMigrationPatterns(new String[0])
                .javaMigrationClassProvider(Collections::emptyList)
                .javaMigrations()
                .callbacks(new org.flywaydb.core.api.callback.Callback[0])
                .skipDefaultCallbacks(true)
                .connectRetries(0)
                .lockRetryCount(0);
    }

    static void execute(Environment env, DataSource ds, FreshE2eGuard guard, Flyway flyway) {
        configured(env);
        var c = flyway.getConfiguration();
        if (c.getDataSource() != ds
                || !c.isCleanDisabled()
                || c.isBaselineOnMigrate()
                || c.isCreateSchemas()
                || c.isOutOfOrder()
                || !c.isValidateOnMigrate()
                || c.isSkipExecutingMigrations()
                || c.getSchemas().length != 0
                || c.getDefaultSchema() != null
                || !"flyway_schema_history".equals(c.getTable())
                || !"15".equals(c.getTarget().getVersion())
                || env.containsProperty("spring.flyway.url")
                || env.containsProperty("spring.flyway.user")
                || env.containsProperty("spring.flyway.password")
                || env.containsProperty("spring.flyway.init-sqls"))
            throw new IllegalStateException("Booking parity Flyway configuration changed");
        guard.verify();
        var inventory = flyway.info().all();
        var expected = sources();
        if (inventory.length != expected.size())
            throw new IllegalStateException("Exact V1-V15 inventory required");
        int version = 0;
        for (var entry : expected.entrySet()) {
            var migration = inventory[version++];
            if (migration.getVersion() == null
                    || !Integer.toString(version).equals(migration.getVersion().getVersion())
                    || !entry.getKey().equals(migration.getScript())
                    || !Objects.equals(
                            migration.getChecksum(),
                            MembershipMigrationManifest.checksum(
                                    entry.getKey(),
                                    new String(entry.getValue(), StandardCharsets.UTF_8))))
                throw new IllegalStateException("Booking parity source inventory changed");
        }
        var applied = flyway.info().applied();
        if (applied.length != 0
                && applied.length != 13
                && applied.length != 14
                && applied.length != 15)
            throw new IllegalStateException(
                    "Only empty, exact team V13 or integrated V14 histories are accepted");
        if (applied.length == 0
                && new JdbcTemplate(ds)
                                .queryForObject(
                                        "select count(*) from information_schema.tables where table_schema=database()",
                                        Integer.class)
                        != 0)
            throw new IllegalStateException("Fresh installation requires an empty schema");

        flyway.migrate();
        flyway.validate();
    }
}
