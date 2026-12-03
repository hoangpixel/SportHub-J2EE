package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeV24Test {
    private static final String SCHEMA = "sporthub_production";
    private static final String URL = "jdbc:mysql://mysql:3306/" + SCHEMA
            + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&sslMode=DISABLED&allowPublicKeyRetrieval=true";

    private MockEnvironment runtime() {
        var env = new MockEnvironment().withProperty("spring.datasource.url", URL)
                .withProperty("spring.datasource.username", "sporthub_app")
                .withProperty("spring.datasource.password", "synthetic-only")
                .withProperty("sporthub.runtime.schema", SCHEMA)
                .withProperty("sporthub.runtime.principal", "sporthub_app@%")
                .withProperty("sporthub.runtime.definer", "sporthub_definer@localhost")
                .withProperty("sporthub.runtime.server-uuid", "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
                .withProperty("sporthub.runtime.mysql-version", "8.0.46")
                .withProperty("FRONTEND_ORIGIN", "https://sporthub.example.invalid")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.jpa.properties.hibernate.jdbc.time_zone", "UTC")
                .withProperty("spring.sql.init.mode", "never")
                .withProperty("spring.batch.jdbc.initialize-schema", "never");
        env.setActiveProfiles("runtime");
        return env;
    }

    @Test void dockerRuntimeUsesSeparateTargetAndEnablesTeamCapabilityWithMigrationOff() {
        var env = runtime();
        var target = RuntimeV24.configured(env);
        assertTrue(target.installedRuntime());
        assertTrue(RuntimeV24.team(env));
        assertFalse(DevelopmentV13Bootstrap.enabled(env));
        assertDoesNotThrow(() -> LocalV11WorkflowConfiguration.approval(env));
        assertDoesNotThrow(() -> TeamMembershipRuntimePrerequisites.verify(env));
        assertThrows(IllegalStateException.class, () -> new TournamentResultSchemaVerifier.Target(
                target.schema(), target.user(), target.uuid(), target.version(), target.port(), target.url(), target.definer()));
    }

    @Test void rejectsMixedProfilesWrongEndpointRootAndStartupWritersBeforeConnecting() {
        var mixed = runtime();
        mixed.setActiveProfiles("runtime", "dev");
        assertThrows(IllegalStateException.class, () -> RuntimeV24.configured(mixed));
        for (String url : List.of(URL.replace("//mysql", "//localhost"), URL.replace(":3306", ":3307"),
                URL.replace(SCHEMA, "sporthub_other"), URL + "&allowMultiQueries=true",
                URL.replace("forceConnectionTimeZoneToSession=true", "forceConnectionTimeZoneToSession=false"))) {
            assertThrows(IllegalStateException.class, () -> RuntimeV24.configured(runtime().withProperty("spring.datasource.url", url)));
        }
        assertThrows(IllegalStateException.class, () -> RuntimeV24.configured(runtime().withProperty("spring.datasource.username", "root")));
        assertThrows(IllegalStateException.class, () -> RuntimeV24.configured(runtime().withProperty("sporthub.runtime.definer", "root@localhost")));
        for (String key : List.of("DB_AUTO_MIGRATE_V15", "spring.flyway.enabled", "app.demo-accounts.enabled", "sporthub.seed.enabled", "spring.batch.job.enabled")) {
            var ds = mock(DataSource.class);
            assertThrows(IllegalStateException.class, () -> RuntimeV24.verifyInstalled(runtime().withProperty(key,"true"), ds));
            verifyNoInteractions(ds);
        }
    }

    @Test void validatorHasOnlyThePinnedV24SourcesAndNoMigrationCallbacks() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:runtime-v24-validator", "sa", "");
        var configuration = RuntimeMigrationSelection.runtimeV24Validator(ds).getConfiguration();
        var files = configuration.getResourceProvider().getResources("V", new String[]{".sql"});
        assertEquals(24, files.size());
        assertTrue(files.stream().anyMatch(file -> BookingSchemaMigration.SCRIPT.equals(file.getFilename())));
        assertTrue(files.stream().anyMatch(file -> VenueBatchMigration.SCRIPT.equals(file.getFilename())));
        assertFalse(files.stream().anyMatch(file -> BatchSchemaVerifier.SCRIPT.equals(file.getFilename())));
        assertEquals(0, configuration.getCallbacks().length);
        assertEquals(0, configuration.getIgnoreMigrationPatterns().length);
        assertTrue(configuration.isCleanDisabled());
        assertFalse(configuration.isCreateSchemas());
    }

    @Test void productionHistoryRequiresAllVersionsWithAuthenticChecksumsAndSuccess() {
        var sources = DevelopmentV13Bootstrap.integratedSources(true);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        sources.forEach((name, contents) -> {
            int version = facts.size()+1;
            facts.add(new SeasonRegistrationCandidate.Applied(version, String.valueOf(version), name,
                    MembershipMigrationManifest.checksum(name,new String(contents,StandardCharsets.UTF_8)), true, "SQL"));
        });
        var prefix = RuntimeMigrationSelection.sources();
        var twelve = sources.get(TournamentUnrankedSchemaVerifier.SCRIPT);
        assertDoesNotThrow(() -> LocalV11WorkflowConfiguration.verifyAccountHistory(runtime(),prefix,twelve,facts));
        assertThrows(IllegalStateException.class, () -> LocalV11WorkflowConfiguration.verifyAccountHistory(runtime(),prefix,twelve,facts.subList(0,23)));
        var good = facts.getLast();
        facts.set(23,new SeasonRegistrationCandidate.Applied(24,"24",good.script(),good.checksum()+1,true,"SQL"));
        assertThrows(IllegalStateException.class, () -> LocalV11WorkflowConfiguration.verifyAccountHistory(runtime(),prefix,twelve,facts));
        facts.set(23,new SeasonRegistrationCandidate.Applied(24,"24",good.script(),good.checksum(),false,"SQL"));
        assertThrows(IllegalStateException.class, () -> LocalV11WorkflowConfiguration.verifyAccountHistory(runtime(),prefix,twelve,facts));
    }

    @Test void triggerMetadataProjectionIsScopedAndAllowsNoRuntimeDdlOrHistoryWrites() {
        String definition = RuntimeV24.triggerViewDefinition();
        assertTrue(RuntimeV24.triggerViewMatches(definition, SCHEMA));
        String projected = java.util.Arrays.stream(RuntimeV24.TRIGGER_COLUMNS.split(","))
                .map(name -> "`j`.`" + name + "` AS `" + name + "`")
                .collect(java.util.stream.Collectors.joining(","));
        assertTrue(RuntimeV24.triggerViewMatches("select " + projected
                + definition.substring(definition.indexOf(" FROM ")), SCHEMA));
        assertFalse(RuntimeV24.triggerViewMatches(definition+" or 1=1", SCHEMA));
        assertFalse(RuntimeV24.triggerViewMatches(definition.replace("ERROR ON EMPTY","NULL ON EMPTY"), SCHEMA));
        String function = RuntimeV24.triggerFunctionDefinition(SCHEMA);
        assertTrue(RuntimeV24.triggerFunctionMatches(function, SCHEMA));
        assertFalse(RuntimeV24.triggerFunctionMatches(function.replace(SCHEMA,"sporthub_other"), SCHEMA));
        assertFalse(RuntimeV24.triggerFunctionMatches(function.replace("WHERE ", "WHERE 1=1 OR "), SCHEMA));
        assertTrue(RuntimeV24.metadataSql("SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()").contains(RuntimeV24.TRIGGER_VIEW));
        assertTrue(RuntimeV24.metadataSql("SELECT TRIGGER_NAME FROM team_membership_schema_triggers")
                .endsWith("EVENT_OBJECT_TABLE IN ('team_members','team_membership_audits')"));
        String read = "GRANT SELECT, SHOW VIEW ON `sporthub\\_production`.* TO `sporthub_app`@`%`";
        var allowed = Map.<String,Object>of("grant",read);
        var grants = new ArrayList<>(List.of(allowed));
        grants.add(Map.of("grant","GRANT SHOW_ROUTINE ON *.* TO `sporthub_app`@`%`"));
        for (String scope : List.of("UPDATE ON `sporthub_production`.`users`",
                "UPDATE ON `sporthub_production`.`sports`", "UPDATE ON `sporthub_production`.`teams`",
                "INSERT, UPDATE ON `sporthub_production`.`team_members`",
                "INSERT ON `sporthub_production`.`team_membership_audits`")) {
            grants.add(Map.of("grant", "GRANT "+scope+" TO `sporthub_app`@`%`"));
        }
        assertDoesNotThrow(() -> RuntimeV24.requireGrants(grants, SCHEMA));
        assertThrows(IllegalStateException.class, () -> RuntimeV24.requireGrants(grants.subList(0, grants.size()-1), SCHEMA));
        for (String scope : List.of("TRIGGER ON `sporthub_production`.`users`", "UPDATE ON `sporthub_production`.`flyway_schema_history`",
                "SELECT ON `sporthub_other`.*", "SELECT ON *.*", "DELETE ON `sporthub_production`.`team_membership_audits`")) {
            var unsafe = new ArrayList<>(grants);
            unsafe.add(Map.of("grant", "GRANT "+scope+" TO `sporthub_app`@`%`"));
            assertThrows(IllegalStateException.class, () -> RuntimeV24.requireGrants(unsafe, SCHEMA));
        }
    }
}
