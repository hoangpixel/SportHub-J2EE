package com.sporthub.dto.response;

import com.sporthub.enums.MatchResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class MatchHistoryResponse {

    private Long matchId;
    private String sportName;
    private String tournamentName;
    private String roundName;
    private String opponentName;
    private String score;
    private MatchResult result;
    private Integer ratingBefore;
    private Integer ratingChange;
    private Integer ratingAfter;
    private String rankTierBefore;
    private String rankTierAfter;
    private LocalDateTime playedAt;
    private Long seasonId;
    private Boolean ranked;
    private String homePlayers;
    private String awayPlayers;
}
