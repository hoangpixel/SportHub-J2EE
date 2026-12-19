package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class SeasonRegistrationCandidateTest {
    static Map<String, byte[]> sources() throws Exception {
        var result = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((k, v) -> result.put(k, v.getBytes(StandardCharsets.UTF_8)));
        for (String name : List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9))
            result.put(
                    name,
                    Files.readAllBytes(
                            Path.of(
                                    "../docs/database/drafts/season-registration-v2/"
                                            + name.replace(".sql", ".READY-FOR-REVIEW.sql"))));
        return result;
    }

    @Test
    void exactAlternativeLineageAndRuntimeInventoryStillSeven() throws Exception {
        var sources = SeasonRegistrationCandidate.inventory(sources());
        assertEquals(9, sources.size());
        assertEquals(7, SeasonCompatibilityCandidate.baseline().size());
        assertEquals(
                4,
                SeasonRegistrationCandidate.tables(sources.get(SeasonRegistrationCandidate.V8))
                        .size());
        assertEquals(
                9,
                SeasonRegistrationCandidate.tables(sources.get(SeasonRegistrationCandidate.V9))
                        .size());
    }

    @Test
    void bytesDriftBomCrLfAndUnknownInventoryFail() throws Exception {
        for (String suffix : List.of(" ", "\r\n")) {
            var values = sources();
            values.put(
                    SeasonRegistrationCandidate.V9,
                    (new String(values.get(SeasonRegistrationCandidate.V9), StandardCharsets.UTF_8)
                                    + suffix)
                            .getBytes(StandardCharsets.UTF_8));
            assertThrows(
                    IllegalStateException.class,
                    () -> SeasonRegistrationCandidate.inventory(values));
        }
        var values = sources();
        values.put("V10__unknown.sql", new byte[1]);
        assertThrows(
                IllegalStateException.class, () -> SeasonRegistrationCandidate.inventory(values));
    }

    @Test
    void completeHistoryRequiredAndOldCandidateCannotMasquerade() throws Exception {
        var supplied = sources();
        var source = SeasonRegistrationCandidate.inventory(supplied);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int rank = 0;
        for (var entry : source.entrySet()) {
            rank++;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            rank,
                            "" + rank,
                            entry.getKey(),
                            MembershipMigrationManifest.checksum(entry.getKey(), entry.getValue()),
                            true,
                            "SQL"));
        }
        assertEquals(9, SeasonRegistrationCandidate.history(supplied, facts));
        assertEquals(7, SeasonRegistrationCandidate.history(supplied, facts.subList(0, 7)));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonRegistrationCandidate.history(supplied, facts.subList(0, 8)));
        var old = facts.getLast();
        facts.set(
                8,
                new SeasonRegistrationCandidate.Applied(
                        9, "9", "V9__tournament_registration.sql", old.checksum(), true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonRegistrationCandidate.history(supplied, facts));
    }

    @Test
    void managedTypesMergeBaseWithoutAnotherUnitOrUnrelatedLifecycle() {
        var base =
                org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes.of(
                        "com.sporthub.entity.User", "com.sporthub.entity.Sport");
        var result = SeasonRegistrationCandidate.managedTypes(base);
        assertTrue(result.getManagedClassNames().containsAll(base.getManagedClassNames()));
        assertTrue(
                result.getManagedClassNames()
                        .contains("com.sporthubrank.workflow.WorkflowRegistrationEntity"));
        assertFalse(
                result.getManagedClassNames().stream()
                        .anyMatch(n -> n.contains("Finalization") || n.contains("EloReset")));
        assertEquals(
                result.getManagedClassNames().size(),
                new HashSet<>(result.getManagedClassNames()).size());
    }

    @Test
    void alteredV9TriggerBodyCannotPassSourcePin() throws Exception {
        var values = sources();
        String sql = new String(values.get(SeasonRegistrationCandidate.V9), StandardCharsets.UTF_8);
        assertTrue(sql.contains("OLD.id<>NEW.id OR "));
        values.put(
                SeasonRegistrationCandidate.V9,
                sql.replace("OLD.id<>NEW.id OR ", "").getBytes(StandardCharsets.UTF_8));
        assertThrows(
                IllegalStateException.class, () -> SeasonRegistrationCandidate.inventory(values));
    }
}
