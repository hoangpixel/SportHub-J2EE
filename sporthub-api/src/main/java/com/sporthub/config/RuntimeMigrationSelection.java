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

/** Repository inventory is not execution authorization. No V8-V11 migrate path is enabled here. */
public final class RuntimeMigrationSelection {
    public static final String LINEAGE = "sporthub.workflow.migrations.lineage";
    public static final String CONSENT = "VALIDATE_ACCEPTED_V1_V10";
    private static final String PREFIX = "sporthub.workflow.migrations.";
    private static final org.flywaydb.core.api.ClassProvider<org.flywaydb.core.api.migration.JavaMigration> NO_JAVA = Collections::emptyList;
    private RuntimeMigrationSelection() {}

    public record Source(String name, byte[] bytes) {}

    /** Numeric version order, preserving the original V1-V7 checksum policies. */
    public static Map<String,byte[]> inventory(List<Source> discovered) {
        require(discovered!=null,"EXACT_V1_V11_REPOSITORY_INVENTORY_REQUIRED");
        var ten=new ArrayList<Source>();byte[] eleven=null;
        for(var source:discovered){
            require(source!=null&&source.bytes()!=null,"UNEXPECTED_RUNTIME_MIGRATION");
            if(TournamentResultSchemaVerifier.SCRIPT.equals(source.name())){
                require(eleven==null,"DUPLICATE_RUNTIME_MIGRATION");eleven=source.bytes().clone();
            }else ten.add(source);
        }
        require(eleven!=null,"EXACT_V1_V11_REPOSITORY_INVENTORY_REQUIRED");
        var ordered=new LinkedHashMap<>(inventoryTen(ten));
        TournamentResultSchemaVerifier.source(ordered,eleven);
        ordered.put(TournamentResultSchemaVerifier.SCRIPT,eleven);return Collections.unmodifiableMap(ordered);
    }
    /** Historical ten-source contract used by installed verifiers; not a runtime discovery fallback. */
    static Map<String,byte[]> inventoryTen(List<Source> discovered) {
        var base = SeasonCompatibilityCandidate.baseline();
        var expected = new LinkedHashSet<>(base.keySet());
        expected.add(SeasonRegistrationCandidate.V8);
        expected.add(SeasonRegistrationCandidate.V9);
        expected.add(TournamentStartSchemaVerifier.SCRIPT);
        var raw = new HashMap<String,byte[]>();
        for (var source : discovered) {
            require(source != null && source.bytes() != null && expected.contains(source.name()), "UNEXPECTED_RUNTIME_MIGRATION");
            require(raw.putIfAbsent(source.name(), source.bytes().clone()) == null, "DUPLICATE_RUNTIME_MIGRATION");
        }
        require(raw.keySet().equals(expected), "EXACT_V1_V10_REPOSITORY_INVENTORY_REQUIRED");
        var nine = new HashMap<>(raw);
        byte[] ten = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        TournamentStartSchemaVerifier.source(nine, ten);
        var ordered = new LinkedHashMap<String,byte[]>();
        for (String name : expected) ordered.put(name, raw.get(name));
        return Collections.unmodifiableMap(ordered);
    }

