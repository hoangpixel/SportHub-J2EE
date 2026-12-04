package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.sporthub.config.WorkflowSchemaModel.require;

final class RecurringBookingMigration {
    static final int VERSION = 26;
    static final String SCRIPT = "V26__recurring_booking.sql";
    static final String TABLE = "booking_groups";
    private static final String SHA =
            "e1539db87f9bffbcae83c5cdf02b9b3149db563a738276cdb799b813b75facc7";

    static byte[] source() {
        try (var in =
                RecurringBookingMigration.class.getResourceAsStream("/db/booking/" + SCRIPT)) {
            require(in != null);
            byte[] content = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(content)));
            return content;
        } catch (Exception failure) {
            throw new IllegalStateException("BOOKING_V26_SOURCE_IDENTITY_REQUIRED", failure);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == VERSION
                        && "26".equals(row.version())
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
        BookingAttendanceMigration.history(
                eleven, twelve, rows.subList(0, Math.min(25, rows.size())));
        if (rows.size() == VERSION) last(rows.getLast());
    }

    static void extend(TournamentResultSchemaModel expected) {
        var model =
                WorkflowSchemaModel.extension(
                        new TreeMap<>(), new String(source(), StandardCharsets.UTF_8));
        require(model.tables.keySet().equals(Set.of(TABLE, "courts", "bookings", "payments")));
        model.tables.forEach(
                (name, delta) -> {
                    var existing = expected.model.tables.putIfAbsent(name, delta);
                    if (existing == null) return;
                    delta.columns.forEach(
                            (column, shape) -> {
                                var prior = existing.columns.put(column, shape);
                                if (name.equals("payments") && column.equals("booking_id")) {
                                    require(
                                            prior != null
                                                    && !prior.nullable()
                                                    && shape.nullable()
                                                    && prior.type().equals(shape.type()));
                                } else {
                                    require(prior == null);
                                }
                            });
                    delta.keys.forEach(
                            (key, shape) -> require(existing.keys.putIfAbsent(key, shape) == null));
                    delta.fks.forEach(
                            (key, shape) -> require(existing.fks.putIfAbsent(key, shape) == null));
                    delta.checks.forEach(
                            (key, shape) ->
                                    require(existing.checks.putIfAbsent(key, shape) == null));
                });
    }
}
