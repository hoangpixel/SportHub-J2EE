package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.Role;
import com.sporthub.dto.request.UpdateRolePermissionsRequest;
import com.sporthub.repository.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AccessControlServiceTest {
    RoleRepository roles = mock(RoleRepository.class);
    PermissionRepository permissions = mock(PermissionRepository.class);
    RolePermissionRepository links = mock(RolePermissionRepository.class);
    UserRoleRepository users = mock(UserRoleRepository.class);
    AccessControlService service = new AccessControlService(roles,permissions,links,users);
    @Test void adminPermissionsCannotBeRemoved() {
        Role role = new Role(); role.setId(1L); role.setName("ADMIN"); when(roles.findById(1L)).thenReturn(Optional.of(role));
        var request = new UpdateRolePermissionsRequest(); request.setPermissionCodes(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.updateRolePermissions(1L, request));
        verifyNoInteractions(links);
    }
    @Test void unknownPermissionIsRejectedBeforeDeletingExistingGrants() {
        Role role = new Role(); role.setId(2L); role.setName("STAFF"); when(roles.findById(2L)).thenReturn(Optional.of(role));
        var request = new UpdateRolePermissionsRequest(); request.setPermissionCodes(List.of("UNKNOWN_PERMISSION"));
        assertThrows(IllegalArgumentException.class, () -> service.updateRolePermissions(2L, request)); verifyNoInteractions(links);
    }
}
