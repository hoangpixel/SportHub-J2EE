package com.sporthub.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public record TournamentWriteRequest(
        @NotNull @Positive Long sportId,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 10000) String description,
        @Positive Long venueId,
        @Digits(integer = 10, fraction = 2) @PositiveOrZero BigDecimal entryFee,
        @Min(1) @Max(1440) Integer matchDurationMinutes,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull LocalDate registrationStart,
        @NotNull LocalDate registrationEnd,
        @Valid Options options,
        Boolean isRanked,
        Integer maxTeams,
        String bracketType) {
    public TournamentWriteRequest {
        entryFee = entryFee == null ? BigDecimal.ZERO : entryFee;
        options = options == null ? Options.DEFAULT : options;
        isRanked = isRanked == null ? true : isRanked;
        maxTeams = maxTeams == null ? 8 : maxTeams;
        bracketType = bracketType == null ? "SINGLE_ELIMINATION" : bracketType;
    }

    public record Options(
            @Min(0) @Max(1) int fourTeams,
            @Min(0) @Max(1) int twelveTeams,
            boolean hasFinal,
            boolean hasThirdPlace,
            @Min(0) @Max(1) int tieBreaker) {
        public static final Options DEFAULT = new Options(0, 0, false, false, 0);
    }
}
