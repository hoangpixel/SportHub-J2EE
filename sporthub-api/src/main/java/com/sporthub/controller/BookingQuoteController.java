package com.sporthub.controller;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.response.BookingQuoteResponse;
import com.sporthub.service.BookingQuoteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/bookings/quote")
public class BookingQuoteController {
    private final BookingQuoteService quotes;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)")
    public BookingQuoteResponse quote(@Valid @RequestBody CreateBookingRequest request) {
        return quotes.quote(request);
    }
}
