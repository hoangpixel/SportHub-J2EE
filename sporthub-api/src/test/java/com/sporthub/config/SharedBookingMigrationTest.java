package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class SharedBookingMigrationTest {
    static MockEnvironment environment() {
        return new MockEnvironment()
                .withProperty("DB_AUTO_MIGRATE_V15", "true")
                .withProperty("sporthub.batch.enabled", "true");
    }

    @Test
    void exactSharedHistoryRetainsTeamScriptsAndRejectsWrongLineagesAndChecksums() {
        var sources = DevelopmentV13Bootstrap.sources(environment());
        assertEquals(30, sources.size());
        assertFalse(sources.containsKey(BatchSchemaVerifier.SCRIPT));
        assertArrayEquals(VenueMigration.source(), sources.get(VenueMigration.SCRIPT));
        assertArrayEquals(BatchSchemaVerifier.source(), sources.get(VenueBatchMigration.SCRIPT));
        assertArrayEquals(BookingRefundRequestMigration.source(), sources.get(BookingRefundRequestMigration.SCRIPT));
        var rows = new ArrayList<SeasonRegistrationCandidate.Applied>();
        sources.forEach(
                (script, bytes) -> {
                    int n = rows.size() + 1;
                    rows.add(
                            new SeasonRegistrationCandidate.Applied(
                                    n,
                                    "" + n,
                                    script,
                                    MembershipMigrationManifest.checksum(
                                            script, new String(bytes, StandardCharsets.UTF_8)),
                                    true,
                                    "SQL"));
                });
        for (int size : List.of(0, 14, 15, 22, 23, 24, 25, 26, 27, 28, 29, 30))
            assertDoesNotThrow(
                    () -> DevelopmentV13Bootstrap.history(sources, rows.subList(0, size)));
        var refund = rows.get(27);
        rows.set(
                27,
                new SeasonRegistrationCandidate.Applied(
                        28, "28", refund.script(), refund.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, rows));
        rows.set(27, refund);
        var attendance = rows.get(24);
        rows.set(
                24,
                new SeasonRegistrationCandidate.Applied(
                        25, "25", attendance.script(), attendance.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, rows));
        rows.set(24, attendance);
        var original = rows.get(23);
        rows.set(
                23,
                new SeasonRegistrationCandidate.Applied(
                        24, "24", original.script(), original.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, rows));
        rows.set(23, original);
        rows.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", BatchSchemaVerifier.SCRIPT, 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, rows));
    }

    @Test
    void attendanceMetadataHasOneRecordPerSessionAndAuditedOperators() {
        var source = new String(BookingAttendanceMigration.source(), StandardCharsets.UTF_8);
        var table =
                WorkflowSchemaModel.extension(new TreeMap<>(), source)
                        .tables
                        .get(BookingAttendanceMigration.TABLE);
        assertEquals(List.of("booking_detail_id"), table.keys.get("PRIMARY").columns());
        assertEquals(4, table.fks.size());
    }

    @Test
    void exactFinancialMetadataIncludesEnumsPrecisionForeignKeysAndOccupancy() {
        var model = BookingSchemaMigration.model();
        assertTrue(model.tables.get("payments").exact);
        assertEquals("decimal(12,2)", model.tables.get("payments").columns.get("amount").type());
        assertEquals(
                "enum('pending','confirmed','completed','cancelled','expired')",
                model.tables.get("bookings").columns.get("status").type());
        assertFalse(model.tables.get("bookings").columns.get("created_at").nullable());
        assertEquals(
                List.of("court_id", "booking_date", "time_slot_id"),
                model.tables
                        .get("booking_details")
                        .keys
                        .get("idx_booking_detail_occupancy")
                        .columns());
        assertEquals(10, model.tables.values().stream().mapToInt(t -> t.fks.size()).sum());
    }
}
