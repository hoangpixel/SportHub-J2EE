package com.sporthub.dto.response;

import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.BookingType;
import com.sporthub.enums.CancellationSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record BookingResponse(
        Long id,
        String bookingCode,
        Long userId,
        LocalDate bookingDate,
        BookingType bookingType,
        BookingStatus status,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal totalAmount,
        Integer minPlayers,
        Integer maxPlayers,
        LocalDateTime joinDeadline,
        String note,
        String voucherCode,
        LocalDateTime expiresAt,
        LocalDateTime createdAt,
        List<BookingDetailResponse> details,
        Long cancelledBy,
        LocalDateTime cancelledAt,
        CancellationSource cancellationSource,
        String cancellationReason,
        Long createdBy,
        Long bookingGroupId,
        com.sporthub.entity.BookingRefundRequest.Status refundStatus,
        boolean freeCancellationUsed,
        boolean customerCancellationAvailable) {}
