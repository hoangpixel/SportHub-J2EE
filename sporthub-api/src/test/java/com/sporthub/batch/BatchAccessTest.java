package com.sporthub.batch;

import com.sporthub.batch.shared.BatchAccess;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.enums.UserStatus;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BatchAccessTest {
    @Test
    void accountInventoryRequiresBothAdminRoleAndViewUsersPermission() {
        var users = mock(UserRepository.class);
        var permissions = mock(PermissionRepository.class);
        var actor = new User();
        actor.setId(8L);
        var role = new Role();
        role.setName("STAFF");
        var link = new UserRole();
        link.setRole(role);
        actor.getUserRoles().add(link);
        var grant = new Permission();
        grant.setCode("VIEW_USERS");
        when(users.findByUsername("actor")).thenReturn(Optional.of(actor));
        when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of(grant));
        var access = new BatchAccess(users, permissions);
        assertThrows(SecurityException.class, () -> access.require("actor", "VIEW_USERS"));
        assertFalse(access.allows("actor", "VIEW_USERS"));
        role.setName("ADMIN");
        assertEquals(8L, access.require("actor", "VIEW_USERS"));
        assertTrue(access.allows("actor", "VIEW_USERS"));
        when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> access.require("actor", "VIEW_USERS"));
    }

    @Test
    void persistedActiveUserAndExactPermissionAreRequiredForEveryOperation() {
        var users = mock(UserRepository.class);
        var permissions = mock(PermissionRepository.class);
        var actor = new User();
        actor.setId(7L);
        actor.setUsername("actor");
        var grant = new Permission();
        grant.setCode("CREATE_USER");
        when(users.findByUsername("actor")).thenReturn(Optional.of(actor));
        when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of(grant));
        var access = new BatchAccess(users, permissions);
        assertEquals(7L, access.require("actor", "CREATE_USER"));
        assertThrows(SecurityException.class, () -> access.require("actor", "MANAGE_RANK_SEASONS"));
        actor.setStatus(UserStatus.INACTIVE);
        assertThrows(SecurityException.class, () -> access.require("actor", "CREATE_USER"));
        actor.setStatus(UserStatus.ACTIVE);
        when(permissions.findPermissionsByUsername("actor")).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> access.require("actor", "CREATE_USER"));
    }
}
