package com.sporthub.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;
import java.math.BigDecimal;

@Getter
@AllArgsConstructor
public class CourtResponse {

    private Long id;
    private Long venueId;
    private String venueName;
    private Long sportId;
    private String sportName;
    private String name;
    private String description;
    private String imageUrl;
    private String courtType;
    private Integer capacity;
    private BigDecimal pricePerHour;
    private BigDecimal peakPricePerHour;
    private java.time.LocalTime peakStartTime;
    private java.time.LocalTime peakEndTime;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private boolean openPlayEnabled;
    private int openPlayMaxCapacity;
    private int openPlayCloseBeforeMinutes;
    private boolean recurringEnabled;
}