    public static Map<String,byte[]> sources() {
        try {
            var resources = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/*.sql");
            var discovered = new ArrayList<Source>();
            for (var resource : resources) try (var in = resource.getInputStream()) {
                discovered.add(new Source(resource.getFilename(), in.readAllBytes()));
            }
            return inventory(discovered);
        } catch (Exception rejected) {
            throw new IllegalStateException("RUNTIME_MIGRATION_SOURCE_INVENTORY_REJECTED");
        }
    }

    public static boolean acceptedTen(Environment env) {
        String value = env.getProperty(LINEAGE, "7");
        require(Set.of("7", "10").contains(value), "UNSUPPORTED_RUNTIME_LINEAGE");
        if (value.equals("7")) return false;
        var target = PortableDevelopmentGuard.configured(env);
        require(CONSENT.equals(env.getProperty(PREFIX + "consent"))
                && env.getProperty(PREFIX + "acceptance-approved", Boolean.class, false)
                && target.schema().equals(env.getProperty(PREFIX + "approved-schema"))
                && SeasonRegistrationCandidate.V8_SHA.equals(env.getProperty(PREFIX + "approved-v8-sha256"))
                && SeasonRegistrationCandidate.V9_SHA.equals(env.getProperty(PREFIX + "approved-v9-sha256"))
                && TournamentStartSchemaVerifier.SHA.equals(env.getProperty(PREFIX + "approved-v10-sha256")),
                "V1_V10_ACCEPTANCE_AND_TARGET_APPROVAL_REQUIRED");
        require(env.getProperty(PREFIX + "approved-server-uuid", "").matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                && env.getProperty(PREFIX + "approved-mysql-version", "").matches("8[.]0[.][0-9]+")
                && env.getProperty(PREFIX + "migrator-definer", "").matches("[A-Za-z0-9_.$-]+@[%A-Za-z0-9_.:-]+"),
                "EXACT_ACCEPTED_SERVER_AND_DEFINER_REQUIRED");
        return true;
    }

    /** Runs in Boot's customizer, before the initializer can execute migrations. */
    public static void customize(Environment env, FluentConfiguration config) {
        var selected = selectedSources(env);
        config.resourceProvider(new SelectedResources(selected));
        // Prevent classpath callbacks/Java migrations from escaping the reviewed SQL inventory.
        config.javaMigrationClassProvider(NO_JAVA).javaMigrations().callbacks(new org.flywaydb.core.api.callback.Callback[0]).skipDefaultCallbacks(true);
    }

    /** V11 is repository-only. Even accepted-ten validation cannot see/execute it. */
    private static Map<String,byte[]> selectedSources(Environment env){
        boolean ten=acceptedTen(env);var selected=new LinkedHashMap<>(sources());
        selected.remove(TournamentResultSchemaVerifier.SCRIPT);
        if(!ten)selected.keySet().removeAll(Set.of(SeasonRegistrationCandidate.V8,SeasonRegistrationCandidate.V9,TournamentStartSchemaVerifier.SCRIPT));
        return selected;
    }

    static void requireSelection(Environment env, Configuration config) {
        require(config.getResourceProvider() instanceof SelectedResources, "GUARDED_RUNTIME_SELECTION_REQUIRED");
        var actual = (SelectedResources) config.getResourceProvider();
        var expected = selectedSources(env);
        require(actual.matches(expected) && config.getJavaMigrations().length == 0
                && config.getCallbacks().length == 0 && config.isSkipDefaultCallbacks()
                && config.getJavaMigrationClassProvider() == NO_JAVA && config.getResolvers().length == 0
                && !config.isSkipDefaultResolvers(), "GUARDED_RUNTIME_SELECTION_CHANGED");
    }

    /** Future accepted installation only: full verification BEFORE Flyway validate, never migrate. */
    static void validateAccepted(Environment env, DataSource ds, Flyway flyway) {
        require(acceptedTen(env), "V1_V10_ACCEPTANCE_REQUIRED");
        var config = flyway.getConfiguration();
        requireSelection(env, config);
        require(config.getDataSource() == ds && config.isCleanDisabled() && !config.isBaselineOnMigrate()
                && !config.isCreateSchemas() && !config.isOutOfOrder() && config.isValidateOnMigrate()
                && config.getSchemas().length == 0 && config.getDefaultSchema() == null
                && "flyway_schema_history".equals(config.getTable()) && config.getTarget() != null
                && "10".equals(config.getTarget().getVersion()) && config.getLocations().length == 1
                && "classpath:db/migration".equals(config.getLocations()[0].getDescriptor())
                && !env.containsProperty("spring.flyway.init-sqls")
                && !env.getProperty("spring.flyway.skip-executing-migrations", Boolean.class, false), "UNAPPROVED_ACCEPTED_LINEAGE_CONFIGURATION");
        PortableDevelopmentGuard.connection(env, ds, false);
        var query = new JdbcTemplate(ds);
        var identity = query.queryForMap("SELECT @@server_uuid AS uuid,VERSION() AS version");
        require(env.getProperty(PREFIX + "approved-server-uuid").equals(WorkflowSchemaVerifier.text(identity, "uuid"))
                && env.getProperty(PREFIX + "approved-mysql-version").equals(WorkflowSchemaVerifier.text(identity, "version")), "ACCEPTED_SERVER_IDENTITY_MISMATCH");
        var prefix = new LinkedHashMap<>(sources());
        prefix.remove(TournamentResultSchemaVerifier.SCRIPT); // Repository promotion is not accepted-ten history.
        byte[] ten = prefix.remove(TournamentStartSchemaVerifier.SCRIPT);
        String schema = PortableDevelopmentGuard.configured(env).schema();
        String user = env.getRequiredProperty("spring.datasource.username");
        // Exact successful history 1-10 and every installed object must already exist. Empty/V7/partial DB rejects.
        TournamentStartSchemaVerifier.verify(query::queryForList, prefix, ten, schema, user);
        TournamentStartSchemaVerifier.verifyDefiners(query::queryForList, prefix, ten, env.getRequiredProperty(PREFIX + "migrator-definer"));
        flyway.validate();
    }

    private static final class SelectedResources implements ResourceProvider {
        private final Map<String,byte[]> bytes = new LinkedHashMap<>();
        private final Map<String,LoadableResource> resources = new LinkedHashMap<>();
        SelectedResources(Map<String,byte[]> selected) {
            selected.forEach((name, raw) -> {
                bytes.put(name, raw.clone());
                resources.put(name, MembershipMigrationManifest.resource(name, new String(raw, StandardCharsets.UTF_8)));
            });
        }
        boolean matches(Map<String,byte[]> expected) {
            return bytes.keySet().equals(expected.keySet()) && bytes.entrySet().stream().allMatch(e -> Arrays.equals(e.getValue(), expected.get(e.getKey())));
        }
        public LoadableResource getResource(String name) { return resources.get(name); }
        public Collection<LoadableResource> getResources(String prefix, String[] suffixes) {
            return resources.values().stream().filter(r -> r.getFilename().startsWith(prefix)
                    && Arrays.stream(suffixes).anyMatch(r.getFilename()::endsWith)).toList();
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
