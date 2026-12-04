package com.sporthub.domain.booking;

import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.sporthub.domain.booking.BookingCalendarValidation.*;

class BookingCalendarValidationTest {
    LocalInterval interval(String date, String start, String end) {
        return new LocalInterval(
                LocalDate.parse(date), LocalTime.parse(start), LocalTime.parse(end));
    }

    @Test
    void preservesBookingDateAndTimesWithoutChoosingTimezone() {
        var i = interval("2026-11-30", "06:00:00.000001", "07:00:00.000001");
        assertEquals(LocalDate.parse("2026-11-30"), i.date());
        assertEquals(1000, i.start().getNano());
        assertThrows(NullPointerException.class, () -> i.resolveInExplicitZone(null));
    }

    @Test
    void explicitZonesGiveDistinctInstantsWithoutImpliedPolicy() {
        var i = interval("2026-11-30", "06:00", "07:00");
        assertEquals(
                Instant.parse("2026-11-30T06:00:00Z"),
                i.resolveInExplicitZone(ZoneOffset.UTC).start());
        assertEquals(
                Instant.parse("2026-11-29T23:00:00Z"),
                i.resolveInExplicitZone(ZoneId.of("Asia/Ho_Chi_Minh")).start());
    }

    @Test
    void overnightZeroAndSubmicrosecondSlotsRejected() {
        assertThrows(
                IllegalArgumentException.class, () -> interval("2026-11-30", "23:00", "01:00"));
        assertThrows(
                IllegalArgumentException.class, () -> interval("2026-11-30", "06:00", "06:00"));
        assertThrows(
                IllegalArgumentException.class,
                () -> interval("2026-11-30", "06:00:00.000000001", "07:00"));
    }

    @Test
    void missingDateOrSlotRejected() {
        assertThrows(
                NullPointerException.class,
                () -> new LocalInterval(null, LocalTime.NOON, LocalTime.MAX));
        assertThrows(
                NullPointerException.class,
                () -> new LocalInterval(LocalDate.now(), null, LocalTime.NOON));
    }

    @Test
    void dstGapNotSilentlyShifted() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        interval("2026-03-08", "02:15", "03:30")
                                .resolveInExplicitZone(ZoneId.of("America/New_York")));
    }

    @Test
    void dstOverlapDoesNotChooseAnOffset() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        interval("2026-11-01", "01:15", "02:30")
                                .resolveInExplicitZone(ZoneId.of("America/New_York")));
    }

    @Test
    void endExclusiveOverlap() {
        var a = interval("2026-11-30", "06:00", "07:00").resolveInExplicitZone(ZoneOffset.UTC);
        var b = interval("2026-11-30", "07:00", "08:00").resolveInExplicitZone(ZoneOffset.UTC);
        assertFalse(a.overlaps(b));
        assertFalse(b.overlaps(a));
        assertTrue(
                a.overlaps(
                        interval("2026-11-30", "06:59:59.999999", "08:00")
                                .resolveInExplicitZone(ZoneOffset.UTC)));
    }

    @Test
    void schemaWeekdayRangeDoesNotInventCalendarMapping() {
        for (int n = 1; n <= 7; n++) assertEquals(n, validateStoredWeekday(n));
        assertThrows(IllegalArgumentException.class, () -> validateStoredWeekday(0));
        assertThrows(IllegalArgumentException.class, () -> validateStoredWeekday(8));
    }
}
