package com.sporthub.controller;

import com.sporthub.dto.response.BookingResponse;
import com.sporthub.service.StaffBookingService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class StaffBookingController {
    private final StaffBookingService bookings;

    @GetMapping("/api/staff/bookings")
    @PreAuthorize("hasRole('STAFF') and hasAuthority('VIEW_OWNER_BOOKINGS')")
    public Page<BookingResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return bookings.list(page, size);
    }

    @GetMapping("/api/staff/bookings/{id}")
    @PreAuthorize("hasRole('STAFF') and hasAuthority('VIEW_OWNER_BOOKINGS')")
    public BookingResponse detail(@PathVariable Long id) {
        return bookings.detail(id);
    }
}
