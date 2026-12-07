package com.sporthub.config;

import static com.sporthub.config.WorkflowSchemaModel.require;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class BookingRefundRequestMigration {
    static final int VERSION = 28;
    static final String SCRIPT = "V28__booking_refund_requests.sql";
    static final String TABLE = "booking_refund_requests";
    private static final String SHA =
            "e67808e3dddc9b378bd932a109999d1dbe41bbb2cd2a4bb11998263a513a19d9";

    static byte[] source() {
        try (var input = BookingRefundRequestMigration.class.getResourceAsStream("/db/booking/" + SCRIPT)) {
            require(input != null);
            byte[] content = input.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(content)));
            return content;
        } catch (Exception failure) {
            throw new IllegalStateException("BOOKING_V28_SOURCE_IDENTITY_REQUIRED", failure);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(row.rank() == VERSION && "28".equals(row.version()) && SCRIPT.equals(row.script())
                && row.success() && "SQL".equals(row.type())
                && row.checksum() == MembershipMigrationManifest.checksum(
                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }

    static void history(Map<String, byte[]> eleven, byte[] twelve, List<SeasonRegistrationCandidate.Applied> rows) {
        require(rows.size() >= 24 && rows.size() <= VERSION);
        RecurringBookingRequestMigration.history(eleven, twelve, rows.subList(0, Math.min(27, rows.size())));
        if (rows.size() == VERSION) last(rows.getLast());
    }

    static void extend(TournamentResultSchemaModel expected) {
        var model = WorkflowSchemaModel.extension(new TreeMap<>(), new String(source(), StandardCharsets.UTF_8));
        require(model.tables.size() == 1 && model.tables.containsKey(TABLE));
        require(expected.model.tables.putIfAbsent(TABLE, model.tables.get(TABLE)) == null);
    }
}
