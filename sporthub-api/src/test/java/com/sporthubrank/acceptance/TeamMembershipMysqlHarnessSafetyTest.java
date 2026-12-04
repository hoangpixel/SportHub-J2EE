package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TeamMembershipMysqlAcceptanceSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.lang.reflect.Modifier;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;

@Isolated("Restores only the dedicated membership consent property")
class TeamMembershipMysqlHarnessSafetyTest {
    @TempDir Path directory;
    String previous;

    @BeforeEach
    void capture() {
        previous = System.getProperty(PROPERTY);
        System.clearProperty(PROPERTY);
    }

    @AfterEach
    void restore() {
        if (previous == null) System.clearProperty(PROPERTY);
        else System.setProperty(PROPERTY, previous);
    }

    void allow() {
        System.setProperty(PROPERTY, CONSENT);
    }

    MySQLContainer<?> container() {
        MySQLContainer<?> mock = mock(MySQLContainer.class);
        when(mock.isRunning()).thenReturn(true);
        when(mock.getDockerImageName()).thenReturn(IMAGE);
        when(mock.getDatabaseName()).thenReturn(DATABASE);
        when(mock.getHost()).thenReturn("localhost");
        when(mock.getMappedPort(3306)).thenReturn(49192);
        when(mock.getJdbcUrl()).thenReturn("jdbc:mysql://localhost:49192/" + DATABASE);
        return mock;
    }

