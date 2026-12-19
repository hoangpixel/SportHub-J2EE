package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class V12DiagnosticRuntimeTest {
    @Test
    void actualDiagnosticPreservesPhaseTypeSqlStateAndRedactsSecrets() {
        var sql =
                new java.sql.SQLException(
                        "password=synthetic-sensitive jdbc:mysql://127.0.0.1:3306/private token=synthetic-token",
                        "42000",
                        1227);
        var wrapped = new IllegalStateException("outer failure", sql);
        var safe =
                V12MysqlSupport.diagnostic(
                        "MANUAL_PREFLIGHT",
                        wrapped,
                        List.of("synthetic-sensitive", "synthetic-token"));
        assertTrue(safe.getMessage().contains("V12_MANUAL_PREFLIGHT"));
        assertTrue(safe.getMessage().contains("java.lang.IllegalStateException"));
        assertTrue(safe.getMessage().contains("java.sql.SQLException"));
        assertTrue(safe.getMessage().contains("42000"));
        assertFalse(safe.getMessage().contains("synthetic-sensitive"));
        assertFalse(safe.getMessage().contains("synthetic-token"));
        assertFalse(safe.getMessage().contains("jdbc:mysql"));
        assertNull(safe.getCause());
    }

    @Test
    void errorsAreDescribedNotSilentlySuppressed() {
        var error = new LinkageError("synthetic linkage failure");
        var safe = V12MysqlSupport.diagnostic("CLASS_LOADING", error, List.of());
        assertTrue(safe.getMessage().contains("java.lang.LinkageError"));
        assertTrue(safe.getMessage().contains("CLASS_LOADING"));
    }

    @Test
    void loadedHelpersComeFromTheActualMavenTestOutputAndHaveNoProblemStubs() throws Exception {
        Path support =
                Path.of(
                                V12MysqlSupport.class
                                        .getProtectionDomain()
                                        .getCodeSource()
                                        .getLocation()
                                        .toURI())
                        .toRealPath();
        Path sanitizer =
                Path.of(
                                TournamentCurrentMysqlSupport.class
                                        .getProtectionDomain()
                                        .getCodeSource()
                                        .getLocation()
                                        .toURI())
                        .toRealPath();
        assertEquals(support, sanitizer);
        String expected = System.getProperty("sporthub.offline.expected-build");
        if (expected != null) assertEquals(Path.of(expected, "test-classes").toRealPath(), support);
        var resources =
                Collections.list(
                        V12MysqlSupport.class
                                .getClassLoader()
                                .getResources("com/sporthubrank/acceptance/V12MysqlSupport.class"));
        assertEquals(1, resources.size());
        for (Class<?> type :
                List.of(
                        V12MysqlSupport.class,
                        TournamentCurrentMysqlSupport.class,
                        V12ManualMysqlOperationTest.class,
                        V12ManualMysqlSupport.class)) {
            try (var in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
                assertNotNull(in);
                byte[] bytes = in.readAllBytes();
                String constants = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(constants.contains("Unresolved compilation problem"), type.getName());
                System.out.println(
                        "FRESH_CLASS "
                                + type.getName()
                                + " SHA256="
                                + HexFormat.of()
                                        .formatHex(
                                                java.security.MessageDigest.getInstance("SHA-256")
                                                        .digest(bytes)));
            }
        }
        System.out.println("FRESH_TEST_OUTPUT=" + support);
        System.out.println(
                "FRESH_MAIN_OUTPUT="
                        + Path.of(
                                com.sporthub.config.PortableDevelopmentGuard.class
                                        .getProtectionDomain()
                                        .getCodeSource()
                                        .getLocation()
                                        .toURI()));
    }
}
