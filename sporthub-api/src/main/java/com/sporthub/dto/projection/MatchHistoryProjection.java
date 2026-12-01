package com.sporthub.dto.projection;

import java.time.LocalDateTime;

public interface MatchHistoryProjection {
    Long getMatchId();
    String getSportName();
    String getTournamentName();
    String getRoundName();
    String getOpponentName();
    String getScore();
    String getResult();
    Integer getRatingBefore();
    Integer getRatingChange();
    Integer getRatingAfter();
    String getRankTierBefore();
    String getRankTierAfter();
    LocalDateTime getPlayedAt();
    String getPlayedAtText();
    Long getSeasonId();
    Boolean getRanked();
    String getHomePlayers();
    String getAwayPlayers();
}
