package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.sql.DataSource;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;

class FreshInstallArtifactTest {
    @org.junit.jupiter.api.io.TempDir Path temporary;

    private Path[] artifactInputs(String artifactValue, String manifestValue) throws Exception {
        if (artifactValue != null || manifestValue != null) {
            if (artifactValue == null
                    || artifactValue.isBlank()
                    || manifestValue == null
                    || manifestValue.isBlank())
                throw new IllegalArgumentException(
                        "Both offline artifact and manifest paths are required together");
            return new Path[] {Path.of(artifactValue), Path.of(manifestValue)};
        }

        Path artifact = temporary.resolve("migration-resources.jar"),
                manifest = temporary.resolve("manifest.json");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = mapper.createObjectNode();
        var resources = root.putArray("resources");
        try (var jar = new JarOutputStream(Files.newOutputStream(artifact))) {
            for (String directory :
                    List.of(
                            "BOOT-INF/",
                            "BOOT-INF/classes/",
                            "BOOT-INF/classes/db/",
                            "BOOT-INF/classes/db/migration/")) {
                jar.putNextEntry(new JarEntry(directory));
                jar.closeEntry();
            }
            int version = 0;
            for (var source : RuntimeMigrationSelection.repositorySources().entrySet()) {
                jar.putNextEntry(new JarEntry("BOOT-INF/classes/db/migration/" + source.getKey()));
                jar.write(source.getValue());
                jar.closeEntry();
                var row = resources.addObject();
                row.put("version", ++version);
                row.put("name", source.getKey());
                row.put("packagedSha256", MembershipMigrationManifest.sha(source.getValue()));
                row.put("copiedSha256", MembershipMigrationManifest.sha(source.getValue()));
            }
        }
        root.put("artifactSha256", MembershipMigrationManifest.sha(Files.readAllBytes(artifact)));
        mapper.writeValue(manifest.toFile(), root);
        return new Path[] {artifact, manifest};
    }

    @Test
    void frozenJarActualProviderAndCheckoutBytesAgreeWithoutNormalization() throws Exception {
        var inputs =
                artifactInputs(
                        System.getProperty("sporthub.offline.artifact"),
                        System.getProperty("sporthub.offline.artifact.manifest"));
        Path artifact = inputs[0], manifest = inputs[1];
        var root =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(Files.readAllBytes(manifest));
        assertEquals(
                root.get("artifactSha256").asText(),
                MembershipMigrationManifest.sha(Files.readAllBytes(artifact)));
        var previous = Thread.currentThread().getContextClassLoader();
        try (var jar = new JarFile(artifact.toFile());
                var loader =
                        new URLClassLoader(
                                new java.net.URL[] {
                                    java.net
                                            .URI
                                            .create(
                                                    "jar:"
                                                            + artifact.toUri()
                                                            + "!/BOOT-INF/classes/")
                                            .toURL()
                                },
                                ClassLoader.getPlatformClassLoader())) {
            assertNull(jar.getJarEntry("BOOT-INF/classes/application.properties"));
            assertNull(jar.getJarEntry("BOOT-INF/classes/application-dev.properties"));
            assertNull(jar.getJarEntry(".env"));
            Thread.currentThread().setContextClassLoader(loader);
            var actual = RuntimeMigrationSelection.repositorySources();
            assertEquals(12, actual.size());
            assertEquals(11, RuntimeMigrationSelection.sources().size());
            var e = FreshLineageInstallationGateTest.approved();
            var config = new FluentConfiguration();
            RuntimeMigrationSelection.customize(e, config);
            var selected = config.getResourceProvider().getResources("V", new String[] {".sql"});
            assertEquals(11, selected.size());
            assertEquals(12, root.get("resources").size());
            var manifestNames = new HashSet<String>();
            for (var row : root.get("resources")) {
                String name = row.get("name").asText();
                assertTrue(manifestNames.add(name));
                byte[] raw = actual.get(name);
                assertNotNull(raw);
                byte[] packaged;
                try (var in =
                        jar.getInputStream(
                                jar.getJarEntry("BOOT-INF/classes/db/migration/" + name))) {
                    packaged = in.readAllBytes();
                }
                assertArrayEquals(packaged, raw);
                assertArrayEquals(
                        Files.readAllBytes(Path.of("src/main/resources/db/migration/" + name)),
                        raw);
                assertEquals(
                        row.get("packagedSha256").asText(), MembershipMigrationManifest.sha(raw));
                assertEquals(
                        row.get("copiedSha256").asText(), MembershipMigrationManifest.sha(raw));
                if (name.equals(TournamentUnrankedSchemaVerifier.SCRIPT)) {
                    assertNull(config.getResourceProvider().getResource(name));
                    continue;
                }
                try (var reader = config.getResourceProvider().getResource(name).read()) {
                    var text = new StringBuilder();
                    char[] buffer = new char[4096];
                    int n;
                    while ((n = reader.read(buffer)) != -1) text.append(buffer, 0, n);
                    assertArrayEquals(raw, text.toString().getBytes(StandardCharsets.UTF_8));
                }

                byte[] lf =
                        new String(raw, StandardCharsets.UTF_8)
                                .replace("\r\n", "\n")
                                .getBytes(StandardCharsets.UTF_8);
                assertEquals(
                        Arrays.equals(raw, lf),
                        MembershipMigrationManifest.sha(raw)
                                .equals(MembershipMigrationManifest.sha(lf)));
            }
            assertEquals(actual.keySet(), manifestNames);
            assertEquals(
                    TournamentResultSchemaVerifier.SHA,
                    MembershipMigrationManifest.sha(
                            actual.get(TournamentResultSchemaVerifier.SCRIPT)));
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    @Test
    void partialExternalArtifactConfigurationRejectsInsteadOfFallingBack() {
        assertThrows(IllegalArgumentException.class, () -> artifactInputs("artifact.jar", null));
        assertThrows(IllegalArgumentException.class, () -> artifactInputs(null, "manifest.json"));
        assertThrows(IllegalArgumentException.class, () -> artifactInputs("", "manifest.json"));
    }

    @Test
    void changedLineEndingsAreNotSilentlyApproved() throws Exception {
        var sources = RuntimeMigrationSelection.sources();
        var e = FreshLineageInstallationGateTest.approved();
        var altered = new LinkedHashMap<>(sources);
        String one = "V1__core_schema.sql";
        String firstLf = new String(sources.get(one), StandardCharsets.UTF_8).replace("\r\n", "\n");
        byte[] changedFirst = firstLf.getBytes(StandardCharsets.UTF_8);
        if (Arrays.equals(changedFirst, sources.get(one)))
            changedFirst = firstLf.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
        altered.put(one, changedFirst);
        var changedOne = altered;
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.approvedSources(e, changedOne));

        String six = RuntimeMigrationManifest.SCRIPT;
        altered = new LinkedHashMap<>(sources);
        byte[] changed =
                new String(sources.get(six), StandardCharsets.UTF_8)
                        .replace("\r\n", "\n")
                        .getBytes(StandardCharsets.UTF_8);
        if (Arrays.equals(changed, sources.get(six)))
            changed =
                    new String(changed, StandardCharsets.UTF_8)
                            .replace("\n", "\r\n")
                            .getBytes(StandardCharsets.UTF_8);
        altered.put(six, changed);
        var changedSix = altered;
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.approvedSources(e, changedSix));
    }
}
