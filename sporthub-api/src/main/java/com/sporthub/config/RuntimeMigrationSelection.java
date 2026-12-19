package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.core.env.Environment;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

public final class RuntimeMigrationSelection {
    public static final String LINEAGE = "sporthub.workflow.migrations.lineage";
    public static final String CONSENT = "VALIDATE_ACCEPTED_V1_V10";
    private static final String PREFIX = "sporthub.workflow.migrations.";
    private static final org.flywaydb.core.api.ClassProvider<
                    org.flywaydb.core.api.migration.JavaMigration>
            NO_JAVA = Collections::emptyList;

    private RuntimeMigrationSelection() {}

    public record Source(String name, byte[] bytes) {}

    public static Map<String, byte[]> inventory(List<Source> discovered) {
        require(discovered != null, "EXACT_V1_V11_REPOSITORY_INVENTORY_REQUIRED");
        var ten = new ArrayList<Source>();
        byte[] eleven = null;
        for (var source : discovered) {
            require(source != null && source.bytes() != null, "UNEXPECTED_RUNTIME_MIGRATION");
            if (TournamentResultSchemaVerifier.SCRIPT.equals(source.name())) {
                require(eleven == null, "DUPLICATE_RUNTIME_MIGRATION");
                eleven = source.bytes().clone();
            } else ten.add(source);
        }
        require(eleven != null, "EXACT_V1_V11_REPOSITORY_INVENTORY_REQUIRED");
        var ordered = new LinkedHashMap<>(inventoryTen(ten));
        TournamentResultSchemaVerifier.source(ordered, eleven);
        ordered.put(TournamentResultSchemaVerifier.SCRIPT, eleven);
        return Collections.unmodifiableMap(ordered);
    }

    static Map<String, byte[]> inventoryTen(List<Source> discovered) {
        var base = SeasonCompatibilityCandidate.baseline();
        var expected = new LinkedHashSet<>(base.keySet());
        expected.add(SeasonRegistrationCandidate.V8);
        expected.add(SeasonRegistrationCandidate.V9);
        expected.add(TournamentStartSchemaVerifier.SCRIPT);
        var raw = new HashMap<String, byte[]>();
        for (var source : discovered) {
            require(
                    source != null && source.bytes() != null && expected.contains(source.name()),
                    "UNEXPECTED_RUNTIME_MIGRATION");
            require(
                    raw.putIfAbsent(source.name(), source.bytes().clone()) == null,
                    "DUPLICATE_RUNTIME_MIGRATION");
        }
        require(raw.keySet().equals(expected), "EXACT_V1_V10_REPOSITORY_INVENTORY_REQUIRED");
        var nine = new HashMap<>(raw);
        byte[] ten = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        TournamentStartSchemaVerifier.source(nine, ten);
        var ordered = new LinkedHashMap<String, byte[]>();
        for (String name : expected) ordered.put(name, raw.get(name));
        return Collections.unmodifiableMap(ordered);
    }

    public static Map<String, byte[]> sources() {
        var prefix = new LinkedHashMap<>(repositorySources());
        prefix.remove(TournamentUnrankedSchemaVerifier.SCRIPT);
        return Collections.unmodifiableMap(prefix);
    }

    public static Map<String, byte[]> repositoryInventory(List<Source> discovered) {
        require(discovered != null, "EXACT_V1_V12_REPOSITORY_INVENTORY_REQUIRED");
        var prefix = new ArrayList<Source>();
        byte[] twelve = null;
        for (var item : discovered) {
            require(item != null, "UNEXPECTED_RUNTIME_MIGRATION");
            if (TournamentUnrankedSchemaVerifier.SCRIPT.equals(item.name())) {
                require(twelve == null && item.bytes() != null, "DUPLICATE_RUNTIME_MIGRATION");
                twelve = item.bytes().clone();
            } else prefix.add(item);
        }
        require(twelve != null, "EXACT_V1_V12_REPOSITORY_INVENTORY_REQUIRED");
        var all = new LinkedHashMap<>(inventory(prefix));
        TournamentUnrankedSchemaVerifier.source(all, twelve);
        all.put(TournamentUnrankedSchemaVerifier.SCRIPT, twelve);
        return Collections.unmodifiableMap(all);
    }

