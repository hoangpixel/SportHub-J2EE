package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

final class OpenPlayMigration {
    static final String SCRIPT = "V16__open_play_booking_flow.sql";

    static byte[] source() {
        try (var in =
                OpenPlayMigration.class.getResourceAsStream("/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            byte[] bytes = in.readAllBytes();
            if (!"bd9406321a4a90808c014519f192d4b1e39c4a0ea15c7a79cd49f314b68d0f5d"
                    .equals(MembershipMigrationManifest.sha(bytes)))
                throw new IllegalStateException();
            return bytes;
        } catch (Exception e) {
            throw new IllegalStateException("V16_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        if (row.rank() != 16
                || !"16".equals(row.version())
                || !SCRIPT.equals(row.script())
                || !row.success()
                || !"SQL".equals(row.type())
                || row.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V16_HISTORY_CHANGED");
    }

    static void verify(JdbcTemplate jdbc) {
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String expected :
                java.util.List.of(
                        "open_play_sessions.existing_group_size int NO 1 -",
                        "open_play_sessions.fee_per_person_vnd bigint NO 0 -",
                        "courts.open_play_enabled tinyint(1) NO 1 -",
                        "courts.open_play_max_capacity int NO 100 -",
                        "courts.open_play_close_before_minutes int NO 0 -"))
            if (!columns.contains(expected))
                throw new IllegalStateException("Missing V16 metadata: " + expected);
    }
}
