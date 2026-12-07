package com.sporthub.controller;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.request.CancelBookingRequest;
import com.sporthub.dto.request.CustomerCancelBookingRequest;
import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.dto.response.BookingResponse;
import com.sporthub.dto.response.BookingCancellationQuoteResponse;
import com.sporthub.service.BookingAvailabilityService;
import com.sporthub.service.BookingService;
import com.sporthub.service.BookingCancellationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BookingController {
    private final BookingService bookingService;
    private final BookingAvailabilityService availabilityService;
    private final BookingCancellationService cancellationService;

    @GetMapping(value = "/courts/{courtId}/availability", params = "date")
    public List<AvailableSlotResponse> availability(
            @PathVariable Long courtId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return availabilityService.getAvailableSlots(courtId, date);
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)")
    public BookingResponse create(@Valid @RequestBody CreateBookingRequest request) {
        return bookingService.createBooking(request);
    }

    @GetMapping("/bookings/my")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public Page<BookingResponse> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean singleOnly) {
        return singleOnly
                ? bookingService.getMySingleBookings(page, size)
                : bookingService.getMyBookings(page, size);
    }

    @GetMapping("/owner/bookings")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWNER_BOOKINGS)")
    public Page<BookingResponse> ownerBookings(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return bookingService.getOwnerBookings(page, size);
    }

    @GetMapping("/admin/bookings")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)")
    public Page<BookingResponse> adminBookings(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return bookingService.getAdminBookings(page, size);
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize(
            "hasAnyAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS, "
                    + "T(com.sporthub.constant.Permissions).VIEW_OWNER_BOOKINGS, "
                    + "T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)")
    public BookingResponse get(@PathVariable Long id) {
        return bookingService.getBooking(id);
    }

    @GetMapping("/bookings/{id}/cancellation-quote")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public BookingCancellationQuoteResponse cancellationQuote(@PathVariable Long id) {
        return cancellationService.quote(id);
    }

    @PutMapping("/bookings/{id}/cancel")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public BookingResponse cancel(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CustomerCancelBookingRequest request) {
        if (request != null && request.policyVersion() != null)
            return bookingService.cancelBookingWithRefund(id, request);
        return bookingService.cancelBooking(
                id, request == null ? null : request.expectedRefundAmount());
    }

    @PutMapping("/owner/bookings/{id}/cancel")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)")
    public BookingResponse cancelByCourt(
            @PathVariable Long id, @Valid @RequestBody CancelBookingRequest request) {
        return bookingService.cancelByCourt(id, request.reason());
    }

    @PutMapping("/bookings/{id}/complete")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)")
    public BookingResponse complete(@PathVariable Long id) {
        return bookingService.completeBooking(id);
    }
}
