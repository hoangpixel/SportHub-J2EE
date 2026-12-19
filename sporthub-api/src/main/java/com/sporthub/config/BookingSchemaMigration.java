package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.sporthub.config.WorkflowSchemaModel.require;

final class BookingSchemaMigration {
    static final String SCRIPT = "V24__booking_payment_voucher_review_payos.sql";
    static final String SHA = "3b670b6a09aafe697405e1a4371b602a4cf6989d8d5a02fbcef049951627e002";
    static final Set<String> TABLES =
            Set.of("vouchers", "payments", "reviews", "voucher_usages", "payos_webhook_events");

    static byte[] source() {
        try (var in = BookingSchemaMigration.class.getResourceAsStream("/db/booking/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("BOOKING_V24_SOURCE_IDENTITY_REQUIRED", invalid);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == 24
                        && "24".equals(row.version())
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
            List<SeasonRegistrationCandidate.Applied> facts) {
        require(facts.size() == 24);
        VenueBatchMigration.history(eleven, twelve, facts.subList(0, 23));
        last(facts.getLast());
    }

    static WorkflowSchemaModel model() {

        String sql =
                new String(source(), StandardCharsets.UTF_8)
                        .replaceAll(
                                "(REFERENCES \\w+\\([^)]*\\))",
                                "$1 ON UPDATE RESTRICT ON DELETE RESTRICT");
        var model = WorkflowSchemaModel.extension(new TreeMap<>(), sql);

        model.tables
                .values()
                .forEach(
                        t ->
                                t.columns.replaceAll(
                                        (name, c) -> {
                                            if (!c.type().startsWith("decimal(")
                                                    || c.defaultValue() == null) return c;
                                            int scale =
                                                    Integer.parseInt(
                                                            c.type()
                                                                    .substring(
                                                                            c.type().indexOf(',')
                                                                                    + 1,
                                                                            c.type().length() - 1));
                                            return new WorkflowSchemaModel.Column(
                                                    c.type(),
                                                    c.nullable(),
                                                    c.extra(),
                                                    c.collation(),
                                                    new java.math.BigDecimal(c.defaultValue())
                                                            .setScale(scale)
                                                            .toPlainString(),
                                                    c.generated());
                                        }));
        var detail = new WorkflowSchemaModel.Table(false);
        detail.keys.put(
                "idx_booking_detail_occupancy",
                new WorkflowSchemaModel.Key(
                        List.of("court_id", "booking_date", "time_slot_id"), false));
        model.tables.put("booking_details", detail);
        require(
                model.tables
                        .keySet()
                        .equals(
                                new HashSet<>(
                                        List.of(
                                                "vouchers",
                                                "payments",
                                                "reviews",
                                                "voucher_usages",
                                                "payos_webhook_events",
                                                "bookings",
                                                "booking_details"))));
        return model;
    }

    static boolean defaultForeignKey(String name) {
        return Set.of(
                        "fk_vouchers_created_by",
                        "fk_bookings_voucher",
                        "fk_payments_booking",
                        "fk_payments_user",
                        "fk_reviews_booking",
                        "fk_reviews_court",
                        "fk_reviews_user",
                        "fk_voucher_usages_voucher",
                        "fk_voucher_usages_user",
                        "fk_voucher_usages_booking")
                .contains(name);
    }

    static void extend(TournamentResultSchemaModel expected) {
        model().tables
                .forEach(
                        (name, table) -> {
                            require(!expected.model.tables.containsKey(name));
                            expected.model.tables.put(name, table);
                        });
    }
}
