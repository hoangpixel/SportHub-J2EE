package com.sporthub.dto.response;

import com.sporthub.enums.BookingStatus;
import org.springframework.data.domain.Page;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record VoucherUsageReportResponse(
        Page<Entry> usages,
        long reserved,
        long consumed,
        long released,
        long inconsistent,
        long quotaOccupied,
        LocalDateTime asOf) {
    public record Entry(
            Long id,
            Long voucherId,
            Long bookingId,
            Long userId,
            String username,
            BigDecimal discountAmount,
            LocalDateTime usedAt,
            BookingStatus bookingStatus,
            String state) {}
}
