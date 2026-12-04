package com.sporthub.dto.request;

import jakarta.validation.constraints.*;
import java.util.List;

public record MatchResultRequest(
        @NotNull @Min(0) Integer team1Score,
        @NotNull @Min(0) Integer team2Score,
        @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> team1PlayerIds,
        @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> team2PlayerIds) {}
