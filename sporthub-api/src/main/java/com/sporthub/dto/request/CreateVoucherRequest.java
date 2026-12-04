package com.sporthub.dto.request;

import com.sporthub.enums.DiscountType;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
public class CreateVoucherRequest {
    @NotBlank
    @Size(max = 50)
    private String code;

    @Size(max = 150)
    private String name;

    @Size(max = 500)
    private String description;

    @NotNull private DiscountType discountType;

    @NotNull
    @DecimalMin("0.01")
    @Digits(integer = 10, fraction = 2)
    private BigDecimal discountValue;

    @NotNull
    @DecimalMin("0.00")
    @Digits(integer = 10, fraction = 2)
    private BigDecimal minOrderAmount = BigDecimal.ZERO;

    @DecimalMin("0.01")
    @Digits(integer = 10, fraction = 2)
    private BigDecimal maxDiscountAmount;

    @NotNull private LocalDateTime startAt;

    @NotNull private LocalDateTime endAt;

    @Min(1)
    private Integer usageLimit;

    @NotNull
    @Min(1)
    private Integer perUserLimit = 1;
}
