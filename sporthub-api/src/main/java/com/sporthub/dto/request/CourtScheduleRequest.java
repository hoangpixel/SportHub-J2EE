package com.sporthub.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalTime;

@Getter
@Setter
public class CourtScheduleRequest {

    @NotNull(message = "dayOfWeek không được để trống")
    @Min(value = 1, message = "dayOfWeek phải từ 1 đến 7")
    @Max(value = 7, message = "dayOfWeek phải từ 1 đến 7")
    private Integer dayOfWeek;

    @NotNull(message = "openTime không được để trống")
    private LocalTime openTime;

    @NotNull(message = "closeTime không được để trống")
    private LocalTime closeTime;

    private Boolean isActive = true;
}
