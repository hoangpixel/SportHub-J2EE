package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.config.GoogleAuthSchemaCompatibility;
import java.util.HashMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class GoogleAuthSchemaCompatibilityTest {
    private DriverManagerDataSource database() {
        return new DriverManagerDataSource(
                "jdbc:h2:mem:"
                        + UUID.randomUUID()
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
                "sa",
                "");
    }

    @Test
    void newDatabaseIsLeftForHibernateToCreate() {
        assertDoesNotThrow(
                () -> new GoogleAuthSchemaCompatibility(database()).customize(new HashMap<>()));
    }

    @Test
    void repeatedStartupKeepsPasswordHashesAndAllowsNull() throws Exception {
        var ds = database();
        try (var connection = ds.getConnection();
                var statement = connection.createStatement()) {
            statement.execute(
                    "create table users(id bigint primary key,password_hash varchar(255) not null)");
            statement.execute("insert into users values(1,'existing-hash')");
            var compatibility = new GoogleAuthSchemaCompatibility(ds);
            compatibility.customize(new HashMap<>());
            compatibility.customize(new HashMap<>());
            statement.execute("insert into users values(2,NULL)");
            try (var row = statement.executeQuery("select password_hash from users where id=1")) {
                assertTrue(row.next());
                assertEquals("existing-hash", row.getString(1));
            }
        }
    }

    @Test
    void unexpectedColumnDefinitionIsNotOverwritten() throws Exception {
        var ds = database();
        try (var connection = ds.getConnection();
                var statement = connection.createStatement()) {
            statement.execute(
                    "create table users(id bigint primary key,password_hash varchar(500) not null)");
            assertThrows(
                    IllegalStateException.class,
                    () -> new GoogleAuthSchemaCompatibility(ds).customize(new HashMap<>()));
            try (var columns =
                    connection
                            .getMetaData()
                            .getColumns(
                                    connection.getCatalog(),
                                    connection.getSchema(),
                                    "users",
                                    "password_hash")) {
                assertTrue(columns.next());
                assertEquals(500, columns.getInt("COLUMN_SIZE"));
                assertEquals(java.sql.DatabaseMetaData.columnNoNulls, columns.getInt("NULLABLE"));
            }
        }
    }
}
