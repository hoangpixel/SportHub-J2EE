package com.sporthub.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.migration.rehearsal", matches = "true")
class MigrationSafetyMysqlTest {
    private void legacyBooking(
            MigrationRehearsal run, String schema, String created, String updated, String status)
            throws Exception {
        try (var c = run.connect(schema)) {
            run.verify(c, schema);
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO users(id,username,email,status) VALUES(1,'migration-fixture','fixture@example.invalid','ACTIVE')");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO sports(id,name,default_match_duration_minutes,status,created_at) VALUES(1,'Migration fixture',60,'ACTIVE','2026-01-01')");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO venues(id,owner_id,name,address) VALUES(1,1,'Migration fixture','Synthetic address')");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO courts(id,venue_id,sport_id,name) VALUES(1,1,1,'Synthetic court')");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO time_slots(id,start_time,end_time,status) VALUES(1,'18:00','19:00','ACTIVE')");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO bookings(id,user_id,booking_code,booking_date,subtotal,discount_amount,total_amount,status,booking_type,created_at,updated_at) VALUES(1,1,'OLD-BOOKING','2026-11-01',123456.78,0,123456.78,'"
                            + status
                            + "','PRIVATE',"
                            + created
                            + ","
                            + updated
                            + ")");
            MigrationRehearsal.sql(
                    c,
                    "INSERT INTO booking_details(id,booking_id,court_id,time_slot_id,booking_date,unit_price,created_at) VALUES(1,1,1,1,'2026-11-01',123456.78,"
                            + created
                            + ")");
        }
    }

    @Test
    void unknownStatusStopsBeforeBusinessDdlAndPreservesRows() throws Exception {
        var run = new MigrationRehearsal();
        String schema = run.create("badstatus");
        run.migrate(schema, "4");
        legacyBooking(run, schema, "'2026-10-01'", "'2026-10-02'", "UNKNOWN");
        try (var c = run.connect(schema)) {
            var before =
                    MigrationRehearsal.fingerprint(
                            c, "bookings", MigrationRehearsal.columns(c, "bookings"));
            assertThrows(
                    org.flywaydb.core.api.FlywayException.class, () -> run.migrate(schema, "6"));
            assertEquals(
                    before,
                    MigrationRehearsal.fingerprint(
                            c, "bookings", MigrationRehearsal.columns(c, "bookings")));
            assertFalse(MigrationRehearsal.tables(c).contains("payments"));
        }
    }

    @Test
    void absentHistoricTimestampIsRejectedRatherThanInvented() throws Exception {
        var run = new MigrationRehearsal();
        String schema = run.create("badtime");
        run.migrate(schema, "4");
        legacyBooking(run, schema, "NULL", "NULL", "PENDING");
        assertThrows(org.flywaydb.core.api.FlywayException.class, () -> run.migrate(schema, "6"));
        try (var c = run.connect(schema)) {
            assertEquals(
                    "1",
                    MigrationRehearsal.scalar(
                            c, "SELECT COUNT(*) FROM bookings WHERE created_at IS NULL"));
            assertFalse(MigrationRehearsal.tables(c).contains("payments"));
        }
    }

    @Test
    void knownHistoricTimestampAndAmountsSurviveV4Upgrade() throws Exception {
        var run = new MigrationRehearsal();
        String schema = run.create("v4upgrade");
        run.migrate(schema, "4");
        legacyBooking(run, schema, "NULL", "'2026-10-02'", "CONFIRMED");
        run.migrate(schema, "6");
        run.migrate(schema, "6");
        try (var c = run.connect(schema)) {
            assertEquals(
                    "123456.78",
                    MigrationRehearsal.scalar(c, "SELECT total_amount FROM bookings WHERE id=1"));
            assertEquals(
                    "2026-10-02 00:00:00",
                    MigrationRehearsal.scalar(c, "SELECT created_at FROM bookings WHERE id=1"));
            assertEquals(
                    "1",
                    MigrationRehearsal.scalar(
                            c, "SELECT COUNT(*) FROM booking_details WHERE id=1 AND booking_id=1"));
        }
    }
}