    public static Map<String, byte[]> repositorySources() {
        try {
            var resources =
                    new PathMatchingResourcePatternResolver()
                            .getResources("classpath*:db/migration/*.sql");
            var discovered = new ArrayList<Source>();
            for (var resource : resources)
                try (var in = resource.getInputStream()) {
                    discovered.add(new Source(resource.getFilename(), in.readAllBytes()));
                }
            return repositoryInventory(discovered);
        } catch (Exception rejected) {
            throw new IllegalStateException("RUNTIME_MIGRATION_SOURCE_INVENTORY_REJECTED");
        }
    }

    public static boolean acceptedTen(Environment env) {
        V12RolloutPreparation.beforeSelection(env);
        if (LocalV12Application.enabled(env)) {
            LocalV12Application.configured(env);
            return false;
        }
        if (LocalV12StartupTest.enabled(env)) {
            LocalV12StartupTest.configured(env);
            return false;
        }
        if (DevelopmentAutoMigration.enabled(env)) {
            DevelopmentAutoMigration.configured(env);
            return false;
        }
        if (LocalDevelopmentV11Upgrade.requested(env)) {
            LocalDevelopmentV11Upgrade.approval(env);
            return false;
        }
        if (FreshLineageInstallationGate.requested(env)) {
            FreshLineageInstallationGate.approval(env);
            return false;
        }
        String value = env.getProperty(LINEAGE, "7");
        require(Set.of("7", "10").contains(value), "UNSUPPORTED_RUNTIME_LINEAGE");
        if (value.equals("7")) return false;
        var target = PortableDevelopmentGuard.configured(env);
        require(
                CONSENT.equals(env.getProperty(PREFIX + "consent"))
                        && env.getProperty(PREFIX + "acceptance-approved", Boolean.class, false)
                        && target.schema().equals(env.getProperty(PREFIX + "approved-schema"))
                        && SeasonRegistrationCandidate.V8_SHA.equals(
                                env.getProperty(PREFIX + "approved-v8-sha256"))
                        && SeasonRegistrationCandidate.V9_SHA.equals(
                                env.getProperty(PREFIX + "approved-v9-sha256"))
                        && TournamentStartSchemaVerifier.SHA.equals(
                                env.getProperty(PREFIX + "approved-v10-sha256")),
                "V1_V10_ACCEPTANCE_AND_TARGET_APPROVAL_REQUIRED");
        require(
                env.getProperty(PREFIX + "approved-server-uuid", "")
                                .matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                        && env.getProperty(PREFIX + "approved-mysql-version", "")
                                .matches("8[.]0[.][0-9]+")
                        && env.getProperty(PREFIX + "migrator-definer", "")
                                .matches("[A-Za-z0-9_.$-]+@[%A-Za-z0-9_.:-]+"),
                "EXACT_ACCEPTED_SERVER_AND_DEFINER_REQUIRED");
        return true;
    }

    public static void customize(Environment env, FluentConfiguration config) {
        var selected = selectedSources(env);
        config.resourceProvider(new SelectedResources(selected));
        if (DevelopmentV13Bootstrap.enabled(env)
                || FreshLineageInstallationGate.requested(env)
                || DevelopmentAutoMigration.enabled(env)
                || LocalV12StartupTest.enabled(env)
                || RankDemoMode.enabled(env))
            config.ignoreMigrationPatterns(new String[0]).connectRetries(0).lockRetryCount(0);

        config.javaMigrationClassProvider(NO_JAVA)
                .javaMigrations()
                .callbacks(new org.flywaydb.core.api.callback.Callback[0])
                .skipDefaultCallbacks(true);
        if (LocalDevelopmentV11Upgrade.requested(env))
            config.callbacks(LocalDevelopmentV11Upgrade.callback(env));
        if (DevelopmentAutoMigration.enabled(env))
            config.callbacks(DevelopmentAutoMigration.callback(env));
        if (RankDemoMode.install(env)) config.callbacks(RankDemoMode.callback(env));
        if (LocalV12StartupTest.enabled(env)) config.callbacks(LocalV12StartupTest.callback(env));
        if (DevelopmentV13Bootstrap.enabled(env))
            config.callbacks(DevelopmentV13Bootstrap.callback(env));
    }

