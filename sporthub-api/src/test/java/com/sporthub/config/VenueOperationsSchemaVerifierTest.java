package com.sporthub.config;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.mockito.ArgumentMatchers;

import static com.sporthub.config.VenueOperationsSchemaVerifier.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;

class VenueOperationsSchemaVerifierTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final List<String> columns = new ArrayList<>(EXPECTED_COLUMNS.lines().toList());
    private final List<String> keys = new ArrayList<>(EXPECTED_FOREIGN_KEYS.lines().toList());
    private final List<String> indexes = new ArrayList<>(EXPECTED_INDEXES.lines().toList());
    private final List<String> expressions =
            new ArrayList<>(
                    EXPECTED_EXPRESSIONS
                            .lines()
                            .map(
                                    line -> {
                                        var parts = line.split(" ", 2);
                                        return parts[0]
                                                + " "
                                                + WorkflowSqlExpression.normalize(parts[1]);
                                    })
                            .toList());

    @BeforeEach
    void installMetadata() {
        when(jdbc.queryForList(COLUMNS, String.class)).thenReturn(columns);
        when(jdbc.queryForList(FOREIGN_KEYS, String.class)).thenReturn(keys);
        when(jdbc.queryForList(INDEXES, String.class)).thenReturn(indexes);
        when(jdbc.query(eq(EXPRESSIONS), ArgumentMatchers.<RowMapper<String>>any()))
                .thenReturn(expressions);
    }

    @Test
    void acceptsV15Metadata() {
        assertDoesNotThrow(() -> verify(jdbc));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "platform_payments unique provider_ref",
                "staff_salary_payments unique external_ref",
                "owner_staff_contracts unique active_staff_id",
                "support_contact_grants unique operator_id,customer_id,grant_scope_key"
            })
    void rejectsMissingUniqueIndex(String index) {
        assertTrue(indexes.remove(index));
        assertThrows(IllegalStateException.class, () -> verify(jdbc));
    }

    @Test
    void rejectsObsoleteSupportUniqueness() {
        indexes.add("support_contact_grants unique operator_id,customer_id");
        assertThrows(IllegalStateException.class, () -> verify(jdbc));
    }

    @Test
    void rejectsWrongStaffContractReference() {
        assertTrue(
                keys.remove("venue_staff_assignments.staff_contract_id owner_staff_contracts.id"));
        keys.add("venue_staff_assignments.staff_contract_id owner_platform_contracts.id");
        assertThrows(IllegalStateException.class, () -> verify(jdbc));
    }

    @Test
    void rejectsWrongPaymentPrecision() {
        assertTrue(columns.remove("platform_payments.amount decimal(18,2) NO - -"));
        columns.add("platform_payments.amount decimal(10,2) NO - -");
        assertThrows(IllegalStateException.class, () -> verify(jdbc));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "support_contact_grants.grant_scope_key",
                "owner_staff_contracts.active_staff_id",
                "owner_staff_contracts",
                "platform_plans",
                "owner_platform_contracts"
            })
    void rejectsMissingGeneratedOrCheckExpression(String subject) {
        assertTrue(expressions.removeIf(entry -> entry.startsWith(subject + " ")));
        assertThrows(IllegalStateException.class, () -> verify(jdbc));
    }
}
