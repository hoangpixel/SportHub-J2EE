package com.sporthub.controller;

import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.dto.response.BookingReceiptResponse;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.CourtBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/courts/{courtId}/reservations")
@RequiredArgsConstructor
public class CourtReservationsController {
    private final CourtBookingService bookingService;
    private final AuthHelper authHelper;

    @PostMapping
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)")
    public ResponseEntity<BookingReceiptResponse> reserve(
            @PathVariable Long courtId, @Valid @RequestBody ReserveCourtRequest request) {
        var result = bookingService.reserve(authHelper.getCurrentUserId(), courtId, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.receipt());
    }
}
