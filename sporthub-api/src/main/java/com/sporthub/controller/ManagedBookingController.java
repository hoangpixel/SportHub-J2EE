package com.sporthub.controller;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.response.*;
import com.sporthub.service.ManagedBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/bookings")
@PreAuthorize(
        "hasRole('ADMIN') and hasAuthority('MANAGE_BOOKINGS') and hasAuthority('CREATE_BOOKING')")
public class ManagedBookingController {
    private final ManagedBookingService bookings;

    @GetMapping("/create-options")
    public java.util.List<java.util.Map<String, Object>> options(
            @RequestParam(required = false) String search) {
        return bookings.options(search);
    }

    @PostMapping("/quote")
    public BookingQuoteResponse quote(
            @RequestParam Long customerId, @Valid @RequestBody CreateBookingRequest request) {
        return bookings.quote(customerId, request);
    }

    @PostMapping
    public org.springframework.http.ResponseEntity<BookingResponse> create(
            @RequestParam Long customerId, @Valid @RequestBody CreateBookingRequest request) {
        var result = bookings.create(customerId, request);
        return org.springframework.http.ResponseEntity.status(result.created() ? 201 : 200)
                .body(result.booking());
    }
}
