package com.sporthub.dto.response;

import java.util.List;

public record TeamResponse(
        Long id,
        String name,
        String description,
        String logoUrl,
        String status,
        Long sportId,
        String sportName,
        Long ownerUserId,
        String ownerUsername,
        String currentUserRole,
        boolean canManage,
        List<TeamMemberResponse> members
) {
}
