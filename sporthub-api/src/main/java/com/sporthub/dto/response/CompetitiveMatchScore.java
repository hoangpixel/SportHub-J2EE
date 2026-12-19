package com.sporthub.dto.response;

import jakarta.validation.constraints.PositiveOrZero;

public record CompetitiveMatchScore(
        Integer penaltiesHome, Integer penaltiesAway, Cards homeCards, Cards awayCards) {
    public record Cards(
            @PositiveOrZero int yellow,
            @PositiveOrZero int indirectRed,
            @PositiveOrZero int directRed) {
        public int fairPlay() {
            return -yellow - 3 * indirectRed - 4 * directRed;
        }
    }
}
