package com.sporthub.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record BookingQuoteResponse(
        Long courtId,
        LocalDate bookingDate,
        List<Slot> slots,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal totalAmount,
        String voucherCode,
        boolean voucherValid,
        String message,
        String revision) {
    public record Slot(Long timeSlotId, LocalTime startTime, LocalTime endTime, BigDecimal price) {}
}
