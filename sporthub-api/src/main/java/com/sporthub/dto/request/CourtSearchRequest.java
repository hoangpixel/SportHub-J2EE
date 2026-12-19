package com.sporthub.dto.request;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

@Getter
@Setter
public class CourtSearchRequest {
    private String keyword;
    private Long sportId;
    private Long venueId;
    private String city;
    private String district;
    private String ward;
    private String courtType;

    @Min(1)
    private Integer minCapacity;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
    private LocalTime startTime;

    @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
    private LocalTime endTime;

    @DecimalMin("0.00")
    private BigDecimal minPrice;

    @DecimalMin("0.00")
    private BigDecimal maxPrice;

    @Min(0)
    private int page = 0;

    @Min(1)
    @Max(100)
    private int size = 12;

    private String sortBy = "name";
    private String direction = "asc";
}
