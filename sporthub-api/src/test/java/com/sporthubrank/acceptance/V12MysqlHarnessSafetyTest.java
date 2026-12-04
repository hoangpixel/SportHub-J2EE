package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;

class V12MysqlHarnessSafetyTest {
    Properties approved() {
        var p = new Properties();
        p.setProperty(PROPERTY, CONSENT);
        p.setProperty(PROPERTY + ".schema", SCHEMA);
        p.setProperty(PROPERTY + ".image", IMAGE);
        p.setProperty(PROPERTY + ".sha256", TournamentUnrankedSchemaVerifier.SHA);
        return p;
    }

    @Test
    void exactConsentRequiredBeforeAnyLiveAction() {
        consent(approved());
        for (String key :
                List.of(
                        PROPERTY,
                        PROPERTY + ".schema",
                        PROPERTY + ".image",
                        PROPERTY + ".sha256")) {
            var p = approved();
            p.remove(key);
            assertThrows(IllegalStateException.class, () -> consent(p));
            p.setProperty(key, "wrong");
            assertThrows(IllegalStateException.class, () -> consent(p));
        }
        var called = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> afterConsent(called::incrementAndGet));
        assertEquals(0, called.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"url", "host", "port", "password", "username", "reuse", "container-id"})
    void externalConnectionAndReuseNeverAccepted(String option) {
        var p = approved();
        p.setProperty(PROPERTY + "." + option, "synthetic");
        assertThrows(IllegalStateException.class, () -> consent(p));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_rank_v11_acceptance",
                "sporthub_dev_hoang",
                "sporthub",
                "mysql",
                "sporthub_dev_v12_disposable_extra",
                "tournament_registration_acceptance"
            })
    void everyNonAllowlistedSchemaRejects(String schema) {
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("127.0.0.1", 44000, schema, true, "a".repeat(64)));
    }

    @Test
    void endpointRequiresOwnedLiveLoopbackContainerOnNonStandardPort() {
        endpoint("127.0.0.1", 44000, SCHEMA, true, "a".repeat(64));
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("127.0.0.1", 3306, SCHEMA, true, "a".repeat(64)));
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("remote", 44000, SCHEMA, true, "a".repeat(64)));
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("localhost", 44000, SCHEMA, false, "a".repeat(64)));
        assertThrows(
                IllegalStateException.class,
                () -> endpoint("localhost", 44000, SCHEMA, true, null));
    }

    @Test
    void completeAuthenticatedTwelveSourcesKeepSeparateExactElevenBaseline() throws Exception {
        var all = sources();
        assertEquals(12, all.size());
        assertEquals(11, eleven(all).size());
        assertEquals(
                TournamentUnrankedSchemaVerifier.SHA,
                HexFormat.of()
                        .formatHex(
                                java.security.MessageDigest.getInstance("SHA-256")
                                        .digest(all.get(TournamentUnrankedSchemaVerifier.SCRIPT))));
        assertEquals(11, RuntimeMigrationSelection.sources().size());
        var ordered = new ArrayList<>(all.keySet());
        for (int i = 0; i < 12; i++) assertTrue(ordered.get(i).startsWith("V" + (i + 1) + "__"));
        assertArrayEquals(
                all.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                Files.readAllBytes(
                        Path.of(
                                "src/main/resources/db/migration/"
                                        + TournamentUnrankedSchemaVerifier.SCRIPT)));
    }

    @Test
    void unknownDuplicateMissingAlteredSourcesAndNonSqlResourcesReject() throws Exception {
        var all = sources();
        var base = eleven(all);
        byte[] candidate = all.get(TournamentUnrankedSchemaVerifier.SCRIPT);
        var missing = new LinkedHashMap<>(base);
        missing.remove(TournamentStartSchemaVerifier.SCRIPT);
        assertThrows(IllegalStateException.class, () -> sources(candidate, missing));
        var unknown = new LinkedHashMap<>(base);
        unknown.put("V13__unknown.sql", candidate);
        assertThrows(IllegalStateException.class, () -> sources(candidate, unknown));
        var changed = candidate.clone();
        changed[20] ^= 1;
        assertThrows(IllegalStateException.class, () -> sources(changed, base));
        var resources =
                all.entrySet().stream().map(e -> resource(e.getKey(), e.getValue())).toList();
        var duplicate = new ArrayList<>(resources);
        duplicate.add(resources.getFirst());
        assertThrows(
                IllegalStateException.class,
                () ->
                        runtimeSources(
                                duplicate.toArray(org.springframework.core.io.Resource[]::new)));
        var attrs = new ArrayList<>(resources);
        attrs.add(resource(".gitattributes", new byte[0]));
        assertEquals(
                11,
                runtimeSources(attrs.toArray(org.springframework.core.io.Resource[]::new)).size());
        attrs.add(resource("unexpected.txt", new byte[0]));
        assertThrows(
                IllegalStateException.class,
                () -> runtimeSources(attrs.toArray(org.springframework.core.io.Resource[]::new)));
    }

    static org.springframework.core.io.Resource resource(String name, byte[] bytes) {
        return new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return name;
            }
        };
    }

    @Test
    void partialDdlCannotBeRetriedOrSkippedAndForwardOrderIsMandatory() {
        var a = new Attempts();
        var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> a.execute(12, calls::incrementAndGet));
        assertEquals(0, calls.get());
        a.execute(11, calls::incrementAndGet);
        assertThrows(IllegalStateException.class, () -> a.execute(11, calls::incrementAndGet));
        assertThrows(
                IllegalStateException.class,
                () ->
                        a.execute(
                                12,
                                () -> {
                                    calls.incrementAndGet();
                                    throw new IllegalStateException("partial DDL");
                                }));
        assertThrows(IllegalStateException.class, () -> a.execute(12, calls::incrementAndGet));
        assertEquals(2, calls.get());
        assertTrue(a.poisoned);
    }

    @Test
    void historyAuthenticatesFullPrefixAndRejectsPartialFailedOrChangedRows() throws Exception {
        var all = sources();
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int v = 0;
        for (var e : all.entrySet()) {
            v++;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            v,
                            "" + v,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(),
                                    new String(
                                            e.getValue(), java.nio.charset.StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        history(all, facts.subList(0, 11), 11);
        history(all, facts, 12);
        assertThrows(IllegalStateException.class, () -> history(all, facts.subList(0, 11), 12));
        var bad = new ArrayList<>(facts);
        bad.set(
                11,
                new SeasonRegistrationCandidate.Applied(
                        12, "12", TournamentUnrankedSchemaVerifier.SCRIPT, 0, false, "SQL"));
        assertThrows(IllegalStateException.class, () -> history(all, bad, 12));
        Collections.swap(bad, 9, 10);
        assertThrows(IllegalStateException.class, () -> history(all, bad, 12));
    }

    @Test
    void diagnosticsRetainUsefulTypeAndSqlStateWithoutSecretsOrJdbcEndpoint() {
        var e =
                new java.sql.SQLException(
                        "password=synthetic-v12-secret jdbc:mysql://localhost:3306/private",
                        "08001");
        var safe = diagnostic("CONNECTION", e, List.of("synthetic-v12-secret"));
        assertTrue(safe.getMessage().contains("java.sql.SQLException"));
        assertTrue(safe.getMessage().contains("08001"));
        assertFalse(safe.getMessage().contains("synthetic-v12-secret"));
        assertFalse(safe.getMessage().contains("jdbc:mysql"));
        assertNull(safe.getCause());
    }
}
