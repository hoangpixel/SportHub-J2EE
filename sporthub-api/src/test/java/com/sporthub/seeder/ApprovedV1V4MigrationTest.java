package com.sporthub.seeder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ApprovedV1V4MigrationTest {
    static final String USER = "migration_test";
    static final String[] COMMAND = {"--migrate-v1-v4-once"};

    static List<String> grants() {
        String account = "`" + USER + "`@`localhost`";
        return List.of(
                "GRANT USAGE ON *.* TO " + account,
                "GRANT SELECT, INSERT, UPDATE, CREATE, REFERENCES, INDEX, ALTER ON `"
                        + ApprovedV1V4Migration.SCHEMA.replace("_", String.valueOf((char) 92) + "_")
                        + "`.* TO "
                        + account);
    }

    static ApprovedV1V4Migration.State state() {
        var i = new HashMap<String, String>();
        i.put("version", "8.0.46");
        i.put("port", "3306");
        i.put("uuid", ApprovedV1V4Migration.UUID);
        i.put("schema", ApprovedV1V4Migration.SCHEMA);
        i.put("charset", "utf8mb4");
        i.put("collation", "utf8mb4_0900_ai_ci");
        i.put("current_user", USER + "@localhost");
        i.put("current_role", "NONE");
        i.put("mandatory_roles", "");
        i.put("partial_revokes", "0");
        i.put("engine", "InnoDB");
        i.put("foreign_keys", "1");
        i.put("unique_checks", "1");
        i.put("sql_mode", "STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
        return new ApprovedV1V4Migration.State(
                i, grants(), Map.of("TABLES", 0L, "TRIGGERS", 0L, "ROUTINES", 0L, "EVENTS", 0L));
    }

    static ApprovedV1V4Migration.Credentials credentials() {
        return new ApprovedV1V4Migration.Credentials(
                USER, UUID.randomUUID().toString().toCharArray());
    }

    @Test
    void defaultDisabledAndWrongCommandResolveNeitherCredentialsNorDatabase() {
        assertFalse(
                ApprovedV1V4Migration.run(
                        new String[0],
                        () -> {
                            throw new AssertionError("Credential read");
                        },
                        () -> {
                            throw new AssertionError("Source read");
                        },
                        (c, s) -> {
                            throw new AssertionError("Database open");
                        }));
        assertThrows(
                IllegalStateException.class,
                () ->
                        ApprovedV1V4Migration.run(
                                new String[] {"--migrate-other"},
                                () -> {
                                    throw new AssertionError();
                                },
                                Map::of,
                                (c, s) -> {
                                    throw new AssertionError();
                                }));
    }

    @Test
    void exactTargetVersionUuidCharsetAndPrivilegeModeAreRequired() {
        ApprovedV1V4Migration.verify(state(), USER, true);
        for (String key :
                List.of(
                        "schema",
                        "uuid",
                        "version",
                        "charset",
                        "collation",
                        "port",
                        "current_user",
                        "partial_revokes",
                        "engine")) {
            var valid = state();
            valid.identity().put(key, "wrong");
            assertThrows(
                    IllegalStateException.class,
                    () -> ApprovedV1V4Migration.verify(valid, USER, true));
        }
    }

    @Test
    void missingCredentialsRootGlobalRolesWildcardAndGrantOptionReject() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        new ApprovedV1V4Migration.Credentials(
                                "root", UUID.randomUUID().toString().toCharArray()));
        assertThrows(
                IllegalStateException.class,
                () -> new ApprovedV1V4Migration.Credentials(USER, null));
        assertThrows(
                IllegalStateException.class,
                () -> new ApprovedV1V4Migration.Credentials(null, null));
        for (String unsafe :
                List.of(
                        "GRANT SELECT ON *.* TO `" + USER + "`@`localhost`",
                        grants().getLast() + " WITH GRANT OPTION",
                        grants().getLast().replace("SELECT,", "DROP, SELECT,"),
                        grants().getLast().replace(String.valueOf((char) 92) + "_", "_"),
                        "GRANT `administrator`@`%` TO `" + USER + "`@`localhost`")) {
            var all = new ArrayList<>(grants());
            all.add(unsafe);
            assertThrows(
                    IllegalStateException.class,
                    () -> ApprovedV1V4Migration.verifyGrants(all, USER));
        }
        var roles = state();
        roles.identity().put("current_role", "role");
        assertThrows(
                IllegalStateException.class, () -> ApprovedV1V4Migration.verify(roles, USER, true));
        assertThrows(
                IllegalStateException.class,
                () -> ApprovedV1V4Migration.verifyGrants(List.of(grants().getFirst()), USER));
    }

    @Test
    void actualPinnedSourcesPassMissingUnexpectedOrChangedBytesFailBeforeCredentials()
            throws Exception {
        var source = ApprovedV1V4Migration.verifySources(legacyPinnedBytes());
        assertEquals(ApprovedV1V4Migration.PINS.keySet(), source.keySet());
        var bytes = new TreeMap<String, byte[]>();
        source.forEach((n, s) -> bytes.put(n, s.getBytes(StandardCharsets.UTF_8)));
        assertEquals(source, ApprovedV1V4Migration.verifySources(bytes));
        bytes.remove("V4__court_reservations.sql");
        assertThrows(IllegalStateException.class, () -> ApprovedV1V4Migration.verifySources(bytes));
        source.forEach((n, s) -> bytes.put(n, s.getBytes(StandardCharsets.UTF_8)));
        bytes.put("V5__unexpected.sql", new byte[0]);
        assertThrows(IllegalStateException.class, () -> ApprovedV1V4Migration.verifySources(bytes));
        bytes.remove("V5__unexpected.sql");
        bytes.get("V1__core_schema.sql")[0] ^= 1;
        assertThrows(IllegalStateException.class, () -> ApprovedV1V4Migration.verifySources(bytes));
        assertThrows(
                IllegalStateException.class,
                () ->
                        ApprovedV1V4Migration.run(
                                COMMAND,
                                () -> {
                                    throw new AssertionError("No secret before pins");
                                },
                                () -> ApprovedV1V4Migration.verifySources(bytes),
                                (c, s) -> {
                                    throw new AssertionError();
                                }));
    }

    @Test
    void nonemptyDatabaseOrUnverifiableInventoryNeverMigrates() {
        var boundary = mock(ApprovedV1V4Migration.Boundary.class);
        var valid = state();
        var objects = new HashMap<>(valid.objects());
        objects.put("TABLES", 1L);
        when(boundary.preflight())
                .thenReturn(
                        new ApprovedV1V4Migration.State(valid.identity(), valid.grants(), objects));
        assertThrows(
                IllegalStateException.class,
                () ->
                        ApprovedV1V4Migration.run(
                                COMMAND,
                                ApprovedV1V4MigrationTest::credentials,
                                Map::of,
                                (c, s) -> boundary));
        verify(boundary, never()).migrateOnce();
        verify(boundary).close();
        assertThrows(
                IllegalStateException.class,
                () ->
                        ApprovedV1V4Migration.verify(
                                new ApprovedV1V4Migration.State(
                                        valid.identity(), valid.grants(), Map.of()),
                                USER,
                                true));
    }

    @Test
    void oneMigrateThenValidatePostflightAndCloseNoRetryOnFailure() {
        var boundary = mock(ApprovedV1V4Migration.Boundary.class);
        when(boundary.preflight()).thenReturn(state());
        assertTrue(
                ApprovedV1V4Migration.run(
                        COMMAND,
                        ApprovedV1V4MigrationTest::credentials,
                        Map::of,
                        (c, s) -> boundary));
        var order = inOrder(boundary);
        order.verify(boundary).preflight();
        order.verify(boundary).migrateOnce();
        order.verify(boundary).validate();
        order.verify(boundary).postflight();
        order.verify(boundary).close();
        verifyNoMoreInteractions(boundary);
        var failed = mock(ApprovedV1V4Migration.Boundary.class);
        when(failed.preflight()).thenReturn(state());
        doThrow(new IllegalStateException("synthetic failure")).when(failed).migrateOnce();
        assertThrows(
                IllegalStateException.class,
                () ->
                        ApprovedV1V4Migration.run(
                                COMMAND,
                                ApprovedV1V4MigrationTest::credentials,
                                Map::of,
                                (c, s) -> failed));
        verify(failed, times(1)).migrateOnce();
        verify(failed, never()).validate();
        verify(failed, never()).postflight();
        verify(failed).close();
        try (var secret = credentials()) {
            assertEquals("Credentials[REDACTED]", secret.toString());
        }
    }

    private static Map<String, byte[]> legacyPinnedBytes() throws Exception {

        var bytes = new TreeMap<String, byte[]>();
        for (String file : ApprovedV1V4Migration.PINS.keySet()) {
            try (var source =
                    new org.springframework.core.io.ClassPathResource("db/migration/" + file)
                            .getInputStream()) {
                bytes.put(file, source.readAllBytes());
            }
        }
        return bytes;
    }

    @Test
    void realMembershipV5IsRuntimeMigrationButRemainsUnexpectedToLegacyFourSourceGuard()
            throws Exception {
        var legacy = legacyPinnedBytes();
        try (var v5 =
                new org.springframework.core.io.ClassPathResource(
                                "db/migration/V5__team_membership.sql")
                        .getInputStream()) {
            legacy.put("V5__team_membership.sql", v5.readAllBytes());
        }
        assertEquals(
                "V1_V4_SOURCE_INVENTORY",
                assertThrows(
                                IllegalStateException.class,
                                () -> ApprovedV1V4Migration.verifySources(legacy))
                        .getMessage());
        var runtime =
                com.sporthub.config.MembershipMigrationManifest.load(
                        new org.springframework.mock.env.MockEnvironment());
        assertEquals(5, runtime.size());
        assertTrue(runtime.containsKey("V5__team_membership.sql"));
    }
}
