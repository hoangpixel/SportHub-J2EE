package com.sporthub.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;

/** Mandatory for a paid cancellation; unpaid holds and idempotent retries may omit it. */
public record CustomerCancelBookingRequest(
        @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal expectedRefundAmount) {
}
