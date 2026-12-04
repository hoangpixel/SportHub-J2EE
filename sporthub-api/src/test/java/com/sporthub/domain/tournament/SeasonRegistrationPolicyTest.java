package com.sporthub.domain.tournament;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.exception.ConflictException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SeasonRegistrationPolicyTest {
    final Instant start = Instant.parse("2026-01-01T00:00:00Z"),
            end = Instant.parse("2027-01-01T00:00:00Z"),
            now = Instant.parse("2026-11-29T00:00:00Z");

    Season season() {
        return new Season(1, 2, SeasonStatus.ACTIVE, 2, start, end, start);
    }

    Member member(boolean ranked) {
        var rank = new Rank(11, 7, 2, -351, "IRON", 10, 2, 7, 1);
        var e =
                new Enrollment(
                        1,
                        2,
                        7,
                        11,
                        2,
                        -351,
                        "IRON",
                        10,
                        2,
                        7,
                        1,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        start,
                        start);
        return new Member(
                7,
                5,
                2,
                true,
                7L,
                start,
                true,
                ranked ? rank : null,
                ranked ? e : null,
                ranked ? 13L : null);
    }

    @Test
    void explicitRosterCountsMustRespectConfiguredMinimumAndMaximum() {
        assertThrows(IllegalArgumentException.class, () -> nominees(List.of(7L), 2, 3));
        assertThrows(
                IllegalArgumentException.class, () -> nominees(List.of(7L, 8L, 9L, 10L), 2, 3));
        assertEquals(List.of(7L, 8L), nominees(List.of(8L, 7L), 2, 3));
        assertEquals(List.of(7L), nominees(List.of(7L), 1, 100));
    }

    @Test
    void pendingDoesNotConsumeCapacityOrCapture() {
        var p = transition(Operation.SUBMIT, null, 0, 0, 0, 8, 8, null);
        assertEquals("PENDING", p.newStatus());
        assertEquals(1, p.newVersion());
        assertFalse(p.capturesRoster());
    }

    @Test
    void onlyApprovalConsumesFinalSlot() {
        assertTrue(transition(Operation.APPROVE, "PENDING", 1, 1, 1, 7, 8, null).capturesRoster());
        assertThrows(
                ConflictException.class,
                () -> transition(Operation.APPROVE, "PENDING", 1, 1, 1, 8, 8, null));
    }

    @Test
    void rejectionPersistsMeaningfulReasonWithoutCapture() {
        var p = transition(Operation.REJECT, "PENDING", 2, 2, 2, 8, 8, "  invalid roster  ");
        assertEquals("REJECTED", p.newStatus());
        assertEquals("invalid roster", p.reason());
        assertEquals(3, p.newVersion());
        assertFalse(p.capturesRoster());
        for (String reason : Arrays.asList(null, " ", "x\n"))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> transition(Operation.REJECT, "PENDING", 1, 1, 1, 0, 8, reason));
    }

    @Test
    void staleTerminalAndOverflowFail() {
        assertThrows(
                ConflictException.class,
                () -> transition(Operation.APPROVE, "PENDING", 2, 1, 1, 0, 8, null));
        assertThrows(
                ConflictException.class,
                () -> transition(Operation.APPROVE, "APPROVED", 2, 1, 2, 0, 8, null));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        transition(
                                Operation.AMEND,
                                "PENDING",
                                Long.MAX_VALUE,
                                1,
                                Long.MAX_VALUE,
                                0,
                                8,
                                null));
    }

    @Test
    void amendmentCreatesNewRevisionNotFrozenEvidence() {
        var p = transition(Operation.AMEND, "PENDING", 1, 1, 1, 0, 8, null);
        assertEquals(2, p.nominationVersion());
        assertEquals("PENDING", p.newStatus());
        assertFalse(p.capturesRoster());
    }

    @Test
    void fullInclusiveUtcCompetitionCoverage() {
        coverage(2, season(), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        assertThrows(
                ConflictException.class,
                () -> coverage(2, season(), LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)));
        assertThrows(
                ConflictException.class,
                () -> coverage(3, season(), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)));
    }

    @Test
    void sameDayCalendarIsEligibleButMatchInstantsStayInsideSeason() {
        Instant a = Instant.parse("2026-12-01T12:00:00Z"), b = a.plusSeconds(7200);
        LocalDate day = LocalDate.of(2026, 12, 1);
        var s = new Season(1, 2, SeasonStatus.ACTIVE, 2, a, b, a);
        assertDoesNotThrow(() -> coverage(2, s, day, day));
        assertThrows(ConflictException.class, () -> coverage(2, s, day.minusDays(1), day));
        assertThrows(ConflictException.class, () -> coverage(2, s, day, day.plusDays(1)));
        assertDoesNotThrow(() -> matchWindow(a, b, a, b));
        assertThrows(ConflictException.class, () -> matchWindow(a, b, a.minusNanos(1000), b));
        assertThrows(ConflictException.class, () -> matchWindow(a, b, a, b.plusNanos(1000)));
        assertThrows(ConflictException.class, () -> matchWindow(a, b, b, b));
        assertThrows(ConflictException.class, () -> matchWindow(a, b, b, a));
        var midnight =
                new Season(
                        1,
                        2,
                        SeasonStatus.ACTIVE,
                        2,
                        a,
                        day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                        a);
        assertThrows(
                ConflictException.class,
                () -> coverage(2, midnight, day.plusDays(1), day.plusDays(1)));
    }

    @Test
    void registrationEndIsExclusiveNextUtcMidnight() {
        registrationOpen(
                "UPCOMING", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 29), now, false);
        assertThrows(
                ConflictException.class,
                () ->
                        registrationOpen(
                                "UPCOMING",
                                LocalDate.of(2026, 11, 1),
                                LocalDate.of(2026, 11, 29),
                                now.plusSeconds(86400),
                                false));
        assertThrows(
                ConflictException.class,
                () ->
                        registrationOpen(
                                "UPCOMING",
                                LocalDate.of(2026, 11, 1),
                                LocalDate.of(2026, 11, 29),
                                now,
                                true));
    }

    @Test
    void exactRankedSnapshotPreservesNegativeEloAndBaseline() {
        var list = capture(true, season(), 2, List.of(7L), List.of(member(true)), now);
        assertEquals(-351, list.getFirst().rating());
        assertEquals("IRON", list.getFirst().tier());
        assertEquals(13, list.getFirst().enrollmentId());
        assertThrows(UnsupportedOperationException.class, () -> list.clear());
    }

    @Test
    void unrankedHasNoFabricatedRankOrEnrollment() {
        var p = capture(false, season(), 2, List.of(7L), List.of(member(false)), now).getFirst();
        assertFalse(p.ranked());
        assertNull(p.rankId());
        assertNull(p.rating());
        assertNull(p.tier());
        assertNull(p.enrollmentId());
    }

    @Test
    void rankedCannotUseUnrankedFallback() {
        assertThrows(
                ConflictException.class,
                () -> capture(true, season(), 2, List.of(7L), List.of(member(false)), now));
    }

    @Test
    void activeStatusAloneDoesNotProveConsent() {
        var m = member(false);
        var bad = new Member(7, 5, 2, true, 7L, start, false, null, null, null);
        assertThrows(
                ConflictException.class,
                () -> capture(false, season(), 2, List.of(7L), List.of(bad), now));
        assertThrows(
                ConflictException.class,
                () -> capture(false, season(), 2, List.of(7L, 8L), List.of(m), now));
    }

    @Test
    void missingAmbiguousHistoryFailsClosed() {
        assertThrows(ConflictException.class, () -> active(2, List.of()));
        assertThrows(
                ConflictException.class,
                () ->
                        active(
                                2,
                                List.of(
                                        season(),
                                        new Season(
                                                2, 2, SeasonStatus.ACTIVE, 2, start, end, start))));
    }

    @Test
    void duplicateAndInvalidNomineesRejected() {
        assertEquals(List.of(2L, 7L), nominees(List.of(7L, 2L), 1, 3));
        assertThrows(IllegalArgumentException.class, () -> nominees(List.of(7L, 7L), 1, 3));
        assertThrows(IllegalArgumentException.class, () -> nominees(List.of(0L), 1, 3));
    }

    @Test
    void captureRejectsDuplicateNomineesEvenIfMemberCountsMatch() {
        var m = member(false);
        var extra = new Member(8, 6, 1, true, 8L, start, true, null, null, null);
        assertThrows(
                ConflictException.class,
                () -> capture(false, season(), 2, List.of(7L, 7L), List.of(m, extra), now));
    }
}
