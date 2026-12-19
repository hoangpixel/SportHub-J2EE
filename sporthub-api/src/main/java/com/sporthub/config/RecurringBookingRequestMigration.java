package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.sporthub.config.WorkflowSchemaModel.require;

final class RecurringBookingRequestMigration {
    static final int VERSION = 27;
    static final String SCRIPT = "V27__recurring_booking_requests.sql";
    static final String TABLE = "recurring_booking_requests";
    private static final String SHA =
            "8d0aaf7aab14d4392c1e446c4648c266d1f25f5fc2366341f858cdff13c7e5ca";

    static byte[] source() {
        try (var in =
                RecurringBookingRequestMigration.class.getResourceAsStream(
                        "/db/booking/" + SCRIPT)) {
            require(in != null);
            byte[] content = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(content)));
            return content;
        } catch (Exception failure) {
            throw new IllegalStateException("BOOKING_V27_SOURCE_IDENTITY_REQUIRED", failure);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == VERSION
                        && "27".equals(row.version())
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
        require(rows.size() >= 24 && rows.size() <= VERSION);
        RecurringBookingMigration.history(
                eleven, twelve, rows.subList(0, Math.min(26, rows.size())));
        if (rows.size() == VERSION) last(rows.getLast());
    }

    static void extend(TournamentResultSchemaModel expected) {
        var model =
                WorkflowSchemaModel.extension(
                        new TreeMap<>(), new String(source(), StandardCharsets.UTF_8));
        require(model.tables.size() == 1 && model.tables.containsKey(TABLE));
        require(expected.model.tables.putIfAbsent(TABLE, model.tables.get(TABLE)) == null);
    }
}
