package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthubrank.persistence.*;
import com.sporthub.service.EloPolicy;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class TournamentRegistrationStorageContractTest {
    TournamentRegistrationCandidate.Schema schema() throws Exception {
        return TournamentRegistrationCandidate.schema(
                TournamentRegistrationCandidateTest.candidate());
    }

    String sql() throws Exception {
        return new String(TournamentRegistrationCandidateTest.candidate(), StandardCharsets.UTF_8);
    }

    String object(String name) throws Exception {
        return schema().statements().stream()
                .filter(s -> s.name().equals(name))
                .findFirst()
                .orElseThrow()
                .sql();
    }

    static String compact(String text) {
        return text.replaceAll("\\s+", " ");
    }

    @Test
    void allThreeActualEntityMappingsMatchExactColumnsTypesNullabilityAndIdentity()
            throws Exception {
        var schema = schema();
        for (Class<?> type :
                List.of(
                        TournamentRosterCaptureEntity.class,
                        TournamentRosterMemberEntity.class,
                        TournamentRegistrationAuditEntity.class)) {
            String table = type.getAnnotation(Table.class).name();
            var columns = schema.columns().get(table);
            var mapped = new HashSet<String>();
            for (var field : type.getDeclaredFields()) {
                var annotation = field.getAnnotation(Column.class);
                String name =
                        annotation == null || annotation.name().isEmpty()
                                ? field.getName()
                                : annotation.name();
                mapped.add(name);
                var column = columns.get(name);
                assertNotNull(column, type.getName() + "." + name);
                assertEquals(
                        !field.isAnnotationPresent(Id.class)
                                && (annotation == null || annotation.nullable()),
                        column.nullable(),
                        name);
                assertEquals(
                        field.isAnnotationPresent(GeneratedValue.class),
                        column.generatedIdentity(),
                        name);
                if (field.getType() == long.class || field.getType() == Long.class)
                    assertEquals("BIGINT", column.type());
                else if (field.getType() == int.class) assertEquals("INT", column.type());
                else if (field.getType() == String.class)
                    assertEquals("VARCHAR(" + annotation.length() + ")", column.type());
                else if (field.getType() == Instant.class) {
                    assertEquals("DATETIME(6)", column.type());
                    assertEquals(
                            UtcInstantConverter.class,
                            field.getAnnotation(Convert.class).converter());
                } else fail("Unexpected mapped type " + field.getType());
            }
            assertEquals(mapped, columns.keySet());
        }
        var instant = Instant.parse("2026-11-29T10:00:00.123456Z");
        var converter = new UtcInstantConverter();
        assertEquals(
                instant,
                converter.convertToEntityAttribute(converter.convertToDatabaseColumn(instant)));
        assertThrows(
                IllegalArgumentException.class,
                () -> converter.convertToDatabaseColumn(instant.plusNanos(1)));
    }

    @Test
    void compositeForeignKeysReuseV5AndPinSportThroughImmutableHeaderWithoutV5Alter()
            throws Exception {
        var schema = schema();
        var entry =
                schema.foreignKeys().stream()
                        .filter(f -> f.name().equals("fk_roster_submission_entry"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(List.of("tournament_team_id", "tournament_id", "team_id"), entry.columns());
        assertEquals("tournament_teams", entry.parent());
        assertEquals(List.of("id", "tournament_id", "team_id"), entry.parentColumns());
        var member =
                schema.foreignKeys().stream()
                        .filter(f -> f.name().equals("fk_tournament_roster_membership"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(List.of("team_member_id", "team_id", "user_id"), member.columns());
        assertEquals("team_members", member.parent());
        assertEquals(List.of("id", "team_id", "user_id"), member.parentColumns());
        assertTrue(
                SeasonCompatibilityCandidate.baseline()
                        .get(MembershipMigrationManifest.SCRIPT)
                        .contains("UNIQUE (id, team_id, user_id)"));
        assertTrue(object("teams").contains("UNIQUE (id, sport_id)"));
        assertTrue(object("tournaments").contains("UNIQUE (id, sport_id)"));
        for (String parent : List.of("teams", "tournaments")) {
            var fk =
                    schema.foreignKeys().stream()
                            .filter(
                                    f ->
                                            f.table().equals("tournament_roster_submissions")
                                                    && f.parent().equals(parent))
                            .findFirst()
                            .orElseThrow();
            assertEquals(List.of("id", "sport_id"), fk.parentColumns());
        }
        assertFalse(
                schema.columns().get("tournament_team_members").containsKey("sport_id"),
                "Sport is pinned via composite header, not an invented snapshot column");
        assertTrue(object("tournament_team_members").contains("UNIQUE (tournament_id, user_id)"));
        assertEquals(
                Set.of("tournament_teams", "teams", "tournaments"),
                schema.statements().stream()
                        .filter(s -> s.kind().equals("ALTER TABLE"))
                        .map(TournamentRegistrationCandidate.Statement::table)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void legacyNullVersionCannotBecomeCaptureAndFreezeRemainsOneWayWithIdentityAndCountChecks()
            throws Exception {
        String entry = object("tournament_teams");
        assertTrue(entry.contains("registration_version BIGINT NULL"));
        assertFalse(entry.contains("DEFAULT 1"));
        assertTrue(entry.contains("registration_version IS NULL OR registration_version > 0"));
        String insert = object("tr_roster_submission_insert");
        for (String proof :
                List.of(
                        "tt.id = NEW.tournament_team_id",
                        "tt.registration_version = 1",
                        "BINARY tt.registration_status = 'PENDING'",
                        "tt.registered_at = NEW.submitted_at",
                        "t.owner_user_id = NEW.submitted_by_user_id",
                        "tr.sport_id = NEW.sport_id",
                        "t.sport_id = NEW.sport_id")) assertTrue(insert.contains(proof), proof);
        String freeze = object("tr_roster_submission_freeze");
        for (String guard :
                List.of(
                        "BINARY OLD.capture_state <> 'CAPTURING'",
                        "BINARY NEW.capture_state <> 'FROZEN'",
                        "NEW.frozen_at <=> OLD.submitted_at",
                        "NEW.tournament_team_id <=> OLD.tournament_team_id",
                        "NEW.sport_id <=> OLD.sport_id",
                        "NEW.expected_member_count <=> OLD.expected_member_count",
                        "COUNT(*) FROM tournament_team_members"))
            assertTrue(freeze.contains(guard), guard);
        assertTrue(
                compact(object("tournament_roster_submissions"))
                        .contains("frozen_at IS NOT NULL AND frozen_at = submitted_at"));
    }

    @Test
    void immutableSnapshotsAndAuditsHaveUnconditionalUpdateDeleteRejectionNotOrmOnly()
            throws Exception {
        for (String trigger :
                List.of(
                        "tr_roster_member_no_update",
                        "tr_roster_member_no_delete",
                        "tr_registration_audit_no_update",
                        "tr_registration_audit_no_delete",
                        "tr_roster_submission_no_delete")) {
            String body = object(trigger).substring(object(trigger).indexOf("BEGIN"));
            assertTrue(body.contains("SIGNAL SQLSTATE '45000'"));
            assertFalse(body.contains("IF "));
            assertFalse(body.contains("DELETE FROM"));
            assertFalse(body.contains("UPDATE "));
        }
    }

    @Test
    void commandAndReceiptIdentityAreStoredOnceInAppendOnlyAuditWithOnlySubmitApproveVersions()
            throws Exception {
        String audit = object("tournament_registration_audits");
        for (String invariant :
                List.of(
                        "id BIGINT NOT NULL AUTO_INCREMENT",
                        "command_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL",
                        "command_fingerprint VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL",
                        "UNIQUE (command_id)",
                        "UNIQUE (tournament_team_id, new_version)",
                        "BINARY event = 'SUBMIT'",
                        "BINARY event = 'APPROVE'",
                        "expected_version = 0 AND new_version = 1",
                        "expected_version = 1 AND new_version = 2",
                        "CHECK (reason IS NULL)")) assertTrue(audit.contains(invariant), invariant);
        for (String forbidden : List.of("WITHDRAW", "DISQUALIFY", "REJECT", "receipt_json"))
            assertFalse(audit.contains(forbidden));
        assertFalse(
                schema().columns().get("tournament_roster_submissions").containsKey("command_id"));
        assertEquals(
                "tournament_roster_submissions",
                schema().foreignKeys().stream()
                        .filter(f -> f.name().equals("fk_registration_audit_entry"))
                        .findFirst()
                        .orElseThrow()
                        .parent());
    }

    @Test
    void sourceRequiresCurrentConsentGenerationAndRankBeforeSnapshotInsertWithExplicitTriggerOrder()
            throws Exception {
        String member = object("tr_roster_member_insert"),
                generation = object("tr_roster_generation_insert");
        for (String proof :
                List.of(
                        "FOR UPDATE",
                        "BINARY header_state <> 'CAPTURING'",
                        "NEW.registered_at <=> capture_time",
                        "BINARY tm.status = 'ACTIVE'",
                        "tm.accepted_by_user_id = tm.user_id",
                        "tm.accepted_at IS NOT NULL",
                        "tm.accepted_at <= NEW.registered_at",
                        "r.sport_id = tr.sport_id",
                        "r.rating_points = NEW.rating_points_snapshot"))
            assertTrue(member.contains(proof), proof);
        assertTrue(generation.contains("FOLLOWS tr_roster_member_insert"));
        assertTrue(generation.contains("m.invitation_generation = NEW.membership_generation"));
        assertTrue(object("tournament_team_members").contains("CHECK (membership_generation > 0)"));
        assertFalse(
                sql().contains("FOREIGN KEY (team_member_id, membership_generation)"),
                "Historical generation must survive reinvitation");
    }

    @Test
    void ratingSnapshotCaseMatchesRealEloPolicyAndCapacityIsStillAnApplicationInvariant()
            throws Exception {
        var cases =
                Pattern.compile("WHEN rating_points_snapshot < (\\d+) THEN '([A-Z]+)'")
                        .matcher(object("tournament_team_members"));
        var limits = new LinkedHashMap<Integer, String>();
        while (cases.find()) limits.put(Integer.parseInt(cases.group(1)), cases.group(2));
        assertEquals(9, limits.size());
        for (int rating :
                List.of(
                        Integer.MIN_VALUE,
                        -1,
                        0,
                        99,
                        100,
                        199,
                        200,
                        599,
                        899,
                        900,
                        Integer.MAX_VALUE)) {
            String tier =
                    limits.entrySet().stream()
                            .filter(e -> rating < e.getKey())
                            .map(Map.Entry::getValue)
                            .findFirst()
                            .orElse("CHALLENGER");
            assertEquals(EloPolicy.tier(rating), tier);
        }
        assertFalse(
                sql().contains("max_teams"),
                "Unique user reservation is not a max-team-count DB invariant");
        assertEquals(3, schema().columns().size(), "No invented capacity/counter/receipt table");
        assertFalse(sql().contains("START TRANSACTION"));
        assertFalse(sql().contains("COMMIT;"));
        assertFalse(sql().contains("ROLLBACK;"));
    }
}
