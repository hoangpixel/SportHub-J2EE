package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import static com.sporthubrank.acceptance.V12ManualMysqlSupport.*;
import com.sporthub.config.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.parallel.ResourceLock;
import static org.mockito.Mockito.*;
import java.sql.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@ResourceLock("SYSTEM_PROPERTIES")
class V12ManualMysqlSafetyTest {
    @Test
    void exactEncodedUtcAndForceRequiredByRealGuardWithoutConnection() throws Exception {
        var old = System.getProperties();
        var configured = new Properties();
        configured.putAll(old);
        configured.putAll(approved());
        System.setProperties(configured);
        try {
            var target = new V12ManualMysqlSupport.Target(approval(configured));
            var ds = new BoundDataSource(target, Identity.RUNTIME, "synthetic-only");
            assertTrue(
                    target.url()
                            .contains(
                                    "connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true"));
            assertFalse(target.url().contains("serverTimezone"));
            var env = V12MysqlSupport.approvals(ds);
            assertEquals(target.url(), PortableDevelopmentGuard.configured(env).url());
            for (String url :
                    List.of(
                            target.url()
                                    .replace(
                                            "forceConnectionTimeZoneToSession=true",
                                            "forceConnectionTimeZoneToSession=false"),
                            target.url().replace("&forceConnectionTimeZoneToSession=true", ""),
                            target.url().replace("%2B00%3A00", "%2B07%3A00"),
                            target.url()
                                    .replace(V12ManualMysqlSupport.SCHEMA, "sporthub_dev_other"))) {
                env.setProperty("spring.datasource.url", url);
                assertThrows(
                        IllegalStateException.class,
                        () -> PortableDevelopmentGuard.configured(env));
            }
        } finally {
            System.setProperties(old);
        }
    }

    @TempDir Path dir;

    Properties approved() {
        var p = new Properties();
        p.setProperty(PREFIX + "consent", V12ManualMysqlSupport.CONSENT);
        p.setProperty(PREFIX + "schema", V12ManualMysqlSupport.SCHEMA);
        p.setProperty(PREFIX + "sha256", TournamentUnrankedSchemaVerifier.SHA);
        p.setProperty(PREFIX + "operation", "PREFLIGHT");
        p.setProperty(PREFIX + "port", "3306");
        p.setProperty(PREFIX + "server-uuid", "24841f12-98af-11f1-b17e-047c16aa0506");
        p.setProperty(PREFIX + "migrator-principal", "v12_manual_migrator@localhost");
        p.setProperty(PREFIX + "runtime-principal", "v12_manual_runtime@localhost");
        return p;
    }

