package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TournamentCurrentMysqlHarnessSafetyTest {
    static SortedMap<String, byte[]> sources;

    static String sha(byte[] data) throws Exception {
        return HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
    }

    @BeforeAll
    static void read() throws Exception {
        sources = sources();
    }

    @Test
    void currentReplacementAliasesPinsAndRuntimePrefixAreExact() throws Exception {
        assertEquals(9, sourceInventory(sources).size());
        assertTrue(sources.containsKey(SeasonRegistrationCandidate.V8));
        assertTrue(sources.containsKey(SeasonRegistrationCandidate.V9));
        assertEquals(
                "b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2",
                sha(sources.get(SeasonRegistrationCandidate.V8)));
        assertEquals(
                "aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051",
                sha(sources.get(SeasonRegistrationCandidate.V9)));
        for (String name :
                List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9)) {
            String text = new String(sources.get(name), StandardCharsets.UTF_8);
            assertFalse(text.contains("\r"));
            assertFalse(text.startsWith("\uFEFF"));
            assertTrue(text.endsWith("\n"));
        }
        assertEquals(7, SeasonCompatibilityCandidate.baseline().size());
    }

    static org.springframework.core.io.Resource resource(String name, byte[] bytes) {
        return new org.springframework.core.io.ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return name;
            }
        };
    }

    static List<org.springframework.core.io.Resource> runtimeResources() {
        return new ArrayList<>(
                RuntimeMigrationSelection.repositorySources().entrySet().stream()
                        .map(e -> resource(e.getKey(), e.getValue()))
                        .toList());
    }

    @Test
    void realResourceScannerAuthenticatesElevenButStagesExactlyNine() throws Exception {
        var resources = runtimeResources();
        resources.add(
                resource(".gitattributes", "*.sql text eol=lf".getBytes(StandardCharsets.UTF_8)));
        var runtime =
                runtimeSources(resources.toArray(org.springframework.core.io.Resource[]::new));
        assertEquals(11, runtime.size());
        var staged =
                acceptanceSources(
                        runtime,
                        sources.get(SeasonRegistrationCandidate.V8),
                        sources.get(SeasonRegistrationCandidate.V9));
        assertEquals(sources.keySet(), staged.keySet());
        for (String name : sources.keySet()) assertArrayEquals(sources.get(name), staged.get(name));
        assertFalse(staged.containsKey(TournamentStartSchemaVerifier.SCRIPT));
        assertFalse(staged.containsKey(TournamentResultSchemaVerifier.SCRIPT));
        assertEquals(
                9,
                TournamentCurrentMysqlMetadata.model(staged, 9).tables().size()
                        - TournamentCurrentMysqlMetadata.model(staged, 8).tables().size());
        assertThrows(IllegalStateException.class, () -> historyStage(staged, facts(), 10));
        assertThrows(IllegalStateException.class, () -> historyStage(staged, facts(), 11));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "README.md",
                ".DS_Store",
                ".gitattributes.bak",
                "nested/.gitattributes",
                "V12__unknown.sql",
                "V8__other.sql"
            })
    void unexpectedResourceOrSqlIsNeverIgnored(String name) {
        var values = runtimeResources();
        values.add(resource(name, new byte[0]));
        assertThrows(
                IllegalStateException.class,
                () -> runtimeSources(values.toArray(org.springframework.core.io.Resource[]::new)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "MISSING",
                "DUPLICATE",
                "DUPLICATE_ATTRIBUTES",
                "DRIFT_V8",
                "DRIFT_V9",
                "DRIFT_V10",
                "DRIFT_V11"
            })
    void completeRepositoryAuthenticationRejectsInventoryAndHashDrift(String mode) {
        var values = runtimeResources();
        if (mode.equals("MISSING")) values.removeLast();
        else if (mode.equals("DUPLICATE")) values.add(values.getFirst());
        else if (mode.equals("DUPLICATE_ATTRIBUTES")) {
            values.add(resource(".gitattributes", new byte[0]));
            values.add(resource(".gitattributes", new byte[0]));
        } else {
            String version = mode.substring("DRIFT_V".length());
            int index =
                    java.util.stream.IntStream.range(0, values.size())
                            .filter(
                                    i ->
                                            values.get(i)
                                                    .getFilename()
                                                    .startsWith("V" + version + "__"))
                            .findFirst()
                            .orElseThrow();
            values.set(
                    index,
                    resource(
                            values.get(index).getFilename(),
                            "-- altered".getBytes(StandardCharsets.UTF_8)));
        }
        assertThrows(
                IllegalStateException.class,
                () -> runtimeSources(values.toArray(org.springframework.core.io.Resource[]::new)));
    }

    @Test
    void historicalCompositionCannotSubstituteOrDuplicatePromotedVersions() {
        var runtime = RuntimeMigrationSelection.sources();
        var eight = sources.get(SeasonRegistrationCandidate.V8);
        var nine = sources.get(SeasonRegistrationCandidate.V9);
        assertThrows(IllegalStateException.class, () -> acceptanceSources(runtime, nine, eight));
        assertThrows(
                IllegalStateException.class, () -> acceptanceSources(runtime, eight, new byte[0]));
        assertThrows(IllegalStateException.class, () -> sourceInventory(runtime));
        var invalid = new LinkedHashMap<>(runtime);
        invalid.remove(TournamentStartSchemaVerifier.SCRIPT);
        assertThrows(IllegalStateException.class, () -> acceptanceSources(invalid, eight, nine));
    }

    @Test
    void disabledConsentCannotConstructContainerOrInvokeSupplier() {
        String before = System.getProperty(PROPERTY);
        try {
            System.setProperty(PROPERTY, "DISABLED");
            AtomicBoolean called = new AtomicBoolean();
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            afterConsent(
                                    () -> {
                                        called.set(true);
                                        return null;
                                    }));
            assertFalse(called.get());
            assertThrows(IllegalStateException.class, TournamentCurrentMysqlSupport::container);
        } finally {
            if (before == null) System.clearProperty(PROPERTY);
            else System.setProperty(PROPERTY, before);
        }
    }

    @Test
    void oldConsentCannotRunReplacementWorkflow() {
        String before = System.getProperty(PROPERTY);
        try {
            System.setProperty(PROPERTY, "APPLY_CURRENT_V1_V9_IN_EPHEMERAL_MYSQL");
            assertThrows(IllegalStateException.class, TournamentCurrentMysqlSupport::container);
        } finally {
            if (before == null) System.clearProperty(PROPERTY);
            else System.setProperty(PROPERTY, before);
        }
    }

    @Test
    void executionClassIsGatedBeforeSetupAndHasNoStaticContainer() {
        var condition =
                TournamentCurrentMysqlAcceptanceTest.class.getAnnotation(
                        EnabledIfSystemProperty.class);
        assertNotNull(condition);
        assertEquals(PROPERTY, condition.named());
        assertEquals(CONSENT, condition.matches());
        assertTrue(
                Arrays.stream(TournamentCurrentMysqlAcceptanceTest.class.getDeclaredFields())
                        .noneMatch(
                                f ->
                                        java.lang.reflect.Modifier.isStatic(f.getModifiers())
                                                && f.getType()
                                                        .getName()
                                                        .contains("MySQLContainer")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "localhost:3306",
                "127.0.0.1:3306",
                "remote:45000",
                "localhost:0",
                "localhost:65536"
            })
    void wrongEndpointRejected(String value) {
        var p = value.split(":");
        assertThrows(
                IllegalStateException.class,
                () -> endpoint(p[0], Integer.parseInt(p[1]), SCHEMA, true, "a".repeat(64)));
    }

    @Test
    void noApplicationSchemaOrFakeContainerAllowed() {
        endpoint("localhost", 45123, SCHEMA, true, "a".repeat(64));
        for (String s :
                List.of(
                        "sporthub_dev_hoang",
                        "sporthub_demo_acceptance_2026",
                        "sporthub",
                        SCHEMA + "_other"))
            assertThrows(
                    IllegalStateException.class,
                    () -> endpoint("localhost", 45123, s, true, "a".repeat(64)));
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("localhost", 45123, SCHEMA, false, "a".repeat(64)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MISSING", "OLD_V8", "OLD_V9", "BYTES", "CRLF", "UNKNOWN"})
    void staleSourceOrDriftRejected(String mode) {
        var values = new TreeMap<>(sources);
        if (mode.equals("MISSING")) values.remove(SeasonRegistrationCandidate.V8);
        else if (mode.equals("UNKNOWN")) values.put("V10__unknown.sql", new byte[0]);
        else if (mode.startsWith("OLD_")) {
            String key =
                    mode.endsWith("8")
                            ? SeasonRegistrationCandidate.V8
                            : SeasonRegistrationCandidate.V9;
            values.put(key, mode.getBytes(StandardCharsets.UTF_8));
        } else {
            String key = SeasonRegistrationCandidate.V9;
            String text = new String(values.get(key), StandardCharsets.UTF_8);
            values.put(
                    key,
                    (mode.equals("CRLF") ? text.replace("\n", "\r\n") : text + "-- drift\n")
                            .getBytes(StandardCharsets.UTF_8));
        }
        assertThrows(IllegalStateException.class, () -> sourceInventory(values));
    }

    @Test
    void stagesSevenEightNineAreIndependentAndPrefixPreserved() {
        var facts = facts();
        for (int n : List.of(7, 8, 9))
            assertEquals(n, historyStage(sources, facts.subList(0, n), n));
        assertThrows(
                IllegalStateException.class, () -> historyStage(sources, facts.subList(0, 8), 9));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonRegistrationCandidate.history(sources, facts.subList(0, 8)));
        var bad = new ArrayList<>(facts);
        Collections.swap(bad, 7, 8);
        var reordered = bad;
        assertThrows(IllegalStateException.class, () -> historyStage(sources, reordered, 9));
        var row = facts.getLast();
        bad = new ArrayList<>(facts);
        bad.set(
                8,
                new SeasonRegistrationCandidate.Applied(
                        9, "9", row.script(), row.checksum() + 1, true, "SQL"));
        var drift = bad;
        assertThrows(IllegalStateException.class, () -> historyStage(sources, drift, 9));
    }

    static List<SeasonRegistrationCandidate.Applied> facts() {
        var result = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : sources.entrySet()) {
            i++;
            result.add(
                    new SeasonRegistrationCandidate.Applied(
                            i,
                            "" + i,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        return result;
    }

    @Test
    void independentModelUsesAllTablesAndCurrentTriggerInventory() {
        var a = TournamentCurrentMysqlMetadata.model(sources, 7);
        var b = TournamentCurrentMysqlMetadata.model(sources, 8);
        var c = TournamentCurrentMysqlMetadata.model(sources, 9);
        assertEquals(a.tables().size() + 4, b.tables().size());
        assertEquals(b.tables().size() + 9, c.tables().size());
        assertEquals(b.triggers().size() + 29, c.triggers().size());
        assertEquals(
                c.triggers().size(),
                c.triggers().stream()
                        .map(TournamentCurrentMysqlMetadata.Trigger::name)
                        .distinct()
                        .count());
        assertEquals(11, c.tables().get("tournament_official_entries").columns.size());
        assertTrue(
                c.tables()
                        .get("tournament_materialization_receipts")
                        .fks
                        .containsKey("fk_v2_materialization_mapping"));
        assertEquals(
                3,
                c.tables()
                        .get("tournament_official_entries")
                        .fks
                        .get("fk_v2_official_entry")
                        .columns()
                        .size());
    }

    @Test
    void metadataFixturesPassAtEveryStage() {
        for (int n : List.of(7, 8, 9)) {
            var model = TournamentCurrentMysqlMetadata.model(sources, n);
            var data = metadata(model);
            TournamentCurrentMysqlMetadata.verify(sql -> result(data, sql), model);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "TABLE",
                "EXTRA_TABLE",
                "COLUMN",
                "SIGNED",
                "DEFAULT",
                "NULL",
                "COLUMN_ORDER",
                "INDEX",
                "EXTRA_INDEX",
                "FK",
                "CHECK",
                "TRIGGER",
                "EXTRA_TRIGGER",
                "ORDER",
                "DEFINER",
                "VIEW",
                "GENERATED"
            })
    void independentComparatorRejectsDrift(String mode) {
        var model = TournamentCurrentMysqlMetadata.model(sources);
        var data = metadata(model);
        switch (mode) {
            case "TABLE" -> data.get("TABLES").removeFirst();
            case "EXTRA_TABLE" -> data.get("TABLES").add(row("TABLE_NAME", "unexpected"));
            case "COLUMN" -> data.get("COLUMNS").removeFirst();
            case "SIGNED" -> data.get("COLUMNS").getFirst().put("COLUMN_TYPE", "bigint unsigned");
            case "DEFAULT" -> data.get("COLUMNS").getFirst().put("COLUMN_DEFAULT", "999");
            case "NULL" -> data.get("COLUMNS").getFirst().put("IS_NULLABLE", "YES");
            case "COLUMN_ORDER" -> data.get("COLUMNS").getFirst().put("ORDINAL_POSITION", 999);
            case "INDEX" -> data.get("STATISTICS").getFirst().put("NON_UNIQUE", 1);
            case "EXTRA_INDEX" -> {
                var r = new HashMap<>(data.get("STATISTICS").getFirst());
                r.put("INDEX_NAME", "unknown_index");
                data.get("STATISTICS").add(r);
            }
            case "FK" ->
                    data.get("KEY_COLUMN_USAGE")
                            .getFirst()
                            .put("REFERENCED_TABLE_SCHEMA", "sporthub");
            case "CHECK" -> data.get("TABLE_CONSTRAINTS").getFirst().put("CHECK_CLAUSE", "1=1");
            case "TRIGGER" -> data.get("TRIGGERS").removeFirst();
            case "EXTRA_TRIGGER" ->
                    data.get("TRIGGERS").add(new HashMap<>(data.get("TRIGGERS").getFirst()));
            case "ORDER" -> data.get("TRIGGERS").getLast().put("ACTION_ORDER", 999);
            case "DEFINER" -> data.get("TRIGGERS").getFirst().put("DEFINER", "root@localhost");
            case "VIEW" -> data.get("VIEWS").getFirst().put("VIEW_DEFINITION", "SELECT 1");
            case "GENERATED" ->
                    data.get("COLUMNS").stream()
                            .filter(r -> "occupied_sport_id".equals(r.get("COLUMN_NAME")))
                            .findFirst()
                            .orElseThrow()
                            .put("GENERATION_EXPRESSION", "sport_id");
            default -> throw new AssertionError();
        }
        assertThrows(
                IllegalStateException.class,
                () -> TournamentCurrentMysqlMetadata.verify(sql -> result(data, sql), model));
    }

    @Test
    void mysqlDecimalDefaultFormattingPreservesExactNumericValue() {
        var c =
                new TournamentCurrentMysqlMetadata.Col(
                        "decimal(12,2)", false, "", "0", null, "", 1);
        assertEquals(
                TournamentCurrentMysqlMetadata.defaultValue(c, "0"),
                TournamentCurrentMysqlMetadata.defaultValue(c, "0.00"));
        assertNotEquals(
                TournamentCurrentMysqlMetadata.defaultValue(c, "0"),
                TournamentCurrentMysqlMetadata.defaultValue(c, "0.01"));
    }

    @Test
    void expressionParserRetainsGroupingCaseBetweenAndSignedCasts() {
        assertEquals(
                TournamentCurrentMysqlMetadata.expr("BINARY status='ACTIVE'"),
                TournamentCurrentMysqlMetadata.expr(
                        "cast(status as char charset binary)=_utf8mb4'ACTIVE'"));
        assertEquals(
                TournamentCurrentMysqlMetadata.expr("CAST(version AS SIGNED)+1"),
                TournamentCurrentMysqlMetadata.expr("cast(version as signed)+1"));
        assertNotEquals(
                TournamentCurrentMysqlMetadata.expr("a AND (b OR c)"),
                TournamentCurrentMysqlMetadata.expr("(a AND b) OR c"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentCurrentMysqlMetadata.expr("a; DROP TABLE users"));
    }

    @Test
    void grantsAreTableScopedAndMatchSettlementRemainsDenied() {
        for (Identity id : List.of(Identity.MIGRATOR, Identity.FIXTURE, Identity.RUNTIME)) {
            var grants = new ArrayList<String>();
            expectedGrants(id)
                    .forEach(
                            (scope, rights) ->
                                    grants.add(
                                            "GRANT "
                                                    + String.join(", ", rights)
                                                    + " ON "
                                                    + scope
                                                    + " TO '"
                                                    + user(id)
                                                    + "'@'%'"));
            grantFacts(id, grants);
            var bad = new ArrayList<>(grants);
            bad.add("GRANT ALL PRIVILEGES ON *.* TO '" + user(id) + "'@'%'");
            assertThrows(IllegalStateException.class, () -> grantFacts(id, bad));
        }
        var runtime = expectedGrants(Identity.RUNTIME);
        assertFalse(runtime.containsKey(SCHEMA + ".*"));
        assertEquals(Set.of("SELECT"), runtime.get(SCHEMA + ".user_sport_ranks"));
        assertEquals(Set.of("SELECT"), runtime.get(SCHEMA + ".matches"));
        assertEquals(Set.of("INSERT"), WRITES.get("tournament_official_entries"));
    }

    @Test
    void setupDiagnosticsRetainRootTypeAndSafeMessageWithoutRawThrowable() {
        var root =
                new IllegalStateException(
                        "Could not find a valid Docker environment. Please check configuration.");
        var diagnostic =
                setupFailure(
                        "DOCKER_TESTCONTAINERS_STARTUP",
                        new RuntimeException("Startup failed", root),
                        List.of());
        assertTrue(diagnostic.getMessage().contains("java.lang.RuntimeException"));
        assertTrue(diagnostic.getMessage().contains("java.lang.IllegalStateException"));
        assertTrue(diagnostic.getMessage().contains("Could not find a valid Docker environment"));
        assertNull(diagnostic.getCause());
    }

    @Test
    void setupDiagnosticsRedactSecretsEndpointsAndRenderedStack() {
        String secret = "synthetic-ephemeral-value";
        var root =
                new java.sql.SQLException(
                        "Connection refused jdbc:mysql://private-host:45123/private_db?password=url-secret "
                                + "DB_PASSWORD=env-secret token=token-secret Authorization: Bearer bearer-secret "
                                + "user='private-user' host=private-host port=45123 schema=private_db "
                                + "IDENTIFIED BY 'sql-secret' raw="
                                + secret
                                + " 'private-user'@'private-host'\nNext line",
                        "08001",
                        1045);
        var diagnostic =
                setupFailure(
                        "BOOTSTRAP_CONNECTION",
                        new RuntimeException("Startup failed", root),
                        List.of(secret));
        StringWriterCapture capture = new StringWriterCapture();
        diagnostic.printStackTrace(capture.writer);
        String rendered = capture.text.toString();
        for (String value :
                List.of(
                        secret,
                        "url-secret",
                        "env-secret",
                        "token-secret",
                        "bearer-secret",
                        "private-user",
                        "private-host",
                        "45123",
                        "private_db",
                        "sql-secret",
                        "jdbc:mysql")) assertFalse(rendered.contains(value), value);
        assertTrue(rendered.contains("java.sql.SQLException"));
        assertTrue(rendered.contains("SQLState=08001 vendorCode=1045"));
        assertTrue(rendered.contains("Connection refused"));
        assertTrue(rendered.contains("category=JDBC_CONNECTION"));
        assertNull(diagnostic.getCause());
    }

    @Test
    void diagnosticRedactsLocalPathAndBareHostPort() {
        String result =
                redactDiagnostic(
                        "Cannot connect private-host:45123 at C:\\Users\\private-user\\docker.sock",
                        List.of());
        assertTrue(result.contains("Cannot connect"));
        assertFalse(result.contains("45123"));
        assertFalse(result.contains("private-host"));
        assertFalse(result.contains("private-user"));
    }

    static final class StringWriterCapture {
        final java.io.StringWriter text = new java.io.StringWriter();
        final java.io.PrintWriter writer = new java.io.PrintWriter(text);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "DOCKER_TESTCONTAINERS_STARTUP",
                "TARGET_IDENTITY",
                "BOOTSTRAP_CONNECTION",
                "IDENTITY_PROVISIONING_AND_GRANTS",
                "FIXTURE_RUNTIME_GRANTS"
            })
    void setupDiagnosticsIdentifyTheActualSetupStage(String phase) {
        assertTrue(
                setupFailure(phase, new IllegalStateException("guard rejected"), List.of())
                        .getMessage()
                        .contains("phase=" + phase));
    }

    @Test
    void imageAcquisitionAndCleanupFailuresRemainSanitized() {
        var image =
                new org.testcontainers.containers.ContainerFetchException(
                        "Failed to get Docker image mysql:8.0.46",
                        new IllegalStateException("Registry unavailable token=registry-secret"));
        var diagnostic = setupFailure("DOCKER_TESTCONTAINERS_STARTUP", image, List.of());
        diagnostic.addSuppressed(
                setupFailure(
                        "TEARDOWN",
                        new IllegalStateException("password=cleanup-secret"),
                        List.of()));
        var capture = new StringWriterCapture();
        diagnostic.printStackTrace(capture.writer);
        String rendered = capture.text.toString();
        assertTrue(rendered.contains("category=IMAGE_ACQUISITION"));
        assertTrue(rendered.contains("ContainerFetchException"));
        assertTrue(rendered.contains("mysql:8.0.46"));
        assertTrue(rendered.contains("phase=TEARDOWN"));
        assertFalse(rendered.contains("registry-secret"));
        assertFalse(rendered.contains("cleanup-secret"));
    }

    static Map<String, Object> row(Object... pairs) {
        var r = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) r.put((String) pairs[i], pairs[i + 1]);
        return r;
    }

    static List<Map<String, Object>> result(
            Map<String, List<Map<String, Object>>> data, String sql) {
        return data.entrySet().stream()
                .filter(e -> sql.contains("information_schema." + e.getKey() + " "))
                .findFirst()
                .orElseThrow()
                .getValue();
    }

    static Map<String, List<Map<String, Object>>> metadata(
            TournamentCurrentMysqlMetadata.Model model) {
        var data = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String kind :
                List.of(
                        "TABLES",
                        "COLUMNS",
                        "STATISTICS",
                        "KEY_COLUMN_USAGE",
                        "TABLE_CONSTRAINTS",
                        "TRIGGERS",
                        "VIEWS")) data.put(kind, new ArrayList<>());
        data.get("TABLES")
                .add(row("TABLE_NAME", "flyway_schema_history", "TABLE_TYPE", "BASE TABLE"));
        model.views()
                .forEach(
                        (name, definition) -> {
                            data.get("TABLES").add(row("TABLE_NAME", name, "TABLE_TYPE", "VIEW"));
                            data.get("VIEWS")
                                    .add(
                                            row(
                                                    "TABLE_NAME",
                                                    name,
                                                    "VIEW_DEFINITION",
                                                    definition,
                                                    "SECURITY_TYPE",
                                                    "DEFINER",
                                                    "DEFINER",
                                                    "tc_tr_migrator@%"));
                        });
        for (var t : model.tables().values()) {
            data.get("TABLES")
                    .add(
                            row(
                                    "TABLE_NAME",
                                    t.name,
                                    "TABLE_TYPE",
                                    "BASE TABLE",
                                    "ENGINE",
                                    "InnoDB",
                                    "TABLE_COLLATION",
                                    "utf8mb4_0900_ai_ci"));
            t.columns.forEach(
                    (name, c) ->
                            data.get("COLUMNS")
                                    .add(
                                            row(
                                                    "TABLE_NAME",
                                                    t.name,
                                                    "COLUMN_NAME",
                                                    name,
                                                    "ORDINAL_POSITION",
                                                    c.ordinal(),
                                                    "COLUMN_TYPE",
                                                    c.type(),
                                                    "IS_NULLABLE",
                                                    c.nullable() ? "YES" : "NO",
                                                    "EXTRA",
                                                    c.extra(),
                                                    "COLUMN_DEFAULT",
                                                    c.defaultValue(),
                                                    "COLLATION_NAME",
                                                    c.collation(),
                                                    "GENERATION_EXPRESSION",
                                                    c.generated(),
                                                    "DATETIME_PRECISION",
                                                    6)));
            t.keys.values()
                    .forEach(
                            k -> {
                                for (int i = 0; i < k.columns().size(); i++)
                                    data.get("STATISTICS")
                                            .add(
                                                    row(
                                                            "TABLE_NAME",
                                                            t.name,
                                                            "INDEX_NAME",
                                                            k.name(),
                                                            "COLUMN_NAME",
                                                            k.columns().get(i),
                                                            "SEQ_IN_INDEX",
                                                            i + 1,
                                                            "NON_UNIQUE",
                                                            k.unique() ? 0 : 1,
                                                            "SUB_PART",
                                                            null,
                                                            "EXPRESSION",
                                                            null,
                                                            "INDEX_TYPE",
                                                            "BTREE",
                                                            "IS_VISIBLE",
                                                            "YES"));
                            });
            t.fks.values()
                    .forEach(
                            f -> {
                                for (int i = 0; i < f.columns().size(); i++)
                                    data.get("KEY_COLUMN_USAGE")
                                            .add(
                                                    row(
                                                            "TABLE_NAME",
                                                            t.name,
                                                            "CONSTRAINT_NAME",
                                                            f.name(),
                                                            "COLUMN_NAME",
                                                            f.columns().get(i),
                                                            "ORDINAL_POSITION",
                                                            i + 1,
                                                            "REFERENCED_TABLE_SCHEMA",
                                                            SCHEMA,
                                                            "REFERENCED_TABLE_NAME",
                                                            f.parent(),
                                                            "REFERENCED_COLUMN_NAME",
                                                            f.parentColumns().get(i),
                                                            "UPDATE_RULE",
                                                            f.update(),
                                                            "DELETE_RULE",
                                                            f.delete()));
                            });
            t.checks.forEach(
                    (name, clause) ->
                            data.get("TABLE_CONSTRAINTS")
                                    .add(
                                            row(
                                                    "TABLE_NAME",
                                                    t.name,
                                                    "CONSTRAINT_NAME",
                                                    name,
                                                    "ENFORCED",
                                                    "YES",
                                                    "CHECK_CLAUSE",
                                                    clause)));
        }
        for (var t : model.triggers())
            data.get("TRIGGERS")
                    .add(
                            row(
                                    "TRIGGER_NAME",
                                    t.name(),
                                    "EVENT_OBJECT_TABLE",
                                    t.table(),
                                    "EVENT_MANIPULATION",
                                    t.event(),
                                    "ACTION_TIMING",
                                    "BEFORE",
                                    "ACTION_ORDER",
                                    t.order(),
                                    "ACTION_STATEMENT",
                                    t.body(),
                                    "DEFINER",
                                    "tc_tr_migrator@%"));
        return data;
    }
}
