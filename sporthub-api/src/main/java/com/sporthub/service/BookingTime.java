package com.sporthub.service;

import com.sporthub.entity.Booking;
import com.sporthub.enums.BookingType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Component
public class BookingTime {
    static final long PRIVATE_PAYMENT_GRACE_MINUTES = 5;
    private final long holdMinutes;

    public BookingTime(@Value("${sporthub.booking.hold-minutes:15}") long holdMinutes) {
        if (holdMinutes < 1 || holdMinutes > 120) {
            throw new IllegalArgumentException("Booking hold must be between 1 and 120 minutes");
        }
        this.holdMinutes = holdMinutes;
    }

    public LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    public LocalDateTime holdCutoff(LocalDateTime now) {
        return now.minusMinutes(holdMinutes);
    }

    public LocalTime queryTime(LocalDateTime now) {

        return now.toLocalTime().truncatedTo(ChronoUnit.MILLIS);
    }

    public LocalDateTime startsAt(Booking booking) {
        return booking.getDetails().stream()
                .map(detail -> detail.getBookingDate().atTime(detail.getTimeSlot().getStartTime()))
                .min(LocalDateTime::compareTo)
                .orElseThrow(() -> new IllegalArgumentException("Booking has no slots"));
    }

    public LocalDateTime endsAt(Booking booking) {
        return booking.getDetails().stream()
                .map(detail -> detail.getBookingDate().atTime(detail.getTimeSlot().getEndTime()))
                .max(LocalDateTime::compareTo)
                .orElseThrow(() -> new IllegalArgumentException("Booking has no slots"));
    }

    public LocalDateTime expiresAt(Booking booking) {
        if (booking.getBookingGroup() != null) return booking.getBookingGroup().getExpiresAt();
        LocalDateTime start = startsAt(booking);
        LocalDateTime cutoff = booking.getBookingType() == BookingType.PRIVATE
                        && booking.getCreatedAt().isBefore(start)
                ? start.plusMinutes(PRIVATE_PAYMENT_GRACE_MINUTES) : start;
        return expiresAt(booking.getCreatedAt(), cutoff);
    }

    LocalDateTime expiresAt(LocalDateTime createdAt, LocalDateTime start) {
        LocalDateTime holdEnd = createdAt.plusMinutes(holdMinutes);
        return holdEnd.isBefore(start) ? holdEnd : start;
    }
}
