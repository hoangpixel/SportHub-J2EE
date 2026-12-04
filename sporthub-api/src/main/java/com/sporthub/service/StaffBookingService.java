package com.sporthub.service;

import com.sporthub.dto.response.BookingResponse;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StaffBookingService {
    private final VenueStaffAssignmentRepository assignments;
    private final BookingRepository bookings;
    private final BookingService service;
    private final AuthHelper auth;

    @Transactional(readOnly = true)
    public Page<BookingResponse> list(int page, int size) {
        var venues = assignments.findActiveVenueIdsByUserId(auth.getCurrentUserId());
        if (venues.isEmpty()) throw new ForbiddenException("No active venue assignment");
        return bookings.findByAssignedVenues(venues, BookingService.pageRequest(page, size))
                .map(service::toResponse);
    }

    @Transactional(readOnly = true)
    public BookingResponse detail(Long id) {
        var venues = assignments.findActiveVenueIdsByUserId(auth.getCurrentUserId());
        var booking =
                bookings.findById(id)
                        .orElseThrow(
                                () ->
                                        new com.sporthub.exception.ResourceNotFoundException(
                                                "Booking not found"));
        if (booking.getDetails().isEmpty()
                || booking.getDetails().stream()
                        .anyMatch(d -> !venues.contains(d.getCourt().getVenue().getId())))
            throw new ForbiddenException("Booking is outside active venue assignments");
        return service.toResponse(booking);
    }
}
