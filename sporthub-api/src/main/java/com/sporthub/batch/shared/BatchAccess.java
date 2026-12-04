package com.sporthub.batch.shared;

import com.sporthub.constant.Permissions;
import com.sporthub.constant.Roles;
import com.sporthub.repository.*;
import com.sporthub.enums.UserStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class BatchAccess {
    private final UserRepository users;
    private final PermissionRepository permissions;

    public BatchAccess(UserRepository users, PermissionRepository permissions) {
        this.users = users;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public long require(String username, String permission) {
        var user =
                users.findByUsername(username)
                        .orElseThrow(() -> new SecurityException("BATCH_FORBIDDEN"));
        if (user.getStatus() != UserStatus.ACTIVE
                || permissions.findPermissionsByUsername(username).stream()
                        .noneMatch(p -> permission.equals(p.getCode())))
            throw new SecurityException("BATCH_FORBIDDEN");

        if (Permissions.VIEW_USERS.equals(permission)
                && user.getUserRoles().stream()
                        .noneMatch(
                                link ->
                                        link.getRole() != null
                                                && Roles.ADMIN.equals(link.getRole().getName())))
            throw new SecurityException("BATCH_FORBIDDEN");
        return user.getId();
    }

    @Transactional(readOnly = true)
    public boolean allows(String username, String permission) {
        try {
            require(username, permission);
            return true;
        } catch (SecurityException denied) {
            return false;
        }
    }
}
