package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class SalaryReceiptMigrationTest {
    @Test
    void authenticV20UpgradesOnlyToPinnedV21() {
        var env = new MockEnvironment().withProperty("DB_AUTO_MIGRATE_V15", "true");
        var sources = DevelopmentV13Bootstrap.sources(env);
        assertEquals(22, sources.size());
        var history = new ArrayList<SeasonRegistrationCandidate.Applied>();
        for (var entry : sources.entrySet()) {
            int n = history.size() + 1;
            history.add(
                    new SeasonRegistrationCandidate.Applied(
                            n,
                            Integer.toString(n),
                            entry.getKey(),
                            MembershipMigrationManifest.checksum(
                                    entry.getKey(),
                                    new String(entry.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, history.subList(0, 20)));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(sources, history));
        var last = history.removeLast();
        history.add(
                new SeasonRegistrationCandidate.Applied(
                        21, "21", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.history(sources, history));
        String sql = new String(SalaryReceiptMigration.source(), StandardCharsets.UTF_8);
        assertTrue(sql.contains("uq_salary_receipt_state"));
        assertEquals(2, sql.lines().filter(x -> x.startsWith("CREATE TRIGGER")).count());
        assertFalse(sql.contains("UPDATE staff_salary_payments"));
    }
}
