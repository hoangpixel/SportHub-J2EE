package com.sporthub.config;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "spring.jpa.hibernate.ddl-auto", havingValue = "update")
public class GoogleAuthSchemaCompatibility implements HibernatePropertiesCustomizer {
    private final DataSource dataSource;

    @Override
    public void customize(Map<String, Object> hibernateProperties) {

        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            String table = metadata.storesUpperCaseIdentifiers() ? "USERS" : "users";
            String column =
                    metadata.storesUpperCaseIdentifiers() ? "PASSWORD_HASH" : "password_hash";
            try (var columns =
                    metadata.getColumns(
                            connection.getCatalog(), connection.getSchema(), table, column)) {
                while (columns.next()) {
                    if (!"users".equalsIgnoreCase(columns.getString("TABLE_NAME"))
                            || !"password_hash".equalsIgnoreCase(columns.getString("COLUMN_NAME")))
                        continue;
                    int nullable = columns.getInt("NULLABLE");
                    if (nullable == DatabaseMetaData.columnNullable) return;
                    if (nullable != DatabaseMetaData.columnNoNulls
                            || columns.getInt("DATA_TYPE") != Types.VARCHAR
                            || columns.getInt("COLUMN_SIZE") != 255
                            || columns.getString("COLUMN_DEF") != null) {
                        throw new IllegalStateException(
                                "Unexpected users.password_hash schema; review it before enabling Google login.");
                    }
                    try (var statement = connection.createStatement()) {
                        statement.executeUpdate(
                                "ALTER TABLE users MODIFY COLUMN password_hash VARCHAR(255) NULL");
                    }
                    log.info(
                            "Updated legacy users.password_hash to allow Google-only accounts; existing hashes"
                                    + " preserved.");
                    return;
                }
            }

        } catch (SQLException e) {
            throw new IllegalStateException(
                    "Cannot update users.password_hash for Google login. Check the database ALTER"
                            + " permission.",
                    e);
        }
    }
}