    private static Map<String, byte[]> selectedSources(Environment env) {
        if (BatchSchemaVerifier.enabled(env) && !DevelopmentV13Bootstrap.runtime(env))
            throw new IllegalStateException("BATCH_REQUIRES_VERIFIED_TEAM_RUNTIME");
        if (DevelopmentV13Bootstrap.enabled(env)) {
            DevelopmentV13Bootstrap.configured(env);
            return DevelopmentV13Bootstrap.sources(env);
        }
        boolean ten = acceptedTen(env);
        if (LocalV12StartupTest.enabled(env) || LocalV12Application.enabled(env)) {
            var selectedForward = new LinkedHashMap<>(repositorySources());
            if (RankTerminalSchemaVerifier.enabled(env))
                selectedForward.put(
                        RankTerminalSchemaVerifier.SCRIPT, RankTerminalSchemaVerifier.source());
            return selectedForward;
        }
        var selected = new LinkedHashMap<>(sources());
        if (FreshLineageInstallationGate.requested(env) || DevelopmentAutoMigration.enabled(env))
            return selected;
        selected.remove(TournamentResultSchemaVerifier.SCRIPT);
        if (!ten)
            selected.keySet()
                    .removeAll(
                            Set.of(
                                    SeasonRegistrationCandidate.V8,
                                    SeasonRegistrationCandidate.V9,
                                    TournamentStartSchemaVerifier.SCRIPT));
        return selected;
    }

    static void requireSelection(Environment env, Configuration config) {
        V12RolloutPreparation.beforeSelection(env);
        require(
                config.getResourceProvider() instanceof SelectedResources,
                "GUARDED_RUNTIME_SELECTION_REQUIRED");
        var actual = (SelectedResources) config.getResourceProvider();
        var expected = selectedSources(env);
        require(
                actual.matches(expected)
                        && config.getJavaMigrations().length == 0
                        && (DevelopmentV13Bootstrap.enabled(env)
                                ? DevelopmentV13Bootstrap.callbackMatches(config.getCallbacks())
                                : RankDemoMode.enabled(env)
                                        ? RankDemoMode.callbackMatches(config.getCallbacks(), env)
                                        : LocalV12StartupTest.enabled(env)
                                                ? LocalV12StartupTest.callbackMatches(
                                                        config.getCallbacks(), env)
                                                : DevelopmentAutoMigration.enabled(env)
                                                        ? DevelopmentAutoMigration.callbackMatches(
                                                                config.getCallbacks(), env)
                                                        : LocalDevelopmentV11Upgrade.requested(env)
                                                                ? LocalDevelopmentV11Upgrade
                                                                        .callbackMatches(
                                                                                config
                                                                                        .getCallbacks(),
                                                                                env)
                                                                : config.getCallbacks().length == 0)
                        && config.isSkipDefaultCallbacks()
                        && config.getJavaMigrationClassProvider() == NO_JAVA
                        && config.getResolvers().length == 0
                        && !config.isSkipDefaultResolvers(),
                "GUARDED_RUNTIME_SELECTION_CHANGED");
    }

