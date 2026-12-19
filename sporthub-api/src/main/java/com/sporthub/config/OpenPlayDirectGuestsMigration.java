package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

final class OpenPlayDirectGuestsMigration {
    static final String SCRIPT = "V19__open_play_direct_guests.sql";
    static final String TABLE = "open_play_direct_guests";

    static byte[] source() {
        try (var in =
                OpenPlayDirectGuestsMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            var bytes = in.readAllBytes();
            if (!"5e6da7782f31a88c43fe6c2c206686a97f7effc9b6d61439acfd96fafba97d60"
                    .equals(MembershipMigrationManifest.sha(bytes)))
                throw new IllegalStateException();
            return bytes;
        } catch (Exception e) {
            throw new IllegalStateException("V19_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        if (row.rank() != 19
                || !"19".equals(row.version())
                || !SCRIPT.equals(row.script())
                || !row.success()
                || !"SQL".equals(row.type())
                || row.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V19_HISTORY_CHANGED");
    }

    static void verify(JdbcTemplate jdbc) {
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String c :
                java.util.List.of(
                        "open_play_direct_guests.phone varchar(20) NO - -",
                        "open_play_direct_guests.name varchar(100) NO - -",
                        "open_play_direct_guests.added_at datetime(6) NO - -",
                        "open_play_direct_guests.removed_at datetime(6) YES - -",
                        "open_play_direct_guests.active_phone varchar(20) YES - STORED GENERATED"))
            if (!columns.contains(c)) throw new IllegalStateException("V19_METADATA_CHANGED:" + c);
        var keys =
                jdbc.queryForList(
                        "SELECT INDEX_NAME,GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='open_play_direct_guests' AND NON_UNIQUE=0 GROUP BY INDEX_NAME");
        var actual = new java.util.HashMap<String, String>();
        keys.forEach(
                k ->
                        actual.put(
                                WorkflowSchemaVerifier.text(k, "INDEX_NAME"),
                                WorkflowSchemaVerifier.text(k, "cols")));
        if (!actual.equals(
                java.util.Map.of(
                        "PRIMARY",
                        "id",
                        "uq_op_guest_command",
                        "command_id",
                        "uq_op_guest_active_phone",
                        "session_id,active_phone")))
            throw new IllegalStateException("V19_UNIQUE_KEYS_REQUIRED");
        var fks = jdbc.queryForList(VenueOperationsSchemaVerifier.FOREIGN_KEYS, String.class);
        for (String fk :
                java.util.List.of(
                        "open_play_direct_guests.session_id open_play_sessions.id",
                        "open_play_direct_guests.added_by users.id",
                        "open_play_direct_guests.removed_by users.id"))
            if (!fks.contains(fk)) throw new IllegalStateException("V19_FOREIGN_KEY_REQUIRED");
    }
}
