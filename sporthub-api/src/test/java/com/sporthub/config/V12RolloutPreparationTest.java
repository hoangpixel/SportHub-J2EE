package com.sporthub.config;

import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class V12RolloutPreparationTest {
    @Test
    void absentOptInKeepsDefaultSevenAndAutoV11ExactlyEleven() {
        var ds = mock(DataSource.class);
        var plain =
                FreshLineageInstallationGateTest.config(
                        new PortableDevelopmentGuardTest().env(), ds);
        assertEquals(
                7, plain.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        var auto = FreshLineageInstallationGateTest.config(DevelopmentAutoMigrationTest.env(), ds);
        assertEquals("11", auto.getTarget().getVersion());
        assertEquals(
                11, auto.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        verifyNoInteractions(ds);
    }

    @Test
    void reservedOptInAlwaysStopsBeforeFlywayOrDatasourceEvenWithApprovalFlags() {
        var env =
                DevelopmentAutoMigrationTest.env()
                        .withProperty(
                                V12RolloutPreparation.OPERATION, V12RolloutPreparation.UPGRADE)
                        .withProperty(
                                "sporthub.workflow.migrations.v12.acceptance-approved", "true")
                        .withProperty(
                                "sporthub.workflow.migrations.v12.approved-sha256",
                                TournamentUnrankedSchemaVerifier.SHA);
        var ds = mock(DataSource.class);
        var flyway = mock(Flyway.class);
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGateTest.config(env, ds));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new SafeFlywayConfiguration()
                                .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, env)
                                .migrate(flyway));
        verify(flyway, never()).migrate();
        verifyNoInteractions(ds);
        assertThrows(
                IllegalStateException.class,
                () ->
                        RuntimeMigrationSelection.acceptedTen(
                                new MockEnvironment()
                                        .withProperty(V12RolloutPreparation.OPERATION, "true")));
    }

    @Test
    void translatedEndpointRequiresSeparatelyExactServerPortWithoutChangingLocalDefault() {
        var target =
                new TournamentResultSchemaVerifier.Target(
                        "sporthub_dev_fixture",
                        "runtime",
                        TournamentResultSchemaVerifierTest.UUID,
                        "8.0.46",
                        44000,
                        "jdbc:mysql://127.0.0.1:44000/sporthub_dev_fixture",
                        "migrator@localhost",
                        3306);
        var rows = TournamentResultSchemaVerifierTest.identity();
        TournamentResultSchemaVerifier.identity(rows, target);
        rows.getFirst().put("port", 44000);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.identity(rows, target));
        assertEquals(3306, TournamentResultSchemaVerifierTest.target().serverPort());
        assertThrows(
                IllegalStateException.class,
                () ->
                        new TournamentResultSchemaVerifier.Target(
                                "sporthub_dev_fixture",
                                "runtime",
                                TournamentResultSchemaVerifierTest.UUID,
                                "8.0.46",
                                44000,
                                "jdbc:mysql://127.0.0.1:3306/sporthub_dev_fixture",
                                "migrator@localhost",
                                3306));
    }
}