    @Test
    void defaultOffAndWrongConsentCannotReachContainerFactory() {
        for (String value :
                new String[] {
                    null,
                    "",
                    "true",
                    " " + CONSENT,
                    CONSENT + " ",
                    CONSENT.toLowerCase(),
                    RankMysqlAcceptanceSupport.CONSENT
                }) {
            if (value == null) System.clearProperty(PROPERTY);
            else System.setProperty(PROPERTY, value);
            var started = new AtomicBoolean();
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            afterConsent(
                                    () -> {
                                        started.set(true);
                                        return "forbidden";
                                    }));
            assertFalse(started.get());
        }
    }

    @Test
    void exactConsentUsesSeparatePropertyAndNoStaticContainerLifecycle() {
        allow();
        assertEquals("approved", afterConsent(() -> "approved"));
        assertNotEquals(PROPERTY, RankMysqlAcceptanceSupport.PROPERTY);
        assertNotEquals(CONSENT, RankMysqlAcceptanceSupport.CONSENT);
        var condition =
                TeamMembershipMysqlAcceptanceTest.class.getAnnotation(
                        EnabledIfSystemProperty.class);
        assertEquals(PROPERTY, condition.named());
        assertEquals(CONSENT, condition.matches());
        for (var field : TeamMembershipMysqlAcceptanceTest.class.getDeclaredFields())
            if (MySQLContainer.class.isAssignableFrom(field.getType()))
                assertFalse(Modifier.isStatic(field.getModifiers()));
    }

    @Test
    void actualPinnedV10V11ParseFullyAndResolveExactlyElevenWithoutJdbc() throws Exception {
        var input = sources();
        assertEquals(names(), input.stream().map(Source::name).toList());
        assertEquals(10, input.get(9).statements().size());
        assertEquals(19, input.get(10).statements().size());
        for (String name : List.of(V10, V11))
            assertNull(getClass().getResource("/db/migration/" + name));
        assertEquals(9, RankMysqlAcceptanceSupport.sources().size());
    }

    @Test
    void tamperedV10AndV11AreRejectedByRawBytePins() throws Exception {
        var approved = sources();
        for (int index : List.of(9, 10)) {
            var changed = new ArrayList<>(approved);
            var old = changed.get(index);
            byte[] bytes = Arrays.copyOf(old.bytes(), old.bytes().length + 1);
            bytes[bytes.length - 1] = ' ';
            changed.set(index, new Source(old.name(), bytes, old.statements()));
            assertThrows(AssertionError.class, () -> inventory(changed));
        }
    }

    @Test
    void missingReorderedDuplicatedAndUnexpectedMigrationsAreRejected() throws Exception {
        var approved = sources();
        var missing = new ArrayList<>(approved);
        missing.removeLast();
        assertThrows(AssertionError.class, () -> inventory(missing));
        var reordered = new ArrayList<>(approved);
        Collections.swap(reordered, 9, 10);
        assertThrows(AssertionError.class, () -> inventory(reordered));
        var duplicate = new ArrayList<>(approved);
        duplicate.add(approved.getLast());
        assertThrows(AssertionError.class, () -> inventory(duplicate));
        var extra = new ArrayList<>(approved);
        extra.set(10, new Source("V12__unexpected.sql", new byte[0], List.of()));
        assertThrows(AssertionError.class, () -> inventory(extra));
    }

    @Test
    void stagedInventoryMustBeExactAndByteIdentical() throws Exception {
        var approved = sources();
        for (Source source : approved)
            Files.write(directory.resolve(source.name()), source.bytes());
        staged(directory, approved);
        Files.writeString(directory.resolve("V12__unexpected.sql"), "SELECT 1;");
        assertThrows(AssertionError.class, () -> staged(directory, approved));
    }

    @Test
    void datasourceFactoryRejectsAbsentAndOldConsentWithoutContainerAccess() {
        var container = container();
        clearInvocations(container);
        assertThrows(IllegalStateException.class, () -> datasource(container, MIGRATION, "unused"));
        System.setProperty(PROPERTY, RankMysqlAcceptanceSupport.CONSENT);
        assertThrows(IllegalStateException.class, () -> datasource(container, MIGRATION, "unused"));
        verifyNoInteractions(container);
    }

    @Test
    void arbitraryAndPlainDriverManagerDatasourcesCannotReachFlyway() {
        allow();
        DataSource arbitrary = mock(DataSource.class);
        assertThrows(IllegalStateException.class, () -> provenance(arbitrary));
        verifyNoInteractions(arbitrary);
        assertThrows(
                IllegalStateException.class,
                () ->
                        provenance(
                                new DriverManagerDataSource(
                                        "jdbc:mysql://localhost:3306/forbidden")));
        assertThrows(
                IllegalStateException.class, () -> flyway(arbitrary, "11", directory, List.of()));
    }

    @Test
    void stoppedWrongImageAndWrongDatabaseContainersAreRejected() {
        allow();
        var stopped = container();
        when(stopped.isRunning()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> datasource(stopped, MIGRATION, "unused"));
        var wrongImage = container();
        when(wrongImage.getDockerImageName()).thenReturn("mysql:latest");
        assertThrows(
                IllegalStateException.class, () -> datasource(wrongImage, MIGRATION, "unused"));
        var wrongDb = container();
        when(wrongDb.getDatabaseName()).thenReturn("other");
        assertThrows(IllegalStateException.class, () -> datasource(wrongDb, MIGRATION, "unused"));
    }

    @Test
    void hostPortAndJdbcEndpointMustMatchBoundContainer() {
        allow();
        for (String url :
                List.of(
                        "jdbc:mysql://localhost:3306/" + DATABASE,
                        "jdbc:mysql://elsewhere:49192/" + DATABASE,
                        "jdbc:mysql://localhost:49192/other",
                        "jdbc:mysql://user@localhost:49192/" + DATABASE)) {
            var invalid = container();
            when(invalid.getJdbcUrl()).thenReturn(url);
            assertThrows(
                    IllegalStateException.class, () -> datasource(invalid, MIGRATION, "unused"));
        }
        var port3306 = container();
        when(port3306.getMappedPort(3306)).thenReturn(3306);
        assertThrows(IllegalStateException.class, () -> datasource(port3306, MIGRATION, "unused"));
    }

    @Test
    void boundDatasourcePassesWithoutConnectionAndRejectsLaterUrlDriftOrRevocation() {
        allow();
        var container = container();
        var ds = datasource(container, MIGRATION, "unused");
        assertDoesNotThrow(() -> provenance(ds));
        when(container.getJdbcUrl()).thenReturn("jdbc:mysql://localhost:49193/" + DATABASE);
        assertThrows(IllegalStateException.class, () -> provenance(ds));
        when(container.getJdbcUrl()).thenReturn("jdbc:mysql://localhost:49192/" + DATABASE);
        System.clearProperty(PROPERTY);
        assertThrows(IllegalStateException.class, () -> provenance(ds));
    }

    @Test
    void flywayConfigurationIsFilesystemTestOnlyAndRetainsEverySafetySwitch() throws Exception {
        var approved = sources();
        for (Source source : approved)
            Files.write(directory.resolve(source.name()), source.bytes());
        allow();
        var ds = datasource(container(), MIGRATION, "unused");
        var config = flyway(ds, "11", directory, approved).getConfiguration();
        assertTrue(config.isCleanDisabled());
        assertFalse(config.isCreateSchemas());
        assertFalse(config.isBaselineOnMigrate());
        assertTrue(config.isValidateOnMigrate());
        assertFalse(config.isOutOfOrder());
        assertFalse(config.isPlaceholderReplacement());
        assertTrue(config.isSkipDefaultCallbacks());
        assertEquals("11", config.getTarget().toString());
        assertEquals(1, config.getLocations().length);
        assertTrue(config.getLocations()[0].getDescriptor().startsWith("filesystem:"));
    }

    @Test
    void rootFixtureAndRuntimeCannotBeUsedAsFlywayMigrationIdentity() {
        allow();
        for (Identity identity : List.of(Identity.BOOTSTRAP, Identity.SETUP, Identity.WRITER)) {
            var ds = datasource(container(), identity.user, "unused");
            var rejected =
                    assertThrows(
                            IllegalStateException.class,
                            () -> flyway(ds, "11", directory, List.of()));
            assertEquals("Incorrect test datasource identity", rejected.getMessage());
        }
        var migrator = datasource(container(), MIGRATION, "unused");
        assertDoesNotThrow(() -> requireIdentity(migrator, Identity.MIGRATOR));
        assertThrows(IllegalStateException.class, () -> requireIdentity(migrator, Identity.WRITER));
        assertThrows(
                IllegalStateException.class,
                () -> requireIdentity(datasource(container(), "root", "unused"), Identity.WRITER));
        assertThrows(
                IllegalStateException.class,
                () -> datasource(container(), "application_user", "unused"));
    }

    @Test
    void bootstrapAndMigrationCannotCreateJpaUnitAndRetiredHandlesCannotConnect() {
        allow();
        for (Identity identity : List.of(Identity.BOOTSTRAP, Identity.MIGRATOR)) {
            var ds = datasource(container(), identity.user, "unused");
            var rejected = assertThrows(IllegalStateException.class, () -> new Unit(ds));
            assertEquals("Fixture/runtime JPA identity required", rejected.getMessage());
            retire(ds);
            assertEquals(
                    "Privileged test datasource retired",
                    assertThrows(IllegalStateException.class, ds::getConnection).getMessage());
            assertThrows(IllegalStateException.class, () -> provenance(ds));
        }
    }

    @Test
    void onlyBootstrapCanProvisionAccountsAndGrantsWithoutCredentialFallback() {
        allow();
        for (Identity identity : List.of(Identity.MIGRATOR, Identity.SETUP, Identity.WRITER)) {
            var ds = datasource(container(), identity.user, "unused");
            assertThrows(IllegalStateException.class, () -> bootstrapAccounts(ds, Map.of()));
            assertThrows(IllegalStateException.class, () -> finishProvisioning(ds));
        }
    }

    @Test
    void migrationAndScenarioGrantPlansHaveOnlyExplicitlyScopedPrivileges() {
        assertEquals("`membership\\_acceptance`.*", databaseScope());
        assertEquals(3, migrationGrants().size());
        assertTrue(
                migrationGrants()
                        .getFirst()
                        .contains(" ON " + databaseScope() + " TO '" + MIGRATION + "'@'%'"));
        assertEquals(
                "GRANT CREATE,UPDATE ON `membership_acceptance`.`court_schedules` TO 'membership_migration'@'%'",
                migrationGrants().get(1));
        assertEquals(
                Set.of(
                        "CREATE",
                        "ALTER",
                        "INSERT",
                        "REFERENCES",
                        "TRIGGER",
                        "CREATE ROUTINE",
                        "ALTER ROUTINE",
                        "EXECUTE",
                        "SELECT"),
                MIGRATION_PRIVILEGES);
        for (String grant : migrationGrants())
            for (String forbidden :
                    List.of(
                            "ALL PRIVILEGES",
                            "SUPER",
                            "FILE",
                            "DROP",
                            "DELETE",
                            "LOCK TABLES",
                            "GRANT OPTION",
                            " ON *.*")) assertFalse(grant.contains(forbidden));
        for (String grant : scenarioGrants()) {
            assertTrue(
                    grant.contains(" ON " + databaseScope())
                            || grant.contains(" ON `" + DATABASE + "`.")
                            || grant.startsWith("GRANT SELECT ON `performance_schema`."));
            for (String forbidden :
                    List.of(
                            "CREATE",
                            "ALTER",
                            "DROP",
                            "TRIGGER",
                            "SUPER",
                            "FILE",
                            "PROCESS",
                            "GRANT OPTION",
                            " ON *.*")) assertFalse(grant.contains(forbidden));
        }
        var runtime =
                scenarioGrants().stream()
                        .filter(grant -> grant.endsWith(" TO " + account(Identity.WRITER)))
                        .toList();
        assertEquals(3, runtime.size());
        assertTrue(runtime.stream().noneMatch(grant -> grant.contains("DELETE")));
        assertEquals(
                List.of(
                        "GRANT INSERT ON `membership_acceptance`.`team_membership_audits` TO 'membership_runtime'@'%'"),
                runtime.stream()
                        .filter(grant -> grant.contains("team_membership_audits"))
                        .toList());
    }

    @Test
    void historyLockingReadGrantIsPrecreationSafeAndExclusiveToMigrator() {
        assertEquals(
                "GRANT CREATE,UPDATE ON `membership_acceptance`.`flyway_schema_history` TO 'membership_migration'@'%'",
                migrationGrants().get(2));
        assertFalse(MIGRATION_PRIVILEGES.contains("UPDATE"));
        for (String grant : migrationGrants()) {
            assertTrue(grant.endsWith(" TO " + account(Identity.MIGRATOR)));
            if (grant.contains("UPDATE"))
                assertTrue(
                        grant.equals(migrationGrants().get(1))
                                || grant.equals(migrationGrants().get(2)));
            else assertTrue(grant.contains(" ON " + databaseScope()));
        }
        for (String grant : scenarioGrants()) {
            assertFalse(grant.contains("flyway_schema_history"));
            assertFalse(grant.endsWith(" TO " + account(Identity.MIGRATOR)));
        }
    }

    @Test
    void bootstrapEmitsGrantsBeforeFlywayWithoutPrecreatingHistoryOfflineOnly() throws Exception {
        allow();
        var bootstrap = datasource(container(), "root", "unused");
        var statements = new ArrayList<String>();

        try (var intercepted =
                mockStatic(
                        TeamMembershipMysqlAcceptanceSupport.class,
                        invocation -> {
                            String method = invocation.getMethod().getName();
                            if (method.equals("sql")) {
                                statements.add(invocation.getArgument(1, String.class));
                                return 0;
                            }
                            if (method.equals("rows")) {
                                assertEquals("SELECT DATABASE()", invocation.getArgument(1));
                                return List.of(List.of(DATABASE));
                            }
                            if (method.equals("number")) {
                                assertEquals("SELECT @@partial_revokes", invocation.getArgument(1));
                                return 0L;
                            }
                            return invocation.callRealMethod();
                        })) {
            bootstrapAccounts(
                    bootstrap,
                    Map.of(
                            Identity.MIGRATOR,
                            "0".repeat(32),
                            Identity.SETUP,
                            "1".repeat(32),
                            Identity.WRITER,
                            "2".repeat(32)));
        }
        assertEquals(6, statements.size());
        assertTrue(
                statements.subList(0, 3).stream().allMatch(sql -> sql.startsWith("CREATE USER ")));
        assertEquals(migrationGrants(), statements.subList(3, 6));
        assertTrue(statements.stream().noneMatch(sql -> sql.contains("CREATE TABLE")));

        String source =
                Files.readString(
                        Path.of(
                                System.getProperty("basedir", "."),
                                "src/test/java/com/sporthubrank/acceptance/TeamMembershipMysqlAcceptanceTest.java"));
        int provision = source.indexOf("bootstrapAccounts(bootstrap, passwords);");
        int verify = source.indexOf("migrationPrivileges(migration);");
        int initializeFlyway =
                source.indexOf("var flyway = flyway(migration, target, staged, approved);");
        assertTrue(provision >= 0 && verify > provision && initializeFlyway > verify);
    }
}
