package com.sporthub.security;

import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class VenueManagementAccess {
    private VenueManagementAccess() {}

    public static boolean canManage(Long actingUserId, Long ownerId) {
        if (actingUserId == null) return false;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean admin =
                authentication != null
                        && authentication.isAuthenticated()
                        && authentication.getAuthorities().stream()
                                .anyMatch(
                                        authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        return admin || Objects.equals(actingUserId, ownerId);
    }
}
