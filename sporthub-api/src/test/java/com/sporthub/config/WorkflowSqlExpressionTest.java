package com.sporthub.config;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowSqlExpressionTest {
    private static final String UUID_SOURCE =
            "REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$','c')";
    private static final String UUID_METADATA =
            "regexp_like(`command_id`,_utf8mb4\\'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$\\',_utf8mb4\\'c\\')";

    @Test
    void actualV11UuidMetadataMatchesPinnedExpression() {
        assertEquals(
                WorkflowSqlExpression.normalize(UUID_SOURCE),
                WorkflowSqlExpression.normalize(UUID_METADATA));
    }

    @Test
    void actualV9AsciiOperationMetadataMatchesPinnedExpression() {
        assertEquals(
                WorkflowSqlExpression.normalize(
                        "operation IN ('SUBMIT','AMEND','APPROVE','REJECT')"),
                WorkflowSqlExpression.normalize(
                        "(`operation` in (_ascii\\'SUBMIT\\',_ascii\\'AMEND\\',_ascii\\'APPROVE\\',_ascii\\'REJECT\\'))"));
    }

    @Test
    void actualV11PolicyLiteralAndNumericBoundsRemainExact() {
        String source =
                "home_fair_play<=0 AND away_fair_play<=0 AND team1_entry_id<>team2_entry_id AND expected_match_version>0 AND expected_match_version<9223372036854775807 AND policy_version='MANAGER_FINAL_TOTALS_V1'";
        String metadata =
                "((`home_fair_play` <= 0) and (`away_fair_play` <= 0) and (`team1_entry_id` <> `team2_entry_id`) and (`expected_match_version` > 0) and (`expected_match_version` < 9223372036854775807) and (`policy_version` = _utf8mb4\\'MANAGER_FINAL_TOTALS_V1\\'))";
        assertEquals(
                WorkflowSqlExpression.normalize(source), WorkflowSqlExpression.normalize(metadata));
        assertNotEquals(
                WorkflowSqlExpression.normalize(source),
                WorkflowSqlExpression.normalize(metadata.replace("<= 0", "<= 1")));
    }

    @Test
    void changedLiteralCaseRegexAndComparisonDoNotBecomeEquivalent() {
        String expected = WorkflowSqlExpression.normalize(UUID_SOURCE);
        for (String altered :
                List.of(
                        UUID_METADATA.replace("[89ab]", "[89aB]"),
                        UUID_METADATA.replace("\\'c\\'", "\\'i\\'"),
                        UUID_METADATA.replace("{12}", "{11}")))
            assertNotEquals(expected, WorkflowSqlExpression.normalize(altered));
        assertNotEquals(
                WorkflowSqlExpression.normalize("x='ACTIVE'"),
                WorkflowSqlExpression.normalize("x=_utf8mb4\\'active\\'"));
    }

    @Test
    void ambiguousEscapesSuffixAndMissingDelimiterFailClosed() {
        for (String sql :
                List.of(
                        "x=\\'ACTIVE\\'",
                        "x=_latin1\\'ACTIVE\\'",
                        "x=_utf8mb4\\'ACTIVE'",
                        "x=_utf8mb4\\'AC\\TIVE\\'",
                        "x=_utf8mb4\\'ACTIVE\\'; SELECT 1",
                        "x=_utf8mb4\\'ACTIVE\\' trailing"))
            assertThrows(IllegalStateException.class, () -> WorkflowSqlExpression.normalize(sql));
    }

    @Test
    void quotedContentsAndBooleanGroupingArePreserved() {
        assertEquals(
                WorkflowSqlExpression.normalize("x='a\\b'"),
                WorkflowSqlExpression.normalize("`x`=_utf8mb4'a\\b'"));
        assertNotEquals(
                WorkflowSqlExpression.normalize("(a=1 OR b=2) AND c=3"),
                WorkflowSqlExpression.normalize("a=1 OR (b=2 AND c=3)"));
    }

    @Test
    void realUuidRepresentationPassesInstalledV11ObjectVerifierButChangedRegexRejects()
            throws Exception {
        var fixture = new TournamentResultSchemaVerifierTest.Fixture();
        var row =
                fixture.facts.get("TABLE_CONSTRAINTS").stream()
                        .filter(r -> "ck_fair_play_uuid".equals(r.get("CONSTRAINT_NAME")))
                        .findFirst()
                        .orElseThrow();
        row.put("CHECK_CLAUSE", UUID_METADATA);
        assertDoesNotThrow(fixture::verify);
        row.put("CHECK_CLAUSE", UUID_METADATA.replace("{12}", "{11}"));
        assertThrows(IllegalStateException.class, fixture::verify);
    }
}
