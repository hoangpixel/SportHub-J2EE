package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SeasonSqlExpressionTest {
    @Test void metadataCaseEscapingAndInOrderAreEquivalent() {
        assertEquals(SeasonSqlExpression.canonical("case when status in ('ACTIVE','CLOSING') then sport_id else null end"),
            SeasonSqlExpression.canonical("(case when (`status` in (_utf8mb4\\'CLOSING\\',_utf8mb4\\'ACTIVE\\')) then `sport_id` else NULL end)"));
    }
    @Test void booleanParenthesesCannotBeDiscarded() {
        assertNotEquals(SeasonSqlExpression.canonical("a=1 and (b=2 or c=3)"),SeasonSqlExpression.canonical("(a=1 and b=2) or c=3"));
    }
    @Test void harmlessAndOrderAndNumericFormattingAreNormalized() {
        assertEquals(SeasonSqlExpression.canonical("final_rating>=0 and next_season_initial_rating=floor(final_rating*0.50)"),
            SeasonSqlExpression.canonical("next_season_initial_rating=FLOOR((final_rating*0.5)) and (final_rating>=0)"));
    }
    @Test void ratioAndStatusDriftAreDetected() {
        assertNotEquals(SeasonSqlExpression.canonical("reset_ratio=0.50"),SeasonSqlExpression.canonical("reset_ratio=0.25"));
        assertNotEquals(SeasonSqlExpression.canonical("status in ('ACTIVE','CLOSING')"),SeasonSqlExpression.canonical("status in ('ACTIVE')"));
        assertNotEquals(SeasonSqlExpression.canonical("closed_at is null"),SeasonSqlExpression.canonical("closed_at is not null"));
    }
    @Test void unknownSyntaxFailsClosed() {assertThrows(IllegalArgumentException.class,()->SeasonSqlExpression.canonical("status='ACTIVE'; delete from users"));}
}
