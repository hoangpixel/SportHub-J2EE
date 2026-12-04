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
    @lombok.Setter private String ownTeamName;
    @lombok.Setter private String evidenceStatus;
    @lombok.Setter private String seasonName;
    @lombok.Setter private String matchName;

    public MatchHistoryResponse(
            Long matchId,
            String sportName,
            String tournamentName,
            String roundName,
            String opponentName,
            String score,
            MatchResult result,
            Integer ratingBefore,
            Integer ratingChange,
            Integer ratingAfter,
            String rankTierBefore,
            String rankTierAfter,
            LocalDateTime playedAt,
            Long seasonId,
            Boolean ranked,
            String homePlayers,
            String awayPlayers,
            String ownTeamName,
            String evidenceStatus) {
        this(
                matchId,
                sportName,
                tournamentName,
                roundName,
                opponentName,
                score,
                result,
                ratingBefore,
                ratingChange,
                ratingAfter,
                rankTierBefore,
                rankTierAfter,
                playedAt,
                seasonId,
                ranked,
                homePlayers,
                awayPlayers,
                ownTeamName,
                evidenceStatus,
                null,
                null);
    }

    public MatchHistoryResponse(
            Long matchId,
            String sportName,
            String tournamentName,
            String roundName,
            String opponentName,
            String score,
            MatchResult result,
            Integer ratingBefore,
            Integer ratingChange,
            Integer ratingAfter,
            String rankTierBefore,
            String rankTierAfter,
            LocalDateTime playedAt,
            Long seasonId,
            Boolean ranked,
            String homePlayers,
            String awayPlayers) {
        this(
                matchId,
                sportName,
                tournamentName,
                roundName,
                opponentName,
                score,
                result,
                ratingBefore,
                ratingChange,
                ratingAfter,
                rankTierBefore,
                rankTierAfter,
                playedAt,
                seasonId,
                ranked,
                homePlayers,
                awayPlayers,
                null,
                null);
    }
}
