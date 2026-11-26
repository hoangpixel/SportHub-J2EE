package com.sporthub.dto.request;

import com.sporthub.dto.response.CompetitiveMatchScore.Cards;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record MatchResultRequest(@NotNull @Min(0) Integer team1Score,
    @NotNull @Min(0) Integer team2Score,
    @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> team1PlayerIds,
    @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> team2PlayerIds,
    @PositiveOrZero Integer penaltiesHome, @PositiveOrZero Integer penaltiesAway,
    @Valid Cards homeCards, @Valid Cards awayCards) {
    public MatchResultRequest(Integer team1Score, Integer team2Score, List<Long> team1PlayerIds, List<Long> team2PlayerIds) {
        this(team1Score, team2Score, team1PlayerIds, team2PlayerIds, null, null, null, null);
    }
}
