package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.sql.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PasswordResetMigrationTest {
    @Test
    void emailArtifactIsOneShotAndRejectsUnsafeTargetsBeforeBusinessDdl() throws Exception {
        String sql =
                Files.readString(
                        Path.of("../docs/database/migrations/20261116_password_reset.sql"));
        assertFalse(sql.contains("sporthub_j2ee_testing"));
        assertFalse(
                Pattern.compile("(?im)^\\s*(DROP|TRUNCATE|INSERT|UPDATE|DELETE|USE)\\b")
                        .matcher(sql)
                        .find());
        assertFalse(
                Pattern.compile("(?i)(foreign_key_checks|unique_checks)\\s*=\\s*0")
                        .matcher(sql)
                        .find());
        assertFalse(sql.contains("IF NOT EXISTS"));
        assertFalse(sql.contains("ALREADY_APPLIED_PASSWORD_RESET_V1"));
        assertTrue(sql.contains("SQL SECURITY INVOKER"));
        assertTrue(sql.contains("JSON_ARRAYAGG(token) OVER (ORDER BY token COLLATE utf8mb4_bin"));
        assertEquals(2, sql.split("DATABASE\\(\\)='sporthub_j2ee_email_testing'", -1).length - 1);
        assertEquals(
                2,
                sql.split("@@server_uuid='24841f12-98af-11f1-b17e-047c16aa0506'", -1).length - 1);
        int create = sql.indexOf("CREATE PROCEDURE"),
                guard = sql.indexOf("EXECUTE password_reset_guard;"),
                alter = sql.indexOf("ALTER TABLE users");
        assertTrue(guard < create && create < alter);
        assertTrue(sql.indexOf("SIGNAL SQLSTATE '45000'", create) < alter);
        assertTrue(
                sql.contains("WHERE p.DB='sporthub_j2ee_email_testing' AND p.ID<>CONNECTION_ID()"));
        assertTrue(
                sql.contains(
                        "CALL sporthub_j2ee_email_testing.sporthub_password_reset_email_v1();"));
    }

    @Test
    void canonicalDdlPreservesUsersAndEnforcesKeysAndStateChecks() throws Exception {
        String source =
                Files.readString(
                        Path.of("../docs/database/migrations/20261116_password_reset.sql"));
        try (var c = DriverManager.getConnection("jdbc:h2:mem:password_reset_ddl;MODE=MySQL")) {
            var s = c.createStatement();
            s.execute("CREATE TABLE users(id BIGINT PRIMARY KEY,password_hash VARCHAR(255) NULL)");
            s.execute("INSERT INTO users VALUES(1,'existing-hash'),(2,NULL)");
            var alter =
                    Pattern.compile("ALTER TABLE users ADD COLUMN credential_version[\\s\\S]*?;")
                            .matcher(source);
            assertTrue(alter.find());

            for (String part :
                    alter.group()
                            .replaceAll(",\\s*ADD CONSTRAINT", "; ALTER TABLE users ADD CONSTRAINT")
                            .split(";")) s.execute(part);
            for (String table :
                    new String[] {"password_reset_challenges", "password_reset_rate_buckets"}) {
                var create =
                        Pattern.compile("CREATE TABLE " + table + " \\([\\s\\S]*?\\) ENGINE=InnoDB")
                                .matcher(source);
                assertTrue(create.find());
                s.execute(create.group().replace(" ENGINE=InnoDB", ""));
            }
            try (var rows =
                    s.executeQuery(
                            "SELECT password_hash,credential_version FROM users ORDER BY id")) {
                assertTrue(rows.next());
                assertEquals("existing-hash", rows.getString(1));
                assertEquals(0, rows.getLong(2));
                assertTrue(rows.next());
                assertNull(rows.getString(1));
                assertEquals(0, rows.getLong(2));
                assertFalse(rows.next());
            }
            s.execute(
                    "INSERT INTO password_reset_challenges(user_id,nonce,email_mac,otp_mac,expires_at,created_at,attempts,credential_version,state) VALUES(1,'nonce','"
                            + "b".repeat(64)
                            + "','"
                            + "a".repeat(64)
                            + "',TIMESTAMP '2030-01-01 00:05:00',TIMESTAMP '2030-01-01 00:00:00',0,0,'PENDING')");
            for (String invalid :
                    new String[] {
                        "UPDATE users SET credential_version=-1 WHERE id=1",
                        "UPDATE password_reset_challenges SET attempts=6",
                        "UPDATE password_reset_challenges SET state='VERIFIED'",
                        "UPDATE password_reset_challenges SET user_id=999",
                        "INSERT INTO password_reset_challenges(user_id,nonce,email_mac,otp_mac,expires_at,created_at,attempts,credential_version,state) SELECT user_id,nonce,email_mac,otp_mac,expires_at,created_at,attempts,credential_version,state FROM password_reset_challenges",
                        "INSERT INTO password_reset_rate_buckets(bucket_key,window_start,request_count,verify_count,reset_count) VALUES('key',CURRENT_TIMESTAMP,-1,0,0)"
                    }) {
                var error = assertThrows(SQLException.class, () -> s.execute(invalid));
                assertTrue(error.getSQLState().startsWith("23"));
            }
        }
    }
}
