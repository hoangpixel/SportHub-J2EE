package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

final class OpenPlayManagementMigration {
    static final String SCRIPT = "V17__open_play_management.sql";

    static byte[] source() {
        try (var in =
                OpenPlayManagementMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            byte[] bytes = in.readAllBytes();
            if (!"ea6a605094ba39bb9f02ac209da146df5aaa6710726ed9c38483a2220deba76a"
                    .equals(MembershipMigrationManifest.sha(bytes)))
                throw new IllegalStateException();
            return bytes;
        } catch (Exception e) {
            throw new IllegalStateException("V17_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        if (row.rank() != 17
                || !"17".equals(row.version())
                || !SCRIPT.equals(row.script())
                || !row.success()
                || !"SQL".equals(row.type())
                || row.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V17_HISTORY_CHANGED");
    }

    static void verify(JdbcTemplate jdbc) {
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String expected :
                java.util.List.of(
                        "open_play_sessions.closed_at datetime(6) YES - -",
                        "open_play_sessions.closed_by bigint YES - -",
                        "open_play_sessions.closed_reason varchar(500) YES - -"))
            if (!columns.contains(expected))
                throw new IllegalStateException("Missing V17 metadata: " + expected);
        if (!jdbc.queryForList(VenueOperationsSchemaVerifier.FOREIGN_KEYS, String.class)
                .contains("open_play_sessions.closed_by users.id"))
            throw new IllegalStateException("Missing V17 close actor FK");
    }
}
