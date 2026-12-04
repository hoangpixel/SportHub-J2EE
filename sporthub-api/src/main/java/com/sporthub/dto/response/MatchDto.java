package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record MatchDto(
        Long id,
        Long tournamentId,
        String tournamentName,
        Long roundId,
        String roundName,
        Long team1TournamentTeamId,
        String team1Name,
        Long team2TournamentTeamId,
        String team2Name,
        Integer team1Score,
        Integer team2Score,
        Long winnerTournamentTeamId,
        Long nextMatchId,
        String nextMatchSlot,
        String status,
        LocalDateTime scheduledStartAt,
        LocalDateTime scheduledEndAt,
        LocalDateTime actualStartAt,
        LocalDateTime actualEndAt,
        Long resultEnteredBy,
        LocalDateTime resultEnteredAt,
        LocalDateTime ratingProcessedAt,
        Integer matchNumber,
        Long courtId) {}
