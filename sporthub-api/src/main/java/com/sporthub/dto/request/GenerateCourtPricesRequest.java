package com.sporthub.dto.request;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

@Getter
@Setter
public class GenerateCourtPricesRequest {
    @Min(value = 1, message = "Thời lượng phải từ 1 đến 1440 phút")
    @Max(value = 1440, message = "Thời lượng phải từ 1 đến 1440 phút")
    private Integer durationMinutes;

    @NotNull(message = "Vui lòng nhập giá thường")
    @DecimalMin(value = "0.00", message = "Giá thường phải không âm")
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Giá thường tối đa 10 chữ số nguyên và 2 chữ số thập phân")
    private BigDecimal basePrice;

    @DecimalMin(value = "0.00", message = "Giá cao điểm phải không âm")
    @Digits(
            integer = 10,
            fraction = 2,
            message = "Giá cao điểm tối đa 10 chữ số nguyên và 2 chữ số thập phân")
    private BigDecimal peakPrice;

    private LocalTime peakStartTime = LocalTime.of(17, 0);
    private LocalTime peakEndTime = LocalTime.of(21, 0);

    @Min(value = 1, message = "Thứ áp dụng phải từ 1 đến 7")
    @Max(value = 7, message = "Thứ áp dụng phải từ 1 đến 7")
    private Integer dayOfWeek;

    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
}
