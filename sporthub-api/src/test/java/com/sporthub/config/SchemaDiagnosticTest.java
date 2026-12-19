package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SchemaDiagnosticTest {
    @Test
    void actualVerifierFailureRetainsSafeTypeCodeAndSourceLocation() throws Exception {
        var metadata = new WorkflowSchemaVerifierTest.Metadata();
        metadata.facts.get("COLUMNS").removeFirst();
        var original = assertThrows(IllegalStateException.class, metadata::verify);
        var safe = FreshLineageInstallationGate.diagnostic("DEV_AUTO_SCHEMA_V11", original);
        assertTrue(safe.getMessage().contains("TYPE=java.lang.IllegalStateException"));
        assertTrue(safe.getMessage().contains("AT=WorkflowSchemaVerifier."));
        assertTrue(safe.getMessage().contains("GUARD=WORKFLOW_SCHEMA_REJECTED"));
        assertNull(safe.getCause());
        assertTrue(safe.getMessage().endsWith("STOP_WITHOUT_RETRY"));
    }

    @Test
    void jdbcRootTypeAndSqlStateSurviveWithoutSqlUrlOrCredentials() {
        var root =
                new java.sql.SQLException(
                        "password=synthetic-secret jdbc:mysql://private-host/private_db token=private-token",
                        "42000",
                        1064);
        var outer = new IllegalStateException("Unsafe provider wrapper", root);
        outer.setStackTrace(
                new StackTraceElement[] {
                    new StackTraceElement(
                            "com.sporthub.config.TournamentResultSchemaVerifier",
                            "verify",
                            "TournamentResultSchemaVerifier.java",
                            52)
                });
        var safe = FreshLineageInstallationGate.diagnostic("DEV_AUTO_SCHEMA_V11", outer);
        assertTrue(safe.getMessage().contains("TYPE=java.sql.SQLException"));
        assertTrue(safe.getMessage().contains("SQLSTATE=42000"));
        assertTrue(safe.getMessage().contains("AT=TournamentResultSchemaVerifier.verify:52"));
        String rendered = new java.io.StringWriter().toString();
        var capture = new java.io.StringWriter();
        safe.printStackTrace(new java.io.PrintWriter(capture));
        rendered = capture.toString();
        for (String value :
                List.of(
                        "synthetic-secret",
                        "private-host",
                        "private_db",
                        "private-token",
                        "jdbc:mysql",
                        "Unsafe provider wrapper")) assertFalse(rendered.contains(value));
        assertNull(safe.getCause());
    }

    @Test
    void arbitraryGuardMessagesOrForeignFramesAreNeverEchoed() {
        var failure = new IllegalStateException("WORKFLOW_SCHEMA_REJECTED password=not-safe");
        failure.setStackTrace(
                new StackTraceElement[] {
                    new StackTraceElement("secret.private.Class", "method", "private-path", 44)
                });
        var safe = FreshLineageInstallationGate.diagnostic("DEV_AUTO_VALIDATE_V11", failure);
        assertTrue(safe.getMessage().contains("AT=UNKNOWN"));
        assertTrue(safe.getMessage().contains("GUARD=UNKNOWN"));
        assertFalse(safe.getMessage().contains("not-safe"));
        assertFalse(safe.getMessage().contains("private-path"));
    }

    @Test
    void legitimateSyntheticMetadataStillPassesAndDriftStillFails() throws Exception {
        var fixture = new TournamentResultSchemaVerifierTest.Fixture();
        assertDoesNotThrow(fixture::verify);
        fixture.facts.get("TRIGGERS").getFirst().put("ACTION_ORDER", 999);
        assertThrows(IllegalStateException.class, fixture::verify);
    }

    @Test
    void observedWorkbenchHistoryChecksumsMatchReviewedSources() {

        int[] observed = {
            -1525590702,
            -1355795529,
            908248393,
            1823476782,
            -206283116,
            -938458073,
            -669751193,
            1706448764,
            -725986903,
            -852193978,
            1449976831
        };
        var sources = RuntimeMigrationSelection.sources();
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var entry : sources.entrySet())
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++i, "" + i, entry.getKey(), observed[i - 1], true, "SQL"));
        assertEquals(11, DevelopmentAutoMigration.lineage(sources, facts));
        assertDoesNotThrow(
                () ->
                        TournamentResultSchemaVerifier.history(
                                sources,
                                sources.get(TournamentResultSchemaVerifier.SCRIPT),
                                facts));
    }
}
