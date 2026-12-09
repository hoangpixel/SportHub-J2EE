package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

public final class TournamentOperationsMigration {
    static final String TABLE = "tournament_operation_events";
    static final java.util.Set<String> TRIGGERS =
            java.util.Set.of("tr_tournament_operation_update", "tr_tournament_operation_delete");
    static final String SCRIPT = "V18__tournament_operations.sql";

    static byte[] source() {
        try (var in =
                TournamentOperationsMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            var bytes = in.readAllBytes();
            if (!"ca1011b71b3c484f618accf683717294eb8f71e65de65e83fac8d9ff1c8e1a3c"
                    .equals(MembershipMigrationManifest.sha(bytes)))
                throw new IllegalStateException();
            return bytes;
        } catch (Exception e) {
            throw new IllegalStateException("V18_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        if (row.rank() != 18
                || !"18".equals(row.version())
                || !SCRIPT.equals(row.script())
                || !row.success()
                || !"SQL".equals(row.type())
                || row.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V18_HISTORY_CHANGED");
    }

    public static void verify(JdbcTemplate jdbc) {
        verify(jdbc, false);
    }

    public static void verify(JdbcTemplate jdbc, boolean cloudRuntime) {
        var history = DevelopmentAutoMigration.history(jdbc);
        if (history.size() < 18 || history.size() > BookingRefundRequestMigration.CURRENT_VERSION)
            throw new IllegalStateException("V18_REQUIRED");
        last(history.get(17));
        if (history.size() >= 19) OpenPlayDirectGuestsMigration.last(history.get(18));
        if (history.size() >= 20) ContractPaymentsMigration.last(history.get(19));
        if (history.size() >= 21) SalaryReceiptMigration.last(history.get(20));
        if (history.size() >= 22) TournamentImageMigration.last(history.get(21));
        if (history.size() >= 23) VenueBatchMigration.last(history.get(22));
        if (history.size() >= 24)
            BookingRefundRequestMigration.history(
                    RuntimeMigrationSelection.sources(),
                    RuntimeMigrationSelection.repositorySources()
                            .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    history);
        var columns = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String expected :
                java.util.List.of(
                        "tournament_operation_events.reason varchar(500) NO - -",
                        "tournament_operation_events.revision bigint NO - -",
                        "tournament_operation_events.occurred_at datetime(6) NO - -"))
            if (!columns.contains(expected))
                throw new IllegalStateException("V18_METADATA_CHANGED");
        verifyTriggers(sql -> jdbc.queryForList(cloudRuntime ? CloudRuntime.metadataSql(sql) : sql));
    }

    static void verifyTriggers(
            java.util.function.Function<String, java.util.List<java.util.Map<String, Object>>>
                    query) {
        var rows =
                query.apply(
                        "SELECT TRIGGER_NAME,EVENT_MANIPULATION,ACTION_TIMING,ACTION_STATEMENT FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='tournament_operation_events'");
        if (rows.size() != 2
                || !rows.stream()
                        .map(r -> WorkflowSchemaVerifier.text(r, "TRIGGER_NAME"))
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(TRIGGERS))
            throw new IllegalStateException("V18_AUDIT_GUARDS_REQUIRED");
        var pattern =
                java.util.regex.Pattern.compile(
                                "(?s)CREATE TRIGGER (\\w+) BEFORE (UPDATE|DELETE) ON tournament_operation_events FOR EACH ROW\\s*(.*?)\\$\\$")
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
                throw new IllegalStateException("V18_AUDIT_GUARD_BODY_CHANGED");
        }
        if (count != 2) throw new IllegalStateException("V18_SOURCE_TRIGGER_INVENTORY_CHANGED");
    }
}
