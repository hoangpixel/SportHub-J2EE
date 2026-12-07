package com.sporthub.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import java.math.BigDecimal;

public record CustomerCancelBookingRequest(
        @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal expectedRefundAmount,
        @Size(max = 30) String policyVersion,
        @Valid RefundBankDetails bankDetails,
        @Size(max = 500) String reason) {}
