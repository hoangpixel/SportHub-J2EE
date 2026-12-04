package com.sporthub.dto.response;

import com.sporthub.entity.Team;
import java.time.LocalDateTime;

public record TeamResponse(
        long id,
        long sportId,
        String sportName,
        long ownerUserId,
        String name,
        String description,
        String logoUrl,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String ownerName,
        String ownerAvatarUrl) {
    public TeamResponse(
            long id,
            long sportId,
            String sportName,
            long ownerUserId,
            String name,
            String description,
            String logoUrl,
            String status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            String ownerName) {
        this(
                id,
                sportId,
                sportName,
                ownerUserId,
                name,
                description,
                logoUrl,
                status,
                createdAt,
                updatedAt,
                ownerName,
                null);
    }

    public TeamResponse(
            long id,
            long sportId,
            String sportName,
            long ownerUserId,
            String name,
            String description,
            String logoUrl,
            String status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        this(
                id,
                sportId,
                sportName,
                ownerUserId,
                name,
                description,
                logoUrl,
                status,
                createdAt,
                updatedAt,
                null);
    }

    public static TeamResponse from(Team team) {
        return new TeamResponse(
                team.getId(),
                team.getSport().getId(),
                team.getSport().getName(),
                team.getOwnerUser().getId(),
                team.getName(),
                team.getDescription(),
                team.getLogoUrl(),
                team.getStatus(),
                team.getCreatedAt(),
                team.getUpdatedAt(),
                ownerName(team),
                team.getOwnerUser().getProfile() == null
                        ? null
                        : team.getOwnerUser().getProfile().getAvatarUrl());
    }

    private static String ownerName(Team team) {
        var owner = team.getOwnerUser();
        var profile = owner.getProfile();
        return profile != null && profile.getFullName() != null && !profile.getFullName().isBlank()
                ? profile.getFullName()
                : owner.getUsername();
    }
}
