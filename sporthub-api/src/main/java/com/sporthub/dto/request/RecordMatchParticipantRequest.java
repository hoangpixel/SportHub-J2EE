package com.sporthub.dto.request;

import com.sporthub.enums.MatchResult;

public record RecordMatchParticipantRequest(
        Long matchId,
        Long userId,
        Long tournamentTeamId,
        MatchResult result,
        Integer ratingBefore,
        Integer ratingChange,
        Integer ratingAfter,
        String rankTierBefore,
        String rankTierAfter) {}
