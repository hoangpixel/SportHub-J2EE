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

class CloudRuntimeTest {
    private static final String SCHEMA = "sporthub_production";
    private static final String URL =
            "jdbc:mysql://mysql:3306/"
                    + SCHEMA
                    + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&sslMode=DISABLED&allowPublicKeyRetrieval=true";

    private MockEnvironment runtime() {
        var env =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", URL)
                        .withProperty("spring.datasource.username", "sporthub_app")
                        .withProperty("spring.datasource.password", "synthetic-only")
                        .withProperty("sporthub.runtime.schema", SCHEMA)
                        .withProperty("sporthub.runtime.principal", "sporthub_app@%")
                        .withProperty("sporthub.runtime.definer", "sporthub_definer@localhost")
                        .withProperty(
                                "sporthub.runtime.server-uuid",
                                "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
                        .withProperty("sporthub.runtime.mysql-version", "8.0.46")
                        .withProperty("FRONTEND_ORIGIN", "https://sporthub.example.invalid")
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.jpa.properties.hibernate.jdbc.time_zone", "UTC")
                        .withProperty("spring.sql.init.mode", "never")
                        .withProperty("spring.batch.jdbc.initialize-schema", "never");
        env.setActiveProfiles("runtime");
        return env;
    }

    @Test
    void dockerRuntimeUsesSeparateTargetAndEnablesTeamCapabilityWithMigrationOff() {
        var env = runtime();
        var target = CloudRuntime.configured(env);
        assertTrue(target.installedRuntime());
        assertTrue(CloudRuntime.team(env));
        assertFalse(DevelopmentV13Bootstrap.enabled(env));
        assertDoesNotThrow(() -> LocalV11WorkflowConfiguration.approval(env));
        assertDoesNotThrow(() -> TeamMembershipRuntimePrerequisites.verify(env));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                target.schema(),
                                target.user(),
                                target.uuid(),
                                target.version(),
                                target.port(),
                                target.url(),
                                target.definer()));
    }

    @Test
    void rejectsMixedProfilesWrongEndpointRootAndStartupWritersBeforeConnecting() {
        var mixed = runtime();
        mixed.setActiveProfiles("runtime", "dev");
        assertThrows(IllegalStateException.class, () -> CloudRuntime.configured(mixed));
        for (String url :
                List.of(
                        URL.replace("//mysql", "//localhost"),
                        URL.replace(":3306", ":3307"),
                        URL.replace(SCHEMA, "sporthub_other"),
                        URL + "&allowMultiQueries=true",
                        URL.replace(
                                "forceConnectionTimeZoneToSession=true",
                                "forceConnectionTimeZoneToSession=false"))) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            CloudRuntime.configured(
                                    runtime().withProperty("spring.datasource.url", url)));
        }
        assertThrows(
                IllegalStateException.class,
                () ->
                        CloudRuntime.configured(
                                runtime().withProperty("spring.datasource.username", "root")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        CloudRuntime.configured(
                                runtime()
                                        .withProperty(
                                                "sporthub.runtime.definer", "root@localhost")));
        for (String key :
                List.of(
                        "DB_AUTO_MIGRATE_V15",
                        "spring.flyway.enabled",
                        "app.demo-accounts.enabled",
                        "sporthub.seed.enabled",
                        "spring.batch.job.enabled")) {
            var ds = mock(DataSource.class);
            assertThrows(
                    IllegalStateException.class,
                    () -> CloudRuntime.verifyInstalled(runtime().withProperty(key, "true"), ds));
            verifyNoInteractions(ds);
        }
    }

    @Test
    void supportVisibilityShapeKeepsBothForeignKeysAndTheInboxIndex() {
        var table = SupportVisibilityMigration.shape();
        assertEquals("utf8mb4_unicode_ci", table.tableCollation);
        assertEquals(java.util.List.of("conversation_id", "user_id"), table.keys.get("PRIMARY").columns());
        assertEquals(java.util.List.of("user_id", "hidden", "conversation_id"),
                table.keys.get("idx_support_visibility_inbox").columns());
        assertEquals(SupportVisibilityMigration.DEFAULT_FOREIGN_KEYS, table.fks.keySet());
    }

    @Test
    void validatorHasOnlyThePinnedCloudSourcesAndNoMigrationCallbacks() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:cloud-validator", "sa", "");
        var configuration = RuntimeMigrationSelection.cloudValidator(ds).getConfiguration();
        var files = configuration.getResourceProvider().getResources("V", new String[] {".sql"});
        assertEquals(30, files.size());
        assertEquals("30", configuration.getTarget().getVersion());
        var staged = RuntimeMigrationSelection.cloudFlyway(ds, 28).load().getConfiguration();
        assertEquals("28", staged.getTarget().getVersion());
        assertEquals(28, staged.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        var refund = WorkflowSchemaModel.extension(
                new java.util.TreeMap<>(),
                new String(BookingRefundRequestMigration.source(), StandardCharsets.UTF_8)
                        + new String(BookingRefundRequestMigration.transferSource(), StandardCharsets.UTF_8))
                .tables.get(BookingRefundRequestMigration.TABLE);
        assertTrue(refund.columns.get("account_number").nullable());
        var order = new java.util.ArrayList<>(refund.columns.keySet());
        assertEquals(java.util.List.of("bank_name", "account_number", "account_holder"), order.subList(7, 10));
        assertEquals(java.util.List.of("transfer_started_at", "confirmed_by", "transfer_workflow"),
                order.subList(order.size() - 3, order.size()));
        assertTrue(
                files.stream()
                        .anyMatch(
                                file ->
                                        BookingAttendanceMigration.SCRIPT.equals(
                                                file.getFilename())));
        assertTrue(
                files.stream()
                        .anyMatch(
                                file ->
                                        RecurringBookingRequestMigration.SCRIPT.equals(
                                                file.getFilename())));
        assertTrue(
                files.stream()
                        .anyMatch(
                                file -> BookingSchemaMigration.SCRIPT.equals(file.getFilename())));
        assertTrue(
                files.stream()
                        .anyMatch(file -> VenueBatchMigration.SCRIPT.equals(file.getFilename())));
        assertFalse(
                files.stream()
                        .anyMatch(file -> BatchSchemaVerifier.SCRIPT.equals(file.getFilename())));
        assertEquals(0, configuration.getCallbacks().length);
        assertEquals(0, configuration.getIgnoreMigrationPatterns().length);
        assertTrue(configuration.isCleanDisabled());
        assertFalse(configuration.isCreateSchemas());
    }

    @Test
    void productionHistoryRequiresAllVersionsWithAuthenticChecksumsAndSuccess() {
        var sources = DevelopmentV13Bootstrap.integratedSources(true);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        sources.forEach(
                (name, contents) -> {
                    int version = facts.size() + 1;
                    facts.add(
                            new SeasonRegistrationCandidate.Applied(
                                    version,
                                    String.valueOf(version),
                                    name,
                                    MembershipMigrationManifest.checksum(
                                            name, new String(contents, StandardCharsets.UTF_8)),
                                    true,
                                    "SQL"));
                });
        var prefix = RuntimeMigrationSelection.sources();
        var twelve = sources.get(TournamentUnrankedSchemaVerifier.SCRIPT);
        assertDoesNotThrow(
                () ->
                        LocalV11WorkflowConfiguration.verifyAccountHistory(
                                runtime(), prefix, twelve, facts));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV11WorkflowConfiguration.verifyAccountHistory(
                                runtime(), prefix, twelve, facts.subList(0, 24)));
        var good = facts.getLast();
        facts.set(
                28,
                new SeasonRegistrationCandidate.Applied(
                        29, "29", good.script(), good.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV11WorkflowConfiguration.verifyAccountHistory(
                                runtime(), prefix, twelve, facts));
        facts.set(
                28,
                new SeasonRegistrationCandidate.Applied(
                        29, "29", good.script(), good.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV11WorkflowConfiguration.verifyAccountHistory(
                                runtime(), prefix, twelve, facts));
    }

    @Test
    void explicitUpgradeBindsConsentToTheConfiguredSchemaAndServer() {
        String uuid = "00112233-4455-6677-8899-aabbccddeeff";
        var env =
                Map.of(
                        "SPORTHUB_RUNTIME_SCHEMA",
                        SCHEMA,
                        "SPORTHUB_RUNTIME_SERVER_UUID",
                        uuid,
                        "SPORTHUB_RUNTIME_MYSQL_VERSION",
                        "8.0.46");
        var target = CloudSchemaUpgrade.target(new String[] {"V24_TO_V28", SCHEMA, uuid}, env);
        assertEquals("sporthub_migrator", target.user());
        assertEquals(
                target, CloudSchemaUpgrade.target(new String[] {"V25_TO_V28", SCHEMA, uuid}, env));
        assertEquals(
                target, CloudSchemaUpgrade.target(new String[] {"V27_TO_V28", SCHEMA, uuid}, env));
        assertEquals(
                target, CloudSchemaUpgrade.target(new String[] {"V28_TO_V29", SCHEMA, uuid}, env));
        assertEquals(
                target, CloudSchemaUpgrade.target(new String[] {"V29_TO_V30", SCHEMA, uuid}, env));
        assertThrows(
                IllegalStateException.class,
                () -> CloudSchemaUpgrade.target(new String[] {"V26_TO_V27", SCHEMA, uuid}, env));
        assertTrue(target.url().startsWith("jdbc:mysql://mysql:3306/" + SCHEMA + "?"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        CloudSchemaUpgrade.target(
                                new String[] {"V24_TO_V28", "sporthub_other", uuid}, env));
        assertThrows(
                IllegalStateException.class,
                () ->
                        CloudSchemaUpgrade.target(
                                new String[] {"V24_TO_V28", SCHEMA, "wrong-uuid"}, env));
    }

    @Test
    void triggerMetadataProjectionIsScopedAndAllowsNoRuntimeDdlOrHistoryWrites() {
        String definition = CloudRuntime.triggerViewDefinition();
        assertTrue(CloudRuntime.triggerViewMatches(definition, SCHEMA));
        String projected =
                java.util.Arrays.stream(CloudRuntime.TRIGGER_COLUMNS.split(","))
                        .map(name -> "`j`.`" + name + "` AS `" + name + "`")
                        .collect(java.util.stream.Collectors.joining(","));
        assertTrue(
                CloudRuntime.triggerViewMatches(
                        "select " + projected + definition.substring(definition.indexOf(" FROM ")),
                        SCHEMA));
        assertFalse(CloudRuntime.triggerViewMatches(definition + " or 1=1", SCHEMA));
        assertFalse(
                CloudRuntime.triggerViewMatches(
                        definition.replace("ERROR ON EMPTY", "NULL ON EMPTY"), SCHEMA));
        String function = CloudRuntime.triggerFunctionDefinition(SCHEMA);
        assertTrue(CloudRuntime.triggerFunctionMatches(function, SCHEMA));
        assertFalse(
                CloudRuntime.triggerFunctionMatches(
                        function.replace(SCHEMA, "sporthub_other"), SCHEMA));
        assertFalse(
                CloudRuntime.triggerFunctionMatches(
                        function.replace("WHERE ", "WHERE 1=1 OR "), SCHEMA));
        assertTrue(
                CloudRuntime.metadataSql(
                                "SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()")
                        .contains(CloudRuntime.TRIGGER_VIEW));
        assertTrue(
                CloudRuntime.metadataSql("SELECT TRIGGER_NAME FROM team_membership_schema_triggers")
                        .endsWith(
                                "EVENT_OBJECT_TABLE IN ('team_members','team_membership_audits')"));
        String read = "GRANT SELECT, SHOW VIEW ON `sporthub\\_production`.* TO `sporthub_app`@`%`";
        var allowed = Map.<String, Object>of("grant", read);
        var grants = new ArrayList<>(List.of(allowed));
        grants.add(Map.of("grant", "GRANT SHOW_ROUTINE ON *.* TO `sporthub_app`@`%`"));
        for (String scope :
                List.of(
                        "UPDATE ON `sporthub_production`.`users`",
                        "UPDATE ON `sporthub_production`.`sports`",
                        "UPDATE ON `sporthub_production`.`teams`",
                        "INSERT, UPDATE ON `sporthub_production`.`team_members`",
                        "INSERT ON `sporthub_production`.`team_membership_audits`",
                        "INSERT, UPDATE ON `sporthub_production`.`bookings`",
                        "INSERT, UPDATE ON `sporthub_production`.`payments`",
                        "INSERT, UPDATE ON `sporthub_production`.`booking_groups`",
                        "INSERT, UPDATE ON `sporthub_production`.`recurring_booking_requests`",
                        "INSERT, UPDATE ON `sporthub_production`.`booking_attendance`",
                        "INSERT, UPDATE ON `sporthub_production`.`booking_refund_requests`",
                        "INSERT, UPDATE ON `sporthub_production`.`support_conversation_visibility`")) {
            grants.add(Map.of("grant", "GRANT " + scope + " TO `sporthub_app`@`%`"));
        }
        assertDoesNotThrow(() -> CloudRuntime.requireGrants(grants, SCHEMA));
        assertThrows(
                IllegalStateException.class,
                () -> CloudRuntime.requireGrants(grants.subList(0, grants.size() - 1), SCHEMA));
        for (String scope :
                List.of(
                        "TRIGGER ON `sporthub_production`.`users`",
                        "UPDATE ON `sporthub_production`.`flyway_schema_history`",
                        "SELECT ON `sporthub_other`.*",
                        "SELECT ON *.*",
                        "DELETE ON `sporthub_production`.`team_membership_audits`",
                        "DELETE ON `sporthub_production`.`booking_groups`",
                        "DELETE ON `sporthub_production`.`recurring_booking_requests`",
                        "DELETE ON `sporthub_production`.`booking_attendance`",
                        "DELETE ON `sporthub_production`.`support_conversation_visibility`")) {
            var unsafe = new ArrayList<>(grants);
            unsafe.add(Map.of("grant", "GRANT " + scope + " TO `sporthub_app`@`%`"));
            assertThrows(
                    IllegalStateException.class, () -> CloudRuntime.requireGrants(unsafe, SCHEMA));
        }
    }
}
