package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static com.sporthub.config.WorkflowSchemaModel.require;

final class VenueMigration {
    static final String SCRIPT = "V15__venue_operations.sql";
    static final String SHA = "620de63704058735e26ce3b8525f2631b8d57c27143269a03ebf7f1b78fb9c8e";
    static final Set<String> TABLES =
            Set.of(
                    "open_play_sessions",
                    "booking_participants",
                    "platform_plans",
                    "owner_platform_contracts",
                    "platform_invoices",
                    "platform_payments",
                    "owner_staff_contracts",
                    "staff_payroll_periods",
                    "staff_salary_payments");

    private VenueMigration() {}

    static byte[] source() {
        try (var in = VenueMigration.class.getResourceAsStream("/db/venue-operations/" + SCRIPT)) {
            require(in != null);
            byte[] bytes = in.readAllBytes();
            require(SHA.equals(MembershipMigrationManifest.sha(bytes)));
            return bytes;
        } catch (Exception invalid) {
            throw new IllegalStateException("V15_SOURCE_IDENTITY_REQUIRED", invalid);
        }
    }

    static void history(
            Map<String, byte[]> eleven,
            byte[] twelve,
            List<SeasonRegistrationCandidate.Applied> rows) {
        require(rows.size() >= 15 && rows.size() <= 22);
        SeasonTimeSchemaVerifier.history(eleven, twelve, rows.subList(0, 14));
        last(rows.get(14));
        if (rows.size() >= 16) OpenPlayMigration.last(rows.get(15));
        if (rows.size() >= 17) OpenPlayManagementMigration.last(rows.get(16));
        if (rows.size() >= 18) TournamentOperationsMigration.last(rows.get(17));
        if (rows.size() >= 19) OpenPlayDirectGuestsMigration.last(rows.get(18));
        if (rows.size() >= 20) ContractPaymentsMigration.last(rows.get(19));
        if (rows.size() >= 21) SalaryReceiptMigration.last(rows.get(20));
        if (rows.size() == 22) TournamentImageMigration.last(rows.get(21));
    }

    static void last(SeasonRegistrationCandidate.Applied row) {
        require(
                row.rank() == 15
                        && "15".equals(row.version())
                        && SCRIPT.equals(row.script())
                        && row.success()
                        && "SQL".equals(row.type())
                        && row.checksum()
                                == MembershipMigrationManifest.checksum(
                                        SCRIPT, new String(source(), StandardCharsets.UTF_8)));
    }
}
