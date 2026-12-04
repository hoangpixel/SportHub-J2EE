package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.dto.response.BookingReceiptResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class CourtBookingService {
    public record ReservationResult(BookingReceiptResponse receipt, boolean created) {}

    private final BookingService bookings;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResult reserve(Long userId, Long courtId, ReserveCourtRequest request) {
        if (request.getRequestId() == null
                || request.getExpectedTotal() == null
                || request.getTimeSlotIds() == null
                || request.getTimeSlotIds().isEmpty()
                || request.getTimeSlotIds().size() > 24)
            throw new IllegalArgumentException(
                    "Reservation requires requestId, expectedTotal and 1 to 24 slots");
        CreateBookingRequest command = new CreateBookingRequest();
        command.setCourtId(courtId);
        command.setBookingDate(request.getDate());
        command.setTimeSlotIds(request.getTimeSlotIds());
        command.setNote(request.getNote());
        command.setRequestId(request.getRequestId());
        command.setExpectedTotal(request.getExpectedTotal());
        command.setRevision(request.getRevision());
        command.setVoucherCode(request.getVoucherCode());
        var result = bookings.createReservation(userId, command);
        var b = result.booking();
        return new ReservationResult(
                new BookingReceiptResponse(
                        b.id(), b.bookingCode(), b.status().name(), b.totalAmount()),
                result.created());
    }
}