    static void validateAccepted(Environment env, DataSource ds, Flyway flyway) {
        require(acceptedTen(env), "V1_V10_ACCEPTANCE_REQUIRED");
        var config = flyway.getConfiguration();
        requireSelection(env, config);
        require(
                config.getDataSource() == ds
                        && config.isCleanDisabled()
                        && !config.isBaselineOnMigrate()
                        && !config.isCreateSchemas()
                        && !config.isOutOfOrder()
                        && config.isValidateOnMigrate()
                        && config.getSchemas().length == 0
                        && config.getDefaultSchema() == null
                        && "flyway_schema_history".equals(config.getTable())
                        && config.getTarget() != null
                        && "10".equals(config.getTarget().getVersion())
                        && config.getLocations().length == 1
                        && "classpath:db/migration".equals(config.getLocations()[0].getDescriptor())
                        && !env.containsProperty("spring.flyway.init-sqls")
                        && !env.getProperty(
                                "spring.flyway.skip-executing-migrations", Boolean.class, false),
                "UNAPPROVED_ACCEPTED_LINEAGE_CONFIGURATION");
        PortableDevelopmentGuard.connection(env, ds, false);
        var query = new JdbcTemplate(ds);
        var identity = query.queryForMap("SELECT @@server_uuid AS uuid,VERSION() AS version");
        require(
                env.getProperty(PREFIX + "approved-server-uuid")
                                .equals(WorkflowSchemaVerifier.text(identity, "uuid"))
                        && env.getProperty(PREFIX + "approved-mysql-version")
                                .equals(WorkflowSchemaVerifier.text(identity, "version")),
                "ACCEPTED_SERVER_IDENTITY_MISMATCH");
        var prefix = new LinkedHashMap<>(sources());
        prefix.remove(TournamentResultSchemaVerifier.SCRIPT);
        byte[] ten = prefix.remove(TournamentStartSchemaVerifier.SCRIPT);
        String schema = PortableDevelopmentGuard.configured(env).schema();
        String user = env.getRequiredProperty("spring.datasource.username");

        TournamentStartSchemaVerifier.verify(query::queryForList, prefix, ten, schema, user);
        TournamentStartSchemaVerifier.verifyDefiners(
                query::queryForList,
                prefix,
                ten,
                env.getRequiredProperty(PREFIX + "migrator-definer"));
        flyway.validate();
    }

    static Flyway cloudValidator(DataSource ds) {
        return cloudFlyway(ds).load();
    }

    static FluentConfiguration cloudFlyway(DataSource ds) {
        return cloudFlyway(ds, CloudRuntime.VERSION);
    }

    static FluentConfiguration cloudFlyway(DataSource ds, int destination) {
        var all = CloudRuntime.sources();
        var selected = new LinkedHashMap<String, byte[]>();
        for (var entry : all.entrySet()) {
            if (selected.size() == destination) break;
            selected.put(entry.getKey(), entry.getValue());
        }
        return Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .resourceProvider(new SelectedResources(selected))
                .javaMigrationClassProvider(NO_JAVA)
                .skipDefaultCallbacks(true)
                .ignoreMigrationPatterns(new String[0])
                .target(Integer.toString(destination))
                .cleanDisabled(true)
                .createSchemas(false)
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .connectRetries(0)
                .lockRetryCount(0);
    }

    private static final class SelectedResources implements ResourceProvider {
        private final Map<String, byte[]> bytes = new LinkedHashMap<>();
        private final Map<String, LoadableResource> resources = new LinkedHashMap<>();

        SelectedResources(Map<String, byte[]> selected) {
            selected.forEach(
                    (name, raw) -> {
                        bytes.put(name, raw.clone());
                        resources.put(
                                name,
                                MembershipMigrationManifest.resource(
                                        name, new String(raw, StandardCharsets.UTF_8)));
                    });
        }

        boolean matches(Map<String, byte[]> expected) {
            return bytes.keySet().equals(expected.keySet())
                    && bytes.entrySet().stream()
                            .allMatch(e -> Arrays.equals(e.getValue(), expected.get(e.getKey())));
        }

        public LoadableResource getResource(String name) {
            return resources.get(name);
        }

        public Collection<LoadableResource> getResources(String prefix, String[] suffixes) {
            return resources.values().stream()
                    .filter(
                            r ->
                                    r.getFilename().startsWith(prefix)
                                            && Arrays.stream(suffixes)
                                                    .anyMatch(r.getFilename()::endsWith))
                    .toList();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
