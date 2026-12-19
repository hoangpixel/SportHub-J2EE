package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

final class SalaryReceiptMigration {
    static final String SCRIPT = "V21__staff_salary_receipts.sql";
    static final String TABLE = "staff_salary_receipt_events";
    static final java.util.Set<String> TRIGGERS =
            java.util.Set.of("tr_salary_receipt_update", "tr_salary_receipt_delete");

    static byte[] source() {
        try (var in =
                SalaryReceiptMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            var b = in.readAllBytes();
            if (!"107a38ed73b1f43ddeb81ed227d50f0b02ebefac08c58e8bc02afa9c932e2875"
                    .equals(MembershipMigrationManifest.sha(b))) throw new IllegalStateException();
            return b;
        } catch (Exception e) {
            throw new IllegalStateException("V21_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied r) {
        if (r.rank() != 21
                || !"21".equals(r.version())
                || !SCRIPT.equals(r.script())
                || !r.success()
                || !"SQL".equals(r.type())
                || r.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V21_HISTORY_CHANGED");
    }

    static void verify(JdbcTemplate jdbc) {
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String c :
                java.util.List.of(
                        "staff_salary_receipt_events.id bigint NO - auto_increment",
                        "staff_salary_receipt_events.payment_id bigint NO - -",
                        "staff_salary_receipt_events.staff_user_id bigint NO - -",
                        "staff_salary_receipt_events.status varchar(12) NO - -",
                        "staff_salary_receipt_events.note varchar(500) NO - -",
                        "staff_salary_receipt_events.occurred_at datetime(6) NO - -"))
            if (!columns.contains(c)) throw new IllegalStateException("V21_METADATA_CHANGED:" + c);
        var keys = jdbc.queryForList(VenueOperationsSchemaVerifier.INDEXES, String.class);
        if (!keys.contains("staff_salary_receipt_events unique payment_id,status")
                || !keys.contains("staff_salary_receipt_events primary id"))
            throw new IllegalStateException("V21_KEYS_REQUIRED");
        var fks = jdbc.queryForList(VenueOperationsSchemaVerifier.FOREIGN_KEYS, String.class);
        for (String fk :
                java.util.List.of(
                        "staff_salary_receipt_events.payment_id staff_salary_payments.id",
                        "staff_salary_receipt_events.staff_user_id users.id"))
            if (!fks.contains(fk)) throw new IllegalStateException("V21_FOREIGN_KEYS_REQUIRED");
        var checks =
                jdbc.queryForList(
                        "SELECT c.CHECK_CLAUSE FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c USING(CONSTRAINT_SCHEMA,CONSTRAINT_NAME) WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.TABLE_NAME='staff_salary_receipt_events' AND t.CONSTRAINT_TYPE='CHECK' AND t.ENFORCED='YES'",
                        String.class);
        for (String expected :
                java.util.List.of(
                        "status IN ('CONFIRMED','DISPUTED')",
                        "status='CONFIRMED' OR CHAR_LENGTH(TRIM(note))>0"))
            if (checks.stream()
                    .noneMatch(
                            x ->
                                    WorkflowSqlExpression.normalize(x)
                                            .equals(WorkflowSqlExpression.normalize(expected))))
                throw new IllegalStateException("V21_CHECK_REQUIRED");
        verifyTriggers(jdbc::queryForList);
    }

    static void verifyTriggers(
            java.util.function.Function<String, java.util.List<java.util.Map<String, Object>>>
                    query) {
        var rows =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_MANIPULATION,ACTION_TIMING,ACTION_STATEMENT FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='staff_salary_receipt_events'");
        if (rows.size() != 2
                || !rows.stream()
                        .map(r -> WorkflowSchemaVerifier.text(r, "TRIGGER_NAME"))
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(TRIGGERS))
            throw new IllegalStateException("V21_AUDIT_GUARDS_REQUIRED");
        var pattern =
                java.util.regex.Pattern.compile(
                                "(?s)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON staff_salary_receipt_events FOR EACH ROW\\s*(.*?)\\$\\$")
                        .matcher(new String(source(), StandardCharsets.UTF_8));
        int count = 0;
        while (pattern.find()) {
            count++;
            String name = pattern.group(1);
            var row =
                    rows.stream()
                            .filter(
                                    r ->
                                            name.equals(
                                                    WorkflowSchemaVerifier.text(r, "TRIGGER_NAME")))
                            .findFirst()
                            .orElseThrow();
            if (!"BEFORE".equals(WorkflowSchemaVerifier.text(row, "ACTION_TIMING"))
                    || !pattern.group(2)
                            .equals(WorkflowSchemaVerifier.text(row, "EVENT_MANIPULATION"))
                    || !MembershipSchemaVerifier.canonical(pattern.group(3))
                            .equals(
                                    MembershipSchemaVerifier.canonical(
                                            WorkflowSchemaVerifier.text(row, "ACTION_STATEMENT"))))
                throw new IllegalStateException("V21_AUDIT_GUARD_BODY_CHANGED");
        }
        if (count != 2) throw new IllegalStateException("V21_SOURCE_TRIGGER_INVENTORY_CHANGED");
    }
}
