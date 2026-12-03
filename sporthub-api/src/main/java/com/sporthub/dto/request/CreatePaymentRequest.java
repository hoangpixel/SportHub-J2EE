package com.sporthub.dto.request;

import com.sporthub.enums.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreatePaymentRequest {
    @NotNull @Positive
    private Long bookingId;

    @NotNull
    private PaymentMethod paymentMethod;
}
