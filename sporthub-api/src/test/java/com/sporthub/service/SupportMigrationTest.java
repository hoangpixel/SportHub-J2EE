package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import org.junit.jupiter.api.Test;

class SupportMigrationTest {
    @Test
    void passwordNullabilityRepairIsRepeatableAndPreservesExistingHashes() throws Exception {
        try (var c = DriverManager.getConnection("jdbc:h2:mem:password_repair;MODE=MySQL")) {
            var s = c.createStatement();
            s.execute(
                    "create table users(id bigint primary key,password_hash varchar(255) not null)");
            s.execute("insert into users values(1,'existing-password-hash')");
            assertThrows(SQLException.class, () -> s.execute("insert into users values(2,NULL)"));
            String sql =
                    Files.readString(
                                    Path.of(
                                            "../docs/database/migrations/20261104_google_password_nullable.sql"))
                            .replaceAll("(?m)--.*$", "");
            s.execute(sql);
            s.execute(sql);
            s.execute("insert into users values(2,NULL)");
            try (var rows = s.executeQuery("select password_hash from users where id=1")) {
                assertTrue(rows.next());
                assertEquals("existing-password-hash", rows.getString(1));
            }
            try (var rows = s.executeQuery("select count(*) from users")) {
                assertTrue(rows.next());
                assertEquals(2, rows.getInt(1));
            }
        }
    }

    @Test
    void migrationPreservesLegacyRowsAndAllowsGoogleOnlyUsers() throws Exception {
        try (var c =
                DriverManager.getConnection(
                        "jdbc:h2:mem:migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE")) {
            var s = c.createStatement();
            s.execute(
                    "create table users(id bigint primary key,password_hash varchar(255) not null)");
            s.execute("create table venues(id bigint primary key)");
            s.execute("create table tournaments(id bigint primary key)");
            s.execute(
                    "create table support_conversations(id bigint primary key,customer_user_id bigint,subject"
                            + " varchar(200),status varchar(30))");
            s.execute(
                    "create table support_messages(id bigint primary key,conversation_id bigint,content"
                            + " varchar(1000))");
            s.execute("insert into users values(1,'legacy-password-hash')");
            s.execute("insert into support_conversations values(1,1,'old subject','CLOSED')");
            s.execute("insert into support_messages values(1,1,'old message')");
            String sql =
                    Files.readString(
                                    Path.of(
                                            "../docs/database/migrations/20261104_google_support.sql"))
                            .replaceAll("(?m)--.*$", "");
            for (String part : sql.split(";")) if (!part.isBlank()) s.execute(part);
            s.execute("insert into users values(2,NULL)");
            try (var r = s.executeQuery("select password_hash from users where id=1")) {
                assertTrue(r.next());
                assertEquals("legacy-password-hash", r.getString(1));
            }
            try (var r =
                    s.executeQuery("select status,version from support_conversations where id=1")) {
                assertTrue(r.next());
                assertEquals("CLOSED", r.getString(1));
                assertEquals(0, r.getLong(2));
            }
            try (var r = s.executeQuery("select content from support_messages where id=1")) {
                assertTrue(r.next());
                assertEquals("old message", r.getString(1));
            }
            s.execute(
                    "insert into user_auth_providers(user_id,provider,provider_subject,created_at)"
                            + " values(2,'GOOGLE','sub',CURRENT_TIMESTAMP)");
            assertThrows(
                    SQLException.class,
                    () ->
                            s.execute(
                                    "insert into user_auth_providers(user_id,provider,provider_subject,created_at)"
                                            + " values(1,'GOOGLE','sub',CURRENT_TIMESTAMP)"));
        }
    }
}
