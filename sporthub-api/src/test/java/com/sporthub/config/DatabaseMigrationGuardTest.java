package com.sporthub.config;

import javax.sql.DataSource;
import java.sql.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseMigrationGuardTest {
    MockEnvironment env(String url, String profile) {
        var e =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", url)
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.datasource.username", "ci_runtime")
                        .withProperty("spring.datasource.password", "synthetic-only")
                        .withProperty("spring.flyway.enabled", "true");
        e.setActiveProfiles(profile);
        return e;
    }

    DataSource database(String url, String catalog) throws Exception {
        var ds = mock(DataSource.class);
        var c = mock(Connection.class);
        var m = mock(DatabaseMetaData.class);
        var st = mock(Statement.class);
        var rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(c);
        when(c.getMetaData()).thenReturn(m);
        when(m.getURL()).thenReturn(url);
        when(c.getCatalog()).thenReturn(catalog);
        when(c.createStatement()).thenReturn(st);
        when(st.executeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            if (!((String) call.getArgument(0)).startsWith("SELECT VERSION()"))
                                return rs;
                            var identity = mock(ResultSet.class);
                            when(identity.next()).thenReturn(true);
                            when(identity.getString(1)).thenReturn("8.0.46");
                            when(identity.getInt(2)).thenReturn(3306);
                            when(identity.getString(3)).thenReturn(catalog);
                            when(identity.getString(4)).thenReturn("ci_runtime@localhost");
                            when(identity.getString(5)).thenReturn("NONE");
                            when(identity.getString(6)).thenReturn("");
                            when(identity.getInt(7)).thenReturn(0);
                            when(identity.getInt(8)).thenReturn(1);
                            when(identity.getInt(9)).thenReturn(1);
                            when(identity.getString(10))
                                    .thenReturn("STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
                            return identity;
                        });
        when(rs.next()).thenReturn(true);
        var schemaQuery = mock(PreparedStatement.class);
        var schemaResult = mock(ResultSet.class);
        when(c.prepareStatement(anyString())).thenReturn(schemaQuery);
        when(schemaQuery.executeQuery()).thenReturn(schemaResult);
        when(schemaResult.next()).thenReturn(true);
        when(schemaResult.getString(1)).thenReturn("utf8mb4");
        when(schemaResult.getString(2)).thenReturn("utf8mb4_0900_ai_ci");
        when(rs.getInt(1)).thenReturn(1);
        when(rs.getInt(2)).thenReturn(1);
        when(rs.getString(3)).thenReturn("STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION");
        return ds;
    }

    @Test
    void developerOwnedSingleSchemaWorksInDevelopmentWithoutUuidOrAllowlist() throws Exception {
        for (String schema : new String[] {"sporthub_dev_alice", "sporthub_dev_bob"}) {
            String url = "jdbc:mysql://localhost:3306/" + schema;
            assertDoesNotThrow(
                    () -> new FreshE2eGuard(database(url, schema), env(url, "dev")).verify());
        }
    }

    @Test
    void ordinaryDevelopmentRejectsLegacyOwnerAndApplicationSchemasBeforeConnection() {
        for (String schema :
                new String[] {"team_alice", "sporthub", "sporthub_demo_acceptance_2026"}) {
            var ds = mock(DataSource.class);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            new FreshE2eGuard(
                                            ds, env("jdbc:mysql://localhost:3306/" + schema, "dev"))
                                    .verify());
            verifyNoInteractions(ds);
        }
    }

    @Test
    void creationReconnectAndMultiQueryOptionsAreForbidden() {
        for (String option :
                new String[] {
                    "createDatabaseIfNotExist=true",
                    "autoReconnect=true",
                    "allowMultiQueries=true",
                    "sessionVariables=x"
                })
            assertThrows(
                    IllegalStateException.class,
                    () -> FreshE2eGuard.authorizedSchema("jdbc:mysql://localhost/db?" + option));
    }

    @Test
    void invalidUrlsDoNotLeakCredentials() {
        for (String url :
                new String[] {
                    "jdbc:mysql://u:canary@localhost/db",
                    "jdbc:mysql://localhost,remote/db",
                    "jdbc:mysql://localhost/",
                    "jdbc:mysql://localhost/a/b"
                }) {
            var ex =
                    assertThrows(
                            IllegalStateException.class, () -> FreshE2eGuard.authorizedSchema(url));
            assertFalse(ex.getMessage().contains("canary"));
        }
    }

    @Test
    void productionMigrationRequiresExplicitOptInBeforeConnection() {
        var ds = mock(DataSource.class);
        var e = env("jdbc:mysql://localhost/db", "prod");
        assertThrows(IllegalStateException.class, () -> new FreshE2eGuard(ds, e).verify());
        verifyNoInteractions(ds);
    }

    @Test
    void wrongLiveMigrationServerIsRejectedBeforeAnyFlywayCall() throws Exception {
        String url = "jdbc:mysql://localhost/verified";
        var e =
                env(url, "migrate")
                        .withProperty("sporthub.migration.enabled", "true")
                        .withProperty("sporthub.migration.schema", "verified")
                        .withProperty(
                                "sporthub.migration.server-uuid",
                                "11111111-1111-1111-1111-111111111111");
        var ds = database(url, "verified");
        var ex = assertThrows(IllegalStateException.class, () -> new FreshE2eGuard(ds, e).verify());
        assertEquals(
                "Migration target identity differs from explicit expectation.", ex.getMessage());
    }

    @Test
    void defaultProfileDoesNotImplicitlyAuthorizeMigration() {
        var ds = mock(DataSource.class);
        var e = env("jdbc:mysql://localhost/db", "default");
        assertThrows(IllegalStateException.class, () -> new FreshE2eGuard(ds, e).verify());
        verifyNoInteractions(ds);
    }

    @Test
    void productionOptInAllowsOnlyMigrationsNeverSeeding() throws Exception {
        String url = "jdbc:mysql://localhost/deployed";
        var e = env(url, "prod").withProperty("app.migration.production-enabled", "true");
        assertDoesNotThrow(() -> new FreshE2eGuard(database(url, "deployed"), e).verify());
        var ds = mock(DataSource.class);
        assertThrows(IllegalStateException.class, () -> new FreshE2eGuard(ds, e).verify(true));
        verifyNoInteractions(ds);
    }

    @Test
    void mixedDevelopmentProductionCannotSeed() {
        var ds = mock(DataSource.class);
        var e = env("jdbc:mysql://localhost/db", "dev");
        e.setActiveProfiles("dev", "prod");
        assertThrows(IllegalStateException.class, () -> new FreshE2eGuard(ds, e).verify(true));
        verifyNoInteractions(ds);
    }

    @Test
    void effectiveConnectionCatalogMismatchIsRejected() throws Exception {
        String url = "jdbc:mysql://localhost/team";
        assertThrows(
                IllegalStateException.class,
                () -> new FreshE2eGuard(database(url, "different"), env(url, "dev")).verify());
    }

    @Test
    void flywaySeparateDatasourceRejectedBeforeGuardOrMigrate() {
        var ds = mock(DataSource.class);
        var guard = mock(FreshE2eGuard.class);
        var f = mock(org.flywaydb.core.Flyway.class);
        var c = mock(org.flywaydb.core.api.configuration.Configuration.class);
        when(f.getConfiguration()).thenReturn(c);
        when(c.getDataSource()).thenReturn(mock(DataSource.class));
        assertThrows(
                IllegalStateException.class,
                () ->
                        new SafeFlywayConfiguration()
                                .safeMigrationStrategy(guard, ds, new MockEnvironment())
                                .migrate(f));
        verifyNoInteractions(guard);
        verify(f, never()).migrate();
    }
}
