package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.sporthub.config.WorkflowSchemaModel.require;

final class BookingAttendanceMigration {
    static final String SCRIPT = "V25__booking_attendance.sql";
    static final String TABLE = "booking_attendance";
    private static final String SHA =
            "d8b95294265c92a933573931a23ed1f1be0cc3b92a12123602ea6b62f30ac6ad";

    static byte[] source() {
        try (var in =
                BookingAttendanceMigration.class.getResourceAsStream("/db/booking/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            return bytes;
        } catch (Exception failure) {
            throw new IllegalStateException("BOOKING_V25_SOURCE_IDENTITY_REQUIRED", failure);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == 25
                        && "25".equals(row.version())
                        && SCRIPT.equals(row.script())
                        && row.success()
                        && "SQL".equals(row.type())
                        && row.checksum()
                                == MembershipMigrationManifest.checksum(
                                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> rows) {
        require(rows.size() == 24 || rows.size() == 25);
        BookingSchemaMigration.history(eleven, twelve, rows.subList(0, 24));
        if (rows.size() == 25) last(rows.getLast());
    }

    static void extend(TournamentResultSchemaModel expected) {
        var model =
                WorkflowSchemaModel.extension(
                        new TreeMap<>(), new String(source(), StandardCharsets.UTF_8));
        require(model.tables.size() == 1 && model.tables.containsKey(TABLE));
        require(expected.model.tables.putIfAbsent(TABLE, model.tables.get(TABLE)) == null);
    }
}
