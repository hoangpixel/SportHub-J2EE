package com.sporthub.dto.request;

public record MatchCreationRequest(
        Long tournamentId,
        Long roundId,
        int matchNumber,
        Long team1TournamentTeamId,
        Long team2TournamentTeamId,
        Long nextMatchId,
        String nextMatchSlot) {}
