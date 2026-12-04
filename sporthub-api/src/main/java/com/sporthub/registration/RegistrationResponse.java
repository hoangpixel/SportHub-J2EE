package com.sporthub.registration;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public record RegistrationResponse(
        Long id,
        Long tournamentId,
        String tournamentName,
        Long teamId,
        String teamName,
        String status,
        Long submittedBy,
        String policyVersion,
        Instant rosterLockedAt,
        LocalDateTime registeredAt,
        Long reviewedBy,
        Instant reviewedAt,
        String decisionReason,
        List<Member> roster) {
    public record Member(
            Long userId,
            String username,
            Integer ratingPoints,
            String rankCode,
            String rankVersion,
            Instant rankCalculatedAt) {}
}