    @Test
    void everyApprovalIsExplicitAndAllOperationsAreFinite() {
        var p = approved();
        assertEquals(Operation.PREFLIGHT, approval(p).operation());
        for (String key : p.stringPropertyNames()) {
            var missing = new Properties();
            missing.putAll(p);
            missing.remove(key);
            assertThrows(IllegalStateException.class, () -> approval(missing));
        }
        for (var op : Operation.values()) {
            p.setProperty(PREFIX + "operation", op.name());
            assertEquals(op, approval(p).operation());
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_rank_v11_acceptance",
                "sporthub_dev_hoang",
                "sporthub_dev_v12_disposable",
                "mysql",
                "sporthub_dev_v12_manual_sandbox_extra"
            })
    void otherSchemaCannotConnect(String value) {
        var p = approved();
        p.setProperty(PREFIX + "schema", value);
        assertThrows(IllegalStateException.class, () -> approval(p));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "url",
                "host",
                "username",
                "password",
                "reuse",
                "container-id",
                "server-port",
                "allow-all"
            })
    void noAlternateUrlOrCredentialFallback(String key) {
        var p = approved();
        p.setProperty(PREFIX + key, "synthetic");
        assertThrows(IllegalStateException.class, () -> approval(p));
    }

    @Test
    void wrongIdentityHashPortAndOperationReject() {
        for (var pair :
                List.of(
                        new String[] {"server-uuid", "unknown"},
                        new String[] {"port", "0"},
                        new String[] {"port", "65536"},
                        new String[] {"operation", "REPAIR"},
                        new String[] {"sha256", "0".repeat(64)},
                        new String[] {"migrator-principal", "root@localhost"},
                        new String[] {"runtime-principal", "owner@localhost"})) {
            var p = approved();
            p.setProperty(PREFIX + pair[0], pair[1]);
            assertThrows(IllegalStateException.class, () -> approval(p));
        }
    }

    String grant(String permissions, String scope, Identity id) {
        return "GRANT "
                + permissions
                + " ON "
                + scope
                + " TO `"
                + (id == Identity.MIGRATOR ? "v12_manual_migrator" : "v12_manual_runtime")
                + "`@`localhost`";
    }

    String scope() {
        return "`" + V12ManualMysqlSupport.SCHEMA.replace("_", "\\_") + "`.*";
    }

    String principal(Identity id) {
        return id == Identity.MIGRATOR
                ? "v12_manual_migrator@localhost"
                : "v12_manual_runtime@localhost";
    }

    List<String> grants(Identity id) {
        return List.of(
                grant("USAGE", "*.*", id),
                grant(
                        id == Identity.MIGRATOR
                                ? "ALL PRIVILEGES"
                                : "SELECT, INSERT, UPDATE, DELETE, SHOW VIEW, TRIGGER",
                        scope(),
                        id));
    }

    @Test
    void exactSandboxMigratorAndRuntimeOnly() {
        privileges(grants(Identity.MIGRATOR), Identity.MIGRATOR, principal(Identity.MIGRATOR));
        privileges(grants(Identity.RUNTIME), Identity.RUNTIME, principal(Identity.RUNTIME));
        assertThrows(
                IllegalStateException.class,
                () -> privileges(grants(Identity.MIGRATOR), Identity.ROOT, "root@localhost"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "*.*",
                "`sporthub_dev_rank_v11_acceptance`.*",
                "`sporthub_dev_hoang`.*",
                "`sporthub_dev_v12_manual_sandbox`.*",
                "`sporthub\\_dev\\_v12\\_manual\\_sandbox`.* WITH GRANT OPTION"
            })
    void globalOtherSchemaWildcardAndGrantOptionReject(String scope) {
        assertThrows(
                IllegalStateException.class,
                () ->
                        privileges(
                                List.of(grant("ALL PRIVILEGES", scope, Identity.MIGRATOR)),
                                Identity.MIGRATOR,
                                principal(Identity.MIGRATOR)));
    }

    @Test
    void rolesProxyWrongPrincipalMissingOrExtraRuntimeRightsReject() {
        for (String text :
                List.of(
                        "GRANT `role`@`%` TO `v12_manual_runtime`@`localhost`",
                        "GRANT PROXY ON 'other'@'%' TO `v12_manual_runtime`@`localhost`",
                        grant("ALL PRIVILEGES", scope(), Identity.RUNTIME),
                        grant("SELECT", scope(), Identity.RUNTIME),
                        grant(
                                "SELECT, INSERT, UPDATE, DELETE, SHOW VIEW, TRIGGER, ALTER",
                                scope(),
                                Identity.RUNTIME),
                        grant(
                                        "SELECT, INSERT, UPDATE, DELETE, SHOW VIEW, TRIGGER",
                                        scope(),
                                        Identity.RUNTIME)
                                + " WITH GRANT OPTION"))
            assertThrows(
                    IllegalStateException.class,
                    () -> privileges(List.of(text), Identity.RUNTIME, principal(Identity.RUNTIME)));
        assertThrows(
                IllegalStateException.class,
                () ->
                        privileges(
                                grants(Identity.RUNTIME),
                                Identity.RUNTIME,
                                "v12_manual_runtime@%"));
    }

    @Test
    void journalPreventsPartialDdlRetryAcrossInstancesAndChangedHistory() throws Exception {
        var sources = sources();
        var a = approval(approved());
        var j = new Journal(dir, a, sources);
        j.begin("install11");
        var restarted = new Journal(dir, a, sources);
        assertThrows(FileAlreadyExistsException.class, () -> restarted.begin("install11"));
        assertThrows(Exception.class, () -> restarted.requireDone("install11", "history"));
        j.complete("install11", "history");
        restarted.requireDone("install11", "history");
        assertThrows(
                IllegalStateException.class, () -> restarted.requireDone("install11", "changed"));
        j.begin("upgrade12");
        assertThrows(FileAlreadyExistsException.class, () -> restarted.begin("upgrade12"));
        assertThrows(Exception.class, () -> j.requireDone("upgrade12", "partial"));
    }

    @Test
    void journalBindsSourceAndPrincipalAndConcurrentClaimHasOneWinner() throws Exception {
        var a = approval(approved());
        var all = sources();
        var j = new Journal(dir, a, all);
        j.begin("install11");
        j.complete("install11", "history");
        var modified = new LinkedHashMap<>(all);
        modified.put("unexpected", new byte[] {1});
        assertThrows(
                IllegalStateException.class,
                () -> new Journal(dir, a, modified).requireDone("install11", "history"));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var work =
                    (java.util.concurrent.Callable<Boolean>)
                            () -> {
                                try {
                                    new Journal(dir, a, all).begin("accept24");
                                    return true;
                                } catch (FileAlreadyExistsException expected) {
                                    return false;
                                }
                            };
            var results = pool.invokeAll(List.of(work, work));
            assertNotEquals(results.get(0).get(), results.get(1).get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void bothTransportsInheritExactlyTheSameTwentyFourAssertions() {
        assertSame(V12MysqlCases.class, V12ManualMysqlAcceptanceTest.class.getSuperclass());
        assertSame(V12MysqlCases.class, V12MysqlAcceptanceTest.class.getSuperclass());
        int count = 0;
        for (var method : V12MysqlCases.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(Test.class)) count++;
            var values = method.getAnnotation(ValueSource.class);
            if (values != null) count += values.strings().length + values.booleans().length;
        }
        assertEquals(24, count);
        assertTrue(
                Arrays.stream(V12ManualMysqlAcceptanceTest.class.getDeclaredMethods())
                        .noneMatch(
                                m ->
                                        m.isAnnotationPresent(Test.class)
                                                || m.isAnnotationPresent(ParameterizedTest.class)));
    }

    @Test
    void runtimeSelectionStaysElevenAndExactCandidateRemainsOutsideScan() throws Exception {
        var all = sources();
        assertEquals(12, all.size());
        assertEquals(11, RuntimeMigrationSelection.sources().size());
        assertArrayEquals(
                all.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                Files.readAllBytes(
                        Path.of(
                                "src/main/resources/db/migration/"
                                        + TournamentUnrankedSchemaVerifier.SCRIPT)));
    }

    @Test
    void manualCloseWithoutTargetIsSafeAndErrorsRemainSanitized() throws Exception {
        var empty = new V12ManualMysqlAcceptanceTest();
        assertDoesNotThrow(empty::close);
        var suite = new V12ManualMysqlAcceptanceTest();
        suite.failed.set(true);
        suite.secrets.add("synthetic-private-value");
        suite.unit = mock(V12MysqlUnit.class);
        suite.runtime = mock(BoundDataSource.class);
        doThrow(
                        new IllegalStateException(
                                "password=synthetic-private-value jdbc:mysql://127.0.0.1:3307/private"))
                .when(suite.unit)
                .close();
        var failure = assertThrows(IllegalStateException.class, suite::close);
        assertFalse(failure.getMessage().contains("synthetic-private-value"));
        assertFalse(failure.getMessage().contains("jdbc:mysql"));
        assertNull(failure.getCause());
        assertTrue(suite.runtime.retired);
    }

    @Test
    void manualLiveEntrypointsRequireExplicitConsentAndHaveNoBootAnnotation() {
        for (Class<?> type :
                List.of(V12ManualMysqlAcceptanceTest.class, V12ManualMysqlOperationTest.class)) {
            var gate =
                    type.getAnnotation(
                            org.junit.jupiter.api.condition.EnabledIfSystemProperty.class);
            assertNotNull(gate);
            assertEquals(PREFIX + "consent", gate.named());
            assertEquals(V12ManualMysqlSupport.CONSENT, gate.matches());
            assertNull(
                    type.getAnnotation(org.springframework.boot.test.context.SpringBootTest.class));
        }
        assertNull(System.getProperty(PREFIX + "consent"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "VALID",
                "UUID",
                "SCHEMA",
                "PRINCIPAL",
                "PORT",
                "UTC",
                "ROLE",
                "GLOBAL_GRANT",
                "URL"
            })
    void everyConnectionChecksRealBoundaryBeforeReturning(String mode) throws Exception {
        var old = System.getProperties();
        var configured = new Properties();
        configured.putAll(old);
        configured.putAll(approved());
        System.setProperties(configured);
        try {
            var target = new V12ManualMysqlSupport.Target(approval(configured));
            var ds = new BoundDataSource(target, Identity.RUNTIME, "synthetic-only");
            var delegate = mock(DriverManagerDataSource.class);
            when(delegate.getPassword()).thenReturn("synthetic-only");
            var c = mock(Connection.class);
            when(delegate.getConnection()).thenReturn(c);
            ReflectionTestUtils.setField(ds, "delegate", delegate);
            var identity = mock(ResultSet.class);
            when(identity.next()).thenReturn(true);
            when(identity.getString(1))
                    .thenReturn(
                            mode.equals("SCHEMA")
                                    ? "sporthub_dev_hoang"
                                    : V12ManualMysqlSupport.SCHEMA);
            when(c.getCatalog()).thenReturn(V12ManualMysqlSupport.SCHEMA);
            when(identity.getString(2))
                    .thenReturn(
                            mode.equals("UUID")
                                    ? "22222222-2222-2222-2222-222222222222"
                                    : target.uuid());
            when(identity.getString(3)).thenReturn("8.0.46");
            when(identity.getInt(4)).thenReturn(mode.equals("PORT") ? 3307 : 3306);
            when(identity.getString(5))
                    .thenReturn(
                            mode.equals("PRINCIPAL")
                                    ? "root@localhost"
                                    : target.approved.runtimePrincipal());
            when(identity.getString(6)).thenReturn(mode.equals("UTC") ? "SYSTEM" : "+00:00");
            when(identity.getInt(7)).thenReturn(1);
            when(identity.getInt(8)).thenReturn(1);
            when(identity.getString(9)).thenReturn("STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
            when(identity.getLong(10)).thenReturn(42L);
            var roles = mock(ResultSet.class);
            when(roles.next()).thenReturn(true);
            when(roles.getString(1)).thenReturn(mode.equals("ROLE") ? "`role`@`%`" : "NONE");
            when(roles.getString(2)).thenReturn("");
            var grantRows = mock(ResultSet.class);
            when(grantRows.next()).thenReturn(true, false);
            when(grantRows.getString(1))
                    .thenReturn(
                            mode.equals("GLOBAL_GRANT")
                                    ? grant("SELECT", "*.*", Identity.RUNTIME)
                                    : grants(Identity.RUNTIME).get(1));
            var first = mock(Statement.class);
            var second = mock(Statement.class);
            var third = mock(Statement.class);
            when(c.createStatement()).thenReturn(first, second, third);
            when(first.executeQuery(anyString())).thenReturn(identity);
            when(second.executeQuery(anyString())).thenReturn(roles);
            when(third.executeQuery(anyString())).thenReturn(grantRows);
            var metadata = mock(DatabaseMetaData.class);
            when(c.getMetaData()).thenReturn(metadata);
            when(metadata.getURL())
                    .thenReturn(
                            mode.equals("URL")
                                    ? "jdbc:mysql://127.0.0.1:3307/other"
                                    : target.url());
            if (mode.equals("VALID")) {
                assertSame(c, ds.getConnection());
                verify(c, never()).close();
                assertTrue(ds.sessions.values().stream().anyMatch(ids -> ids.contains(42L)));
            } else {
                assertThrows(IllegalStateException.class, ds::getConnection);
                verify(c).close();
            }
            assertThrows(
                    SQLFeatureNotSupportedException.class,
                    () -> ds.getConnection("other", "synthetic"));
            var env = V12MysqlSupport.approvals(ds);
            assertEquals("synthetic-only", env.getProperty("spring.datasource.password"));
            assertEquals(
                    target.url(),
                    com.sporthub.config.PortableDevelopmentGuard.configured(env).url());
        } finally {
            System.setProperties(old);
        }
    }
}
