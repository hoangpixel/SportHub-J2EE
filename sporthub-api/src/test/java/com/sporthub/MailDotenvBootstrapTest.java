package com.sporthub;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvBuilder;
import io.github.cdimascio.dotenv.DotenvEntry;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.boot.SpringApplication;

@ResourceLock("SYSTEM_PROPERTIES")
class MailDotenvBootstrapTest {
    @TempDir Path temp;

    @Test
    void dotenvReadsExplicitSyntheticDirectoryAndToleratesMissingFile() throws Exception {
        String key = "SPORTHUB_MAIL_FILE_TEST_7D4F";
        Files.writeString(temp.resolve("mail-test.vars"), key + "=synthetic-file-value\n");
        var fixture =
                Dotenv.configure().directory(temp.toString()).filename("mail-test.vars").load();
        assertEquals("synthetic-file-value", fixture.get(key));
        var missing =
                Dotenv.configure()
                        .directory(temp.toString())
                        .filename("missing-mail-test.vars")
                        .ignoreIfMissing()
                        .load();
        assertNull(missing.get(key));
    }

    @Test
    void mainLoadsDotenvBeforeSpringAndPreservesSystemPropertyOverrides() {
        String added = "GOOGLE_CLIENT_ID", overridden = "JWT_EXPIRATION";
        String oldAdded = System.getProperty(added), oldOverride = System.getProperty(overridden);
        String[] args = {"--spring.profiles.active=dev", "--JWT_EXPIRATION=789"};

        try (var files = mockStatic(Files.class, CALLS_REAL_METHODS);
                var dotenvStatic = mockStatic(Dotenv.class);
                var applications = mockConstruction(SpringApplication.class)) {
            files.when(() -> Files.isRegularFile(Path.of(".env"))).thenReturn(true);
            var builder = mock(DotenvBuilder.class, RETURNS_SELF);
            var dotenv = mock(Dotenv.class);
            dotenvStatic.when(Dotenv::configure).thenReturn(builder);
            when(builder.load()).thenReturn(dotenv);
            when(dotenv.entries())
                    .thenReturn(
                            Set.of(
                                    new DotenvEntry(added, "synthetic-added"),
                                    new DotenvEntry(overridden, "456"),
                                    new DotenvEntry("FRONTEND_ORIGIN", "http://localhost:5173"),
                                    new DotenvEntry("SPORTHUB_MAIL_UNRELATED", "ignored")));
            System.clearProperty(added);
            System.setProperty(overridden, "123");
            SporthubApiApplication.main(args);
            assertEquals(1, applications.constructed().size());
            var application = applications.constructed().getFirst();
            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<java.util.Map<String, Object>> defaults =
                    org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
            var order = inOrder(builder, application);
            order.verify(builder).load();
            order.verify(application).setDefaultProperties(defaults.capture());
            order.verify(application).run(args);
            assertEquals(
                    java.util.Map.of(
                            added,
                            "synthetic-added",
                            overridden,
                            "456",
                            "FRONTEND_ORIGIN",
                            "http://localhost:5173",
                            "DB_AUTO_MIGRATE_V13",
                            true,
                            "TEAM_RANK_RUNTIME_ENABLED",
                            true,
                            "sporthub.batch.enabled",
                            true),
                    defaults.getValue());
            assertNull(System.getProperty(added));
            assertEquals("123", System.getProperty(overridden));
            var environment = new org.springframework.core.env.StandardEnvironment();
            environment
                    .getPropertySources()
                    .addLast(
                            new org.springframework.core.env.MapPropertySource(
                                    "defaultProperties", defaults.getValue()));
            assertEquals("123", environment.getProperty(overridden));
            environment
                    .getPropertySources()
                    .addFirst(
                            new org.springframework.core.env.SimpleCommandLinePropertySource(args));
            assertEquals("789", environment.getProperty(overridden));
            verify(application, times(1)).run(args);
            verify(dotenv).entries();
        } finally {
            if (oldAdded == null) System.clearProperty(added);
            else System.setProperty(added, oldAdded);
            if (oldOverride == null) System.clearProperty(overridden);
            else System.setProperty(overridden, oldOverride);
        }
    }
}
