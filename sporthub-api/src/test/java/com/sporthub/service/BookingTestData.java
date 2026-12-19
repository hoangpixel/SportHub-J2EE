package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

final class BookingTestData {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 5, 10, 0);

    private BookingTestData() {}

    static Court court() {
        User owner = new User();
        owner.setId(2L);
        Venue venue = new Venue();
        venue.setId(1L);
        venue.setOwner(owner);
        Sport sport = new Sport();
        sport.setId(1L);
        sport.setName("Tennis");
        sport.setStatus(SportStatus.ACTIVE);
        Court court = new Court();
        court.setId(1L);
        court.setName("Demo court");
        court.setVenue(venue);
        court.setSport(sport);
        return court;
    }

    static TimeSlot slot(Long id, int startHour, int endHour) {
        TimeSlot slot = new TimeSlot();
        slot.setId(id);
        slot.setStartTime(LocalTime.of(startHour, 0));
        slot.setEndTime(LocalTime.of(endHour, 0));
        return slot;
    }

    static Booking booking() {
        User user = new User();
        user.setId(1L);
        user.setUsername("booker");
        Booking booking = new Booking();
        booking.setId(1L);
        booking.setUser(user);
        booking.setBookingCode("BK-test");
        booking.setBookingDate(NOW.toLocalDate().plusDays(1));
        booking.setSubtotal(new BigDecimal("100000.00"));
        booking.setTotalAmount(booking.getSubtotal());
        booking.setCreatedAt(NOW);
        BookingDetail detail = new BookingDetail();
        detail.setBooking(booking);
        detail.setCourt(court());
        detail.setTimeSlot(slot(1L, 18, 19));
        detail.setBookingDate(booking.getBookingDate());
        detail.setUnitPrice(booking.getSubtotal());
        booking.getDetails().add(detail);
        return booking;
    }
}
