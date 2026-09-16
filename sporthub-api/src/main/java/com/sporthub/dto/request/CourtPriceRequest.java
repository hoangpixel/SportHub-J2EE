package com.sporthub.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
public class CourtPriceRequest {

    @NotNull(message = "timeSlotId không được để trống")
    private Long timeSlotId;

    @Min(value = 1, message = "dayOfWeek phải từ 1 đến 7")
    @Max(value = 7, message = "dayOfWeek phải từ 1 đến 7")
    private Integer dayOfWeek;

    @NotNull(message = "Giá không được để trống")
    @DecimalMin(value = "0.00", message = "Giá phải >= 0")
    private BigDecimal price;

    private LocalDate effectiveFrom;

    private LocalDate effectiveTo;
}
