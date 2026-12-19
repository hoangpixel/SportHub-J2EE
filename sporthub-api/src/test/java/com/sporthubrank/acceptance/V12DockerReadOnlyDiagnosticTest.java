package com.sporthubrank.acceptance;

import com.github.dockerjava.api.DockerClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.dockerclient.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.v12.docker.diagnostic", matches = "READ_ONLY_METADATA")
class V12DockerReadOnlyDiagnosticTest {
    static final class NonPersistingNpipe extends DockerClientProviderStrategy {
        final NpipeSocketClientProviderStrategy original = new NpipeSocketClientProviderStrategy();

        public TransportConfig getTransportConfig() {
            return original.getTransportConfig();
        }

        public String getDescription() {
            return "read-only local named pipe";
        }

        protected boolean isPersistable() {
            return false;
        }
    }

    @Test
    void exactProviderValidationAndPublicMetadataOnly() throws Exception {
        var logs =
                (ch.qos.logback.classic.LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
        var root = logs.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var old = root.getLevel();
        root.setLevel(ch.qos.logback.classic.Level.OFF);
        try {
            assertTrue(
                    System.getProperty("os.name").startsWith("Windows"),
                    "THIS_PROBE_IS_LOCAL_WINDOWS_NPIPE_ONLY");
            System.out.println(
                    "READ_ONLY testcontainers="
                            + jar(DockerClientProviderStrategy.class)
                            + " dockerJavaApi="
                            + jar(DockerClient.class)
                            + " java="
                            + System.getProperty("java.version"));
            var env = new EnvironmentAndSystemPropertyClientProviderStrategy();
            var applicable = env.getClass().getDeclaredMethod("isApplicable");
            applicable.setAccessible(true);
            System.out.println("READ_ONLY environmentProviderApplicable=" + applicable.invoke(env));
            var strategy = new NonPersistingNpipe();
            assertEquals(
                    "npipe:////./pipe/docker_engine",
                    strategy.getTransportConfig().getDockerHost().toString());
            var failures = new ArrayList<String>();
            var attempt =
                    DockerClientProviderStrategy.class.getDeclaredMethod(
                            "tryOutStrategy", List.class, DockerClientProviderStrategy.class);
            attempt.setAccessible(true);
            boolean valid = (boolean) attempt.invoke(null, failures, strategy);
            System.out.println(
                    "READ_ONLY provider=NpipeSocketClientProviderStrategy validation=" + valid);
            for (String reason : failures)
                System.out.println(
                        V12MysqlSupport.diagnostic(
                                        "READ_ONLY_PROVIDER",
                                        new IllegalStateException(reason),
                                        List.of())
                                .getMessage());
            assertTrue(valid, "READ_ONLY_DOCKER_PROVIDER_REJECTED");
            try (var client = strategy.getDockerClient()) {
                var field = client.getClass().getDeclaredField("dockerClientConfig");
                field.setAccessible(true);
                var config = field.get(client);
                var api = config.getClass().getMethod("getApiVersion").invoke(config);
                var info = client.infoCmd().exec();
                var version = client.versionCmd().exec();
                System.out.println(
                        "READ_ONLY effectiveApi="
                                + api
                                + " info=PASS version=PASS serverVersion="
                                + version.getVersion()
                                + " serverApi="
                                + version.getApiVersion()
                                + " os="
                                + info.getOsType());
                assertEquals("linux", info.getOsType());
            }
        } catch (Exception error) {
            throw V12MysqlSupport.diagnostic("READ_ONLY_METADATA", error, List.of());
        } finally {
            root.setLevel(old);
        }
    }

    static String jar(Class<?> type) throws Exception {
        return new java.io.File(type.getProtectionDomain().getCodeSource().getLocation().toURI())
                .getName();
    }
}
