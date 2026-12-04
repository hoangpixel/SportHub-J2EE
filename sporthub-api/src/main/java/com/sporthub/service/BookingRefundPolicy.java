package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.Duration;

@Component
public class BookingRefundPolicy {
    public static final String VERSION = "A-20261110";

    public int freeWindowMinutes(LocalDateTime paidAt, LocalDateTime startsAt) {
        if (paidAt == null || startsAt == null || !paidAt.isBefore(startsAt)) {
            throw new ConflictException("Invalid successful payment time");
        }
        Duration lead = Duration.between(paidAt, startsAt);
        return lead.compareTo(Duration.ofMinutes(120)) >= 0
                ? 20
                : lead.compareTo(Duration.ofMinutes(15)) >= 0 ? 15 : 5;
    }

    public int refundPercentage(LocalDateTime now, LocalDateTime startsAt, LocalDateTime paidAt) {
        int free = freeWindowMinutes(paidAt, startsAt);
        if (now == null || now.isBefore(paidAt) || !now.isBefore(startsAt)) {
            throw new ConflictException("Invalid cancellation time or play has started");
        }
        Duration age = Duration.between(paidAt, now);
        if (age.compareTo(Duration.ofMinutes(free)) <= 0) return 100;
        Duration lead = Duration.between(paidAt, startsAt);
        Duration remaining = Duration.between(now, startsAt);
        int base;
        if (lead.compareTo(Duration.ofMinutes(180)) > 0) {
            base = remainingPercentage(now, startsAt);
        } else if (lead.compareTo(Duration.ofMinutes(120)) > 0) {
            base = Math.max(remainingPercentage(now, startsAt), 60);
        } else {
            base =
                    remaining.compareTo(Duration.ofMinutes(10)) < 0
                            ? 60
                            : age.compareTo(Duration.ofMinutes(60)) <= 0 ? 80 : 70;
        }
        Duration excess = age.minusMinutes(free);
        if (excess.compareTo(Duration.ofMinutes(5)) <= 0) return Math.max(base, 90);
        if (excess.compareTo(Duration.ofMinutes(10)) <= 0) return Math.max(base, 80);
        return base;
    }

    private int remainingPercentage(LocalDateTime now, LocalDateTime startsAt) {
        if (!now.isAfter(startsAt.minusHours(12))) {
            return 100;
        }
        if (!now.isAfter(startsAt.minusHours(8))) {
            return 90;
        }
        if (!now.isAfter(startsAt.minusHours(4))) {
            return 80;
        }
        if (!now.isAfter(startsAt.minusHours(2))) {
            return 70;
        }
        return 50;
    }

    public BigDecimal refundAmount(BigDecimal paidAmount, int percentage) {
        if (paidAmount == null
                || paidAmount.signum() < 0
                || paidAmount.stripTrailingZeros().scale() > 2
                || percentage < 0
                || percentage > 100) {
            throw new IllegalArgumentException("Invalid paid amount or refund percentage");
        }
        return paidAmount
                .multiply(BigDecimal.valueOf(percentage))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }
}
