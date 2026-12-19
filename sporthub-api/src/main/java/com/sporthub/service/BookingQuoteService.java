package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.response.BookingQuoteResponse;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Service
@RequiredArgsConstructor
public class BookingQuoteService {
    private final BookingCourtRepository courts;
    private final CourtPriceRepository prices;
    private final BookingAvailabilityService availability;
    private final VoucherService vouchers;
    private final AuthHelper auth;
    private final BookingTime time;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingQuoteResponse quote(CreateBookingRequest request) {
        return quoteFor(auth.getCurrentUserId(), request);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingQuoteResponse quoteFor(Long userId, CreateBookingRequest request) {
        BookingService.validateSlots(request);
        Court court =
                courts.lockById(request.getCourtId())
                        .orElseThrow(() -> new ResourceNotFoundException("Court not found"));
        SportService.requireActive(court.getSport());
        var available = availability.getAvailableSlots(court.getId(), request.getBookingDate());
        Booking draft = new Booking();
        draft.setBookingDate(request.getBookingDate());
        draft.setBookingType(request.getBookingType());
        User user = new User();
        user.setId(userId);
        draft.setUser(user);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (Long id : request.getTimeSlotIds()) {
            var slot =
                    available.stream()
                            .filter(s -> s.getTimeSlotId().equals(id) && s.isAvailable())
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new ConflictException(
                                                    "A selected slot is unavailable or has no valid price"));
            BookingDetail detail = new BookingDetail();
            detail.setCourt(court);
            TimeSlot ts = new TimeSlot();
            ts.setId(id);
            ts.setStartTime(slot.getStartTime());
            ts.setEndTime(slot.getEndTime());
            detail.setTimeSlot(ts);
            detail.setUnitPrice(slot.getPrice().setScale(2, RoundingMode.HALF_UP));
            draft.getDetails().add(detail);
            subtotal = subtotal.add(detail.getUnitPrice());
        }
        var ordered =
                draft.getDetails().stream()
                        .sorted(Comparator.comparing(d -> d.getTimeSlot().getStartTime()))
                        .toList();
        for (int i = 1; i < ordered.size(); i++)
            if (ordered.get(i)
                    .getTimeSlot()
                    .getStartTime()
                    .isBefore(ordered.get(i - 1).getTimeSlot().getEndTime()))
                throw new IllegalArgumentException("Selected slots overlap each other");
        BookingService.validateType(
                request,
                request.getBookingDate().atTime(ordered.getFirst().getTimeSlot().getStartTime()),
                time.now());
        if (subtotal.compareTo(new BigDecimal("9999999999.99")) > 0)
            throw new IllegalArgumentException("Booking total exceeds the supported amount");
        draft.setSubtotal(subtotal);
        draft.setTotalAmount(subtotal);
        String error = null;
        try {
            vouchers.applyForQuote(draft, request.getVoucherCode());
        } catch (ConflictException | ResourceNotFoundException failure) {
            error = failure.getMessage();
        }
        return snapshot(draft, request.getVoucherCode(), error);
    }

    BookingQuoteResponse snapshot(Booking booking, String requestedVoucher, String error) {
        var details =
                booking.getDetails().stream()
                        .sorted(Comparator.comparing(d -> d.getTimeSlot().getId()))
                        .toList();
        var slots =
                details.stream()
                        .map(
                                d ->
                                        new BookingQuoteResponse.Slot(
                                                d.getTimeSlot().getId(),
                                                d.getTimeSlot().getStartTime(),
                                                d.getTimeSlot().getEndTime(),
                                                d.getUnitPrice()))
                        .toList();
        var ids = details.stream().map(d -> d.getTimeSlot().getId()).toList();
        var priceState =
                prices
                        .findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(
                                details.getFirst().getCourt().getId())
                        .stream()
                        .filter(p -> ids.contains(p.getTimeSlot().getId()))
                        .filter(
                                p ->
                                        p.getDayOfWeek() == null
                                                || p.getDayOfWeek()
                                                        == booking.getBookingDate()
                                                                .getDayOfWeek()
                                                                .getValue())
                        .filter(
                                p ->
                                        p.getEffectiveFrom() == null
                                                || !booking.getBookingDate()
                                                        .isBefore(p.getEffectiveFrom()))
                        .filter(
                                p ->
                                        p.getEffectiveTo() == null
                                                || !booking.getBookingDate()
                                                        .isAfter(p.getEffectiveTo()))
                        .sorted(Comparator.comparing(CourtPrice::getId))
                        .map(
                                p ->
                                        Arrays.asList(
                                                p.getId(),
                                                p.getTimeSlot().getId(),
                                                p.getPrice(),
                                                p.getStatus(),
                                                p.getDayOfWeek(),
                                                p.getEffectiveFrom(),
                                                p.getEffectiveTo(),
                                                p.getUpdatedAt()))
                        .toList();
        Voucher v = booking.getVoucher();
        var voucherState =
                v == null
                        ? null
                        : Arrays.asList(
                                v.getId(),
                                v.getCode(),
                                v.getDiscountType(),
                                v.getDiscountValue(),
                                v.getMinOrderAmount(),
                                v.getMaxDiscountAmount(),
                                v.getStartAt(),
                                v.getEndAt(),
                                v.getStatus(),
                                v.getUsageLimit(),
                                v.getPerUserLimit(),
                                v.getUpdatedAt());
        String revision =
                BookingRequestIdentity.hash(
                        Arrays.asList(
                                booking.getUser().getId(),
                                details.getFirst().getCourt().getId(),
                                booking.getBookingDate(),
                                booking.getBookingType(),
                                slots.stream()
                                        .map(
                                                s ->
                                                        Arrays.asList(
                                                                s.timeSlotId(),
                                                                s.startTime(),
                                                                s.endTime(),
                                                                s.price()))
                                        .toList(),
                                priceState,
                                voucherState,
                                BookingRequestIdentity.voucher(requestedVoucher),
                                error,
                                booking.getSubtotal(),
                                booking.getDiscountAmount(),
                                booking.getTotalAmount()));
        return new BookingQuoteResponse(
                details.getFirst().getCourt().getId(),
                booking.getBookingDate(),
                slots,
                booking.getSubtotal(),
                booking.getDiscountAmount(),
                booking.getTotalAmount(),
                BookingRequestIdentity.voucher(requestedVoucher),
                error == null,
                error,
                revision);
    }
}
