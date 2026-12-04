package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class BookingRefundPolicyTest {
    private final BookingRefundPolicy policy = new BookingRefundPolicy();
    private final LocalDateTime startsAt = LocalDateTime.of(2026, 11, 8, 8, 0);

    @ParameterizedTest
    @CsvSource({
        "86400,100",
        "43201,100",
        "43200,100",
        "43199,90",
        "28801,90",
        "28800,90",
        "28799,80",
        "14401,80",
        "14400,80",
        "14399,70",
        "7201,70",
        "7200,70",
        "7199,50",
        "1,50"
    })
    void appliesExactTimeBoundariesWithoutTruncatingHours(long secondsBefore, int expected) {
        assertEquals(
                expected,
                policy.refundPercentage(
                        startsAt.minusSeconds(secondsBefore), startsAt, startsAt.minusDays(2)));
    }

    @ParameterizedTest
    @CsvSource({"0", "1", "3600"})
    void rejectsAtOrAfterStart(long secondsAfter) {
        assertThrows(
                ConflictException.class,
                () ->
                        policy.refundPercentage(
                                startsAt.plusSeconds(secondsAfter),
                                startsAt,
                                startsAt.minusDays(2)));
    }

    @ParameterizedTest
    @CsvSource({
        "7260,1260,90",
        "7200,1200,100",
        "900,420,100",
        "840,360,90",
        "14400,1199,100",
        "14400,1200,100",
        "14400,1201,90",
        "3600,899,100",
        "3600,900,100",
        "3600,901,90",
        "840,299,100",
        "840,300,100",
        "840,301,90",
        "14400,1499,90",
        "14400,1500,90",
        "14400,1501,80",
        "14400,1799,80",
        "14400,1800,80",
        "14400,1801,70",
        "3600,1199,90",
        "3600,1200,90",
        "3600,1201,80",
        "3600,1499,80",
        "3600,1500,80",
        "3600,1501,80",
        "840,599,90",
        "840,600,90",
        "840,601,80",
        "840,831,80",
        "7200,3599,80",
        "7200,3600,80",
        "7200,3601,70",
        "7200,6599,70",
        "7200,6600,70",
        "7200,6601,60",
        "10801,7800,50",
        "10800,7800,60",
        "10799,7800,60",
        "7201,3900,60",
        "7200,3900,70",
        "7199,3900,70",
        "901,420,100",
        "900,420,100",
        "899,420,90",
        "1200,599,100",
        "1200,600,100",
        "1200,601,100",
        "900,899,100",
        "840,839,80",
        "7200,7199,60"
    })
    void policyABoundaries(long leadSeconds, long ageSeconds, int expected) {
        var paid = startsAt.minusSeconds(leadSeconds);
        assertEquals(
                expected, policy.refundPercentage(paid.plusSeconds(ageSeconds), startsAt, paid));
    }

    @Test
    void rejectsInvalidPaymentAndClockInsteadOfInventingARefund() {
        assertThrows(
                ConflictException.class,
                () -> policy.refundPercentage(startsAt.minusHours(1), startsAt, null));
        assertThrows(
                ConflictException.class,
                () -> policy.refundPercentage(startsAt.minusHours(1), startsAt, startsAt));
        assertThrows(
                ConflictException.class,
                () ->
                        policy.refundPercentage(
                                startsAt.minusHours(1), startsAt, startsAt.plusSeconds(1)));
        assertThrows(
                ConflictException.class,
                () ->
                        policy.refundPercentage(
                                startsAt.minusHours(2), startsAt, startsAt.minusHours(1)));
        assertEquals(20, policy.freeWindowMinutes(startsAt.minusMinutes(120), startsAt));
        assertEquals(
                15, policy.freeWindowMinutes(startsAt.minusMinutes(120).plusSeconds(1), startsAt));
        assertEquals(15, policy.freeWindowMinutes(startsAt.minusMinutes(15), startsAt));
        assertEquals(
                5, policy.freeWindowMinutes(startsAt.minusMinutes(15).plusSeconds(1), startsAt));
    }

    @ParameterizedTest
    @CsvSource({
        "300000.00,100,300000.00",
        "300000.00,90,270000.00",
        "300000.00,80,240000.00",
        "300000.00,70,210000.00",
        "300000.00,50,150000.00",
        "0.00,100,0.00",
        "0.01,50,0.01"
    })
    void calculatesFromPaidAmountWithHalfUpRounding(String paid, int percentage, String expected) {
        assertEquals(
                new BigDecimal(expected), policy.refundAmount(new BigDecimal(paid), percentage));
    }

    @Test
    void rejectsInvalidAmountsAndPercentages() {
        assertThrows(IllegalArgumentException.class, () -> policy.refundAmount(null, 50));
        assertThrows(
                IllegalArgumentException.class,
                () -> policy.refundAmount(new BigDecimal("0.006"), 100));
        assertThrows(
                IllegalArgumentException.class,
                () -> policy.refundAmount(new BigDecimal("-1"), 50));
        assertThrows(IllegalArgumentException.class, () -> policy.refundAmount(BigDecimal.TEN, -1));
        assertThrows(
                IllegalArgumentException.class, () -> policy.refundAmount(BigDecimal.TEN, 101));
    }
}
