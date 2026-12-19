package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;

final class ContractPaymentsMigration {
    static final String SCRIPT = "V20__contract_payments.sql";

    static byte[] source() {
        try (var in =
                ContractPaymentsMigration.class.getResourceAsStream(
                        "/db/venue-operations/" + SCRIPT)) {
            if (in == null) throw new IllegalStateException();
            var b = in.readAllBytes();
            if (!"b43843652166b66c951d48e0c6d84b92c3e66bfdb48d5077fe6206aa251de03b"
                    .equals(MembershipMigrationManifest.sha(b))) throw new IllegalStateException();
            return b;
        } catch (Exception e) {
            throw new IllegalStateException("V20_SOURCE_IDENTITY_REQUIRED", e);
        }
    }

    static void last(SeasonRegistrationCandidate.Applied r) {
        if (r.rank() != 20
                || !"20".equals(r.version())
                || !SCRIPT.equals(r.script())
                || !r.success()
                || !"SQL".equals(r.type())
                || r.checksum()
                        != MembershipMigrationManifest.checksum(
                                SCRIPT, new String(source(), StandardCharsets.UTF_8)))
            throw new IllegalStateException("V20_HISTORY_CHANGED");
    }

    static void verify(JdbcTemplate jdbc) {
        var cols = jdbc.queryForList(VenueOperationsSchemaVerifier.COLUMNS, String.class);
        for (String c :
                java.util.List.of(
                        "platform_invoices.due_at datetime(6) YES - -",
                        "platform_invoices.transfer_reference varchar(40) YES - -",
                        "platform_invoices.bank_account varchar(34) YES - -",
                        "platform_invoices.bank_bin varchar(6) YES - -",
                        "platform_invoices.bank_holder varchar(150) YES - -",
                        "platform_invoices.qr_issued_at datetime(6) YES - -",
                        "owner_staff_contracts.owner_activated_at datetime(6) YES - -",
                        "owner_platform_contracts.plan_name_snapshot varchar(150) YES - -",
                        "owner_platform_contracts.rejected_by bigint YES - -",
                        "owner_platform_contracts.rejected_at datetime(6) YES - -",
                        "owner_platform_contracts.terminated_by bigint YES - -",
                        "owner_platform_contracts.terminated_at datetime(6) YES - -",
                        "contract_receiving_accounts.bank_bin varchar(6) NO - -",
                        "contract_receiving_accounts.account_number varchar(34) NO - -",
                        "contract_receiving_accounts.account_holder varchar(150) NO - -",
                        "contract_receiving_accounts.updated_at datetime(6) NO - -"))
            if (!cols.contains(c)) throw new IllegalStateException("V20_METADATA_CHANGED:" + c);
        var indexes = jdbc.queryForList(VenueOperationsSchemaVerifier.INDEXES, String.class);
        if (!indexes.contains("platform_invoices unique transfer_reference")
                || !indexes.contains("contract_receiving_accounts primary user_id")
                || !jdbc.queryForList(VenueOperationsSchemaVerifier.FOREIGN_KEYS, String.class)
                        .contains("contract_receiving_accounts.user_id users.id"))
            throw new IllegalStateException("V20_KEYS_REQUIRED");
    }
}
