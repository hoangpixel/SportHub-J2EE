package com.sporthub.config;

import static com.sporthub.config.WorkflowSchemaModel.require;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class BookingRefundRequestMigration {
    static final int VERSION = 28;
    static final String SCRIPT = "V28__booking_refund_requests.sql";
    static final int CURRENT_VERSION = 29;
    static final String TRANSFER_SCRIPT = "V29__booking_refund_transfer_audit.sql";
    static final String TABLE = "booking_refund_requests";
    private static final String SHA =
            "e67808e3dddc9b378bd932a109999d1dbe41bbb2cd2a4bb11998263a513a19d9";
    private static final String TRANSFER_SHA =
            "9b44b29a8172dcaa8ab949c1ba50b7cd9729074402d620cd04260cabc83ae62c";

    static byte[] source() {
        return source(SCRIPT, SHA);
    }

    static byte[] transferSource() {
        return source(TRANSFER_SCRIPT, TRANSFER_SHA);
    }

    private static byte[] source(String script, String sha) {
        try (var input = BookingRefundRequestMigration.class.getResourceAsStream("/db/booking/" + script)) {
            require(input != null);
            byte[] content = input.readAllBytes();
            require(sha.equals(MembershipMigrationManifest.sha(content)));
            return content;
        } catch (Exception failure) {
            throw new IllegalStateException("BOOKING_REFUND_SOURCE_IDENTITY_REQUIRED:" + script, failure);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(row.rank() == VERSION && "28".equals(row.version()) && SCRIPT.equals(row.script())
                && row.success() && "SQL".equals(row.type())
                && row.checksum() == MembershipMigrationManifest.checksum(
                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }

    static void history(Map<String, byte[]> eleven, byte[] twelve, List<SeasonRegistrationCandidate.Applied> rows) {
        require(rows.size() >= 24 && rows.size() <= CURRENT_VERSION);
        RecurringBookingRequestMigration.history(eleven, twelve, rows.subList(0, Math.min(27, rows.size())));
        if (rows.size() >= VERSION) last(rows.get(VERSION - 1));
        if (rows.size() == CURRENT_VERSION) lastTransfer(rows.getLast());
    }

    static void lastTransfer(SeasonRegistrationCandidate.Applied row) {
        require(row.rank() == CURRENT_VERSION && "29".equals(row.version()) && TRANSFER_SCRIPT.equals(row.script())
                && row.success() && "SQL".equals(row.type())
                && row.checksum() == MembershipMigrationManifest.checksum(
                        TRANSFER_SCRIPT, new String(transferSource(), StandardCharsets.UTF_8)));
    }

    static void extend(TournamentResultSchemaModel expected, int version) {
        String sql = new String(source(), StandardCharsets.UTF_8);
        if (version >= CURRENT_VERSION) sql += "\n" + new String(transferSource(), StandardCharsets.UTF_8);
        var model = WorkflowSchemaModel.extension(new TreeMap<>(), sql);
        require(model.tables.size() == 1 && model.tables.containsKey(TABLE));
        require(expected.model.tables.putIfAbsent(TABLE, model.tables.get(TABLE)) == null);
    }
}
