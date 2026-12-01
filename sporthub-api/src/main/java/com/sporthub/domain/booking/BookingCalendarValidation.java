package com.sporthub.domain.booking;

import java.time.*;
import java.util.Objects;

/** Calendar mechanics only: no selected business zone, weekday mapping or occupancy authority.
 * Caller must establish the authoritative zone separately. Not used to authorize scheduling.
 */
public final class BookingCalendarValidation {
    private BookingCalendarValidation() {}
    public record LocalInterval(LocalDate date,LocalTime start,LocalTime end) {
        public LocalInterval {
            Objects.requireNonNull(date,"BOOKING_DATE_REQUIRED");
            Objects.requireNonNull(start,"SLOT_START_REQUIRED");
            Objects.requireNonNull(end,"SLOT_END_REQUIRED");
            if(!end.isAfter(start)||start.getNano()%1000!=0||end.getNano()%1000!=0)
                throw new IllegalArgumentException("SAME_DAY_MICROSECOND_SLOT_REQUIRED");
        }
        /** No JVM default, UTC default or silent DST resolution. No readiness token returned. */
        public InstantInterval resolveInExplicitZone(ZoneId authoritativeZone) {
            Objects.requireNonNull(authoritativeZone,"AUTHORITATIVE_BUSINESS_ZONE_REQUIRED");
            return new InstantInterval(resolve(date.atTime(start),authoritativeZone),resolve(date.atTime(end),authoritativeZone));
        }
    }
    public record InstantInterval(Instant start,Instant end) {
        public InstantInterval {
            Objects.requireNonNull(start);Objects.requireNonNull(end);
            if(!end.isAfter(start)||start.getNano()%1000!=0||end.getNano()%1000!=0)
                throw new IllegalArgumentException("INCREASING_MICROSECOND_INTERVAL_REQUIRED");
        }
        public boolean overlaps(InstantInterval other) {
            Objects.requireNonNull(other);return start.isBefore(other.end)&&other.start.isBefore(end);
        }
    }
    /** Schema/DTO permits 1..7; this deliberately does NOT choose which number is Monday. */
    public static int validateStoredWeekday(int value) {
        if(value<1||value>7)throw new IllegalArgumentException("STORED_WEEKDAY_RANGE_REQUIRED");
        return value;
    }
    private static Instant resolve(LocalDateTime local,ZoneId zone) {
        var offsets=zone.getRules().getValidOffsets(local);
        if(offsets.size()!=1)throw new IllegalArgumentException("AMBIGUOUS_OR_NONEXISTENT_BOOKING_TIME");
        return local.toInstant(offsets.getFirst());
    }
}
