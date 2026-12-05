package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.enums.UserStatus;
import com.sporthub.service.AccountRankInitialization;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SportRankBackfillPolicyTest {
    private final Instant start = Instant.parse("2026-12-01T00:00:00Z");
    private final Instant end = start.plusSeconds(60);
    private final Instant activated = start.plusSeconds(10);

    @Test
    void usesAccountEligibilityFromBatch() {
        assertTrue(AccountRankInitialization.eligibleForCatchUp(UserStatus.ACTIVE, List.of("USER")));
        assertFalse(AccountRankInitialization.eligibleForCatchUp(UserStatus.INACTIVE, List.of("USER")));
        assertFalse(AccountRankInitialization.eligibleForCatchUp(UserStatus.ACTIVE, List.of("USER", "OWNER")));
        assertFalse(AccountRankInitialization.eligibleForCatchUp(UserStatus.ACTIVE, List.of()));
    }

    @Test
    void evaluatesPolicyWithoutHistoryAndForBlockedWindows() {
        var noHistory = SportRankBackfill.window(7, List.of(), activated);
        assertNull(noHistory.reason());
        assertTrue(noHistory.active().isEmpty());
        var active = new Season(9, 7, SeasonStatus.ACTIVE, 2, start, end, activated);
        assertEquals("SEASON_NOT_STARTED", SportRankBackfill.window(7, List.of(active), start).reason());
        assertEquals(active, SportRankBackfill.window(7, List.of(active), activated).active().orElseThrow());
        assertEquals("SEASON_ENDED", SportRankBackfill.window(7, List.of(active), end).reason());
        assertEquals("SEASON_CLOSING", SportRankBackfill.window(7,
                List.of(new Season(9, 7, SeasonStatus.CLOSING, 3, start, end, activated)), end).reason());
        assertEquals("SEASON_EVIDENCE_INVALID", SportRankBackfill.window(7,
                List.of(new Season(9, 7, SeasonStatus.ACTIVE, 2, start, end, null)), activated).reason());
    }

    @Test
    void rejectsMissingOrMismatchedEnrollmentForAnExistingRank() {
        var season = new Season(9, 7, SeasonStatus.ACTIVE, 2, start, end, activated);
        var rank = new Rank(10, 15, 7, 0, "IRON", 0, 0, 0, 0);
        var enrollment = newRankEnrollment(season, rank, activated);
        assertFalse(SportRankBackfill.enrollmentConflict(season, rank, enrollment));
        assertTrue(SportRankBackfill.enrollmentConflict(season, rank, null));
        assertTrue(SportRankBackfill.enrollmentConflict(season, null, enrollment));
        assertTrue(SportRankBackfill.enrollmentConflict(season,
                new Rank(11, 15, 7, 0, "IRON", 0, 0, 0, 0), enrollment));
    }
}
