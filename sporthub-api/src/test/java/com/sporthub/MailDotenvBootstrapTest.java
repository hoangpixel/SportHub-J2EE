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

/** Mocks dotenv itself: never opens the real .env or starts database/application services. */
@ResourceLock("SYSTEM_PROPERTIES")
class MailDotenvBootstrapTest {
    @TempDir Path temp;

    @Test void dotenvReadsExplicitSyntheticDirectoryAndToleratesMissingFile() throws Exception {
        String key = "SPORTHUB_MAIL_FILE_TEST_7D4F";
        Files.writeString(temp.resolve("mail-test.vars"), key+"=synthetic-file-value\n");
        var fixture = Dotenv.configure().directory(temp.toString()).filename("mail-test.vars").load();
        assertEquals("synthetic-file-value", fixture.get(key));
        var missing = Dotenv.configure().directory(temp.toString()).filename("missing-mail-test.vars").ignoreIfMissing().load();
        assertNull(missing.get(key));
    }

    @Test void mainLoadsDotenvBeforeSpringAndPreservesSystemPropertyOverrides() {
        String added = "SPORTHUB_MAIL_TEST_ADDED_7D4F";
        String overridden = "SPORTHUB_MAIL_TEST_OVERRIDE_7D4F";
        String oldAdded = System.getProperty(added), oldOverride = System.getProperty(overridden);
        try(var dotenvStatic = mockStatic(Dotenv.class); var spring = mockStatic(SpringApplication.class)) {
            var builder = mock(DotenvBuilder.class);var dotenv = mock(Dotenv.class);
            dotenvStatic.when(Dotenv::configure).thenReturn(builder);
            when(builder.ignoreIfMalformed()).thenReturn(builder);when(builder.ignoreIfMissing()).thenReturn(builder);
            when(builder.load()).thenReturn(dotenv);
            when(dotenv.entries()).thenReturn(Set.of(new DotenvEntry(added,"synthetic-added"), new DotenvEntry(overridden,"synthetic-file")));
            System.clearProperty(added);System.setProperty(overridden,"synthetic-override");
            String[] args = {};
            spring.when(() -> SpringApplication.run(SporthubApiApplication.class,args)).thenAnswer(call -> {
                assertEquals("synthetic-added",System.getProperty(added));
                assertEquals("synthetic-override",System.getProperty(overridden));
                return null;
            });
            SporthubApiApplication.main(args);
            spring.verify(() -> SpringApplication.run(SporthubApiApplication.class,args));
        } finally {
            if(oldAdded==null)System.clearProperty(added);else System.setProperty(added,oldAdded);
            if(oldOverride==null)System.clearProperty(overridden);else System.setProperty(overridden,oldOverride);
        }
    }
}
