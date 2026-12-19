package com.sporthub.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BookingCancellationQuoteResponse(
        Long bookingId,
        LocalDateTime evaluatedAt,
        LocalDateTime startsAt,
        BigDecimal paidAmount,
        int refundPercentage,
        BigDecimal refundAmount,
        BigDecimal retainedAmount,
        boolean cancellationEnabled,
        LocalDateTime paidAt,
        LocalDateTime freeCancellationUntil,
        String policyVersion,
        String timeZone,
        boolean bankDetailsRequired) {
    public BookingCancellationQuoteResponse(
            Long bookingId, LocalDateTime evaluatedAt, LocalDateTime startsAt,
            BigDecimal paidAmount, int refundPercentage, BigDecimal refundAmount, BigDecimal retainedAmount,
            boolean cancellationEnabled, LocalDateTime paidAt, LocalDateTime freeCancellationUntil,
            String policyVersion, String timeZone) {
        this(bookingId, evaluatedAt, startsAt, paidAmount, refundPercentage, refundAmount, retainedAmount,
                cancellationEnabled, paidAt, freeCancellationUntil, policyVersion, timeZone, false);
    }
}
