package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorkflowTriggerInventoryTest {
    static String source(int version) throws Exception {
        return Files.readString(
                Path.of(
                        "../docs/database/drafts/season-registration-v2/"
                                + (version == 8
                                        ? "V8__season_enrollment_workflow"
                                        : "V9__registration_approval_workflow")
                                + ".READY-FOR-REVIEW.sql"));
    }

    @Test
    void canonicalInventoryCoversEveryApprovedProtection() throws Exception {
        var v9 = WorkflowTriggerInventory.read(source(9));
        assertEquals(29, v9.size());
        Map<String, Set<String>> expected =
                Map.ofEntries(
                        Map.entry(
                                "tournament_registration_nominations",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_approved_rosters",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_approved_players",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry("registration_workflow_commands", Set.of("UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_registration_requests",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_season_bindings", Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry("tournament_registration_closures", Set.of("UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_official_entries",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry(
                                "tournament_materialization_receipts",
                                Set.of("INSERT", "UPDATE", "DELETE")),
                        Map.entry("tournament_teams", Set.of("UPDATE", "DELETE")),
                        Map.entry("rank_seasons", Set.of("UPDATE")),
                        Map.entry("tournaments", Set.of("UPDATE")));
        assertEquals(
                expected.keySet(),
                v9.stream()
                        .map(WorkflowTriggerInventory.Trigger::table)
                        .collect(java.util.stream.Collectors.toSet()));
        for (var entry : expected.entrySet())
            assertEquals(
                    entry.getValue(),
                    v9.stream()
                            .filter(t -> t.table().equals(entry.getKey()))
                            .map(WorkflowTriggerInventory.Trigger::event)
                            .collect(java.util.stream.Collectors.toSet()));
        assertTrue(v9.stream().allMatch(t -> t.timing().equals("BEFORE")));
        assertEquals(37, WorkflowTriggerInventory.verify(source(8), source(9)).size());
        String review =
                v9.stream()
                        .filter(t -> t.name().equals("tr_v2_request_review"))
                        .findFirst()
                        .orElseThrow()
                        .body();
        assertTrue(review.contains("OLD.id<>NEW.id"));
        assertTrue(review.contains("h.capture_state='FROZEN'"));
        assertTrue(review.contains("NEW.nomination_version<>OLD.nomination_version"));
    }

    @Test
    void duplicateNamesRejectedEvenWithoutFingerprintCheck() throws Exception {
        String v9 = source(9);
        String duplicate =
                "\nDELIMITER $$\nCREATE TRIGGER tr_v2_nomination_insert BEFORE INSERT ON tournament_registration_nominations FOR EACH ROW\nBEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='counterfeit'; END$$\nDELIMITER ;\n";
        var error =
                assertThrows(
                        IllegalStateException.class,
                        () -> WorkflowTriggerInventory.verify(source(8), v9 + duplicate));
        assertEquals("DUPLICATE_WORKFLOW_TRIGGER", error.getMessage());
    }

    @Test
    void missingCanonicalTriggerRejectedEvenWhenRemainingStatementsComplete() throws Exception {
        String v9 =
                source(9).replaceAll("(?s)CREATE TRIGGER tr_v2_closure_no_delete.*?END\\$\\$", "");
        assertThrows(
                IllegalStateException.class, () -> WorkflowTriggerInventory.verify(source(8), v9));
    }

    @Test
    void followsReferenceMustHaveCorrectNameGroupAndDirection() throws Exception {
        for (String replacement :
                List.of(
                        "FOLLOWS missing_trigger",
                        "FOLLOWS tr_v2_season_period_immutable",
                        "FOLLOWS tr_v2_request_review",
                        "PRECEDES tr_rank_season_activation_proof")) {
            String altered =
                    source(9).replace("FOLLOWS tr_rank_season_activation_proof", replacement);
            assertThrows(
                    IllegalStateException.class,
                    () -> WorkflowTriggerInventory.verify(source(8), altered),
                    replacement);
        }
    }

    @Test
    void forwardReferenceCannotCreateDependencyCycle() throws Exception {
        String v8 =
                source(8)
                        .replace(
                                "CREATE TRIGGER tr_rank_season_activation_proof BEFORE UPDATE ON rank_seasons FOR EACH ROW",
                                "CREATE TRIGGER tr_rank_season_activation_proof BEFORE UPDATE ON rank_seasons FOR EACH ROW\nFOLLOWS tr_v2_season_period_immutable");
        assertThrows(
                IllegalStateException.class, () -> WorkflowTriggerInventory.verify(v8, source(9)));
    }

    @Test
    void delimiterMismatchUnterminatedQuoteAndOrphanFragmentFailClosed() throws Exception {
        String v9 = source(9);
        for (String altered :
                List.of(
                        v9.replaceFirst("END\\$\\$", "END\\$"),
                        v9 + "\n,'c')),\n",
                        v9 + "\nSELECT 'unterminated",
                        v9.replaceFirst("DELIMITER \\$,?\\$", "DELIMITER //")))
            assertThrows(
                    IllegalStateException.class,
                    () -> WorkflowTriggerInventory.statements(altered));
    }

    @Test
    void completeStatementsPreserveClosureChecksAndLiteralDollarSigns() throws Exception {
        var statements = WorkflowTriggerInventory.statements(source(9));
        assertEquals(44, statements.size());
        String closure =
                statements.stream()
                        .filter(s -> s.startsWith("CREATE TABLE tournament_registration_closures"))
                        .findFirst()
                        .orElseThrow();
        assertTrue(closure.contains("[0-9a-f]{12}$','c')"));
        assertTrue(closure.contains("'^[0-9A-F]{64}$','c'"));
        assertTrue(closure.contains("JSON_TYPE(receipt_json)='OBJECT'"));
        assertEquals(9, statements.stream().filter(s -> s.startsWith("CREATE TABLE")).count());
        assertEquals(6, statements.stream().filter(s -> s.startsWith("ALTER TABLE")).count());
    }
}
