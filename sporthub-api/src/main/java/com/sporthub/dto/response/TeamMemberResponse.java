package com.sporthub.dto.response;

import com.sporthub.enums.TeamMemberRole;

import java.time.LocalDateTime;

public record TeamMemberResponse(
        Long id,
        Long userId,
        String username,
        String email,
        TeamMemberRole role,
        LocalDateTime joinedAt
) {
}
