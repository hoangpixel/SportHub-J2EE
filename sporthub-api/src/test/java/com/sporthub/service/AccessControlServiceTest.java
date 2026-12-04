package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.Role;
import com.sporthub.entity.Permission;
import com.sporthub.entity.RolePermission;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.UpdateRolePermissionsRequest;
import com.sporthub.repository.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AccessControlServiceTest {
    RoleRepository roles = mock(RoleRepository.class);
    PermissionRepository permissions = mock(PermissionRepository.class);
    RolePermissionRepository links = mock(RolePermissionRepository.class);
    UserRoleRepository users = mock(UserRoleRepository.class);
    AccessControlService service = new AccessControlService(roles, permissions, links, users);

    @Test
    void adminPermissionsCannotBeRemoved() {
        Role role = new Role();
        role.setId(1L);
        role.setName("ADMIN");
        when(roles.findById(1L)).thenReturn(Optional.of(role));
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of());
        assertThrows(
                IllegalArgumentException.class, () -> service.updateRolePermissions(1L, request));
        verifyNoInteractions(links);
    }

    @Test
    void unknownPermissionIsRejectedBeforeDeletingExistingGrants() {
        Role role = new Role();
        role.setId(2L);
        role.setName("STAFF");
        when(roles.findById(2L)).thenReturn(Optional.of(role));
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of("UNKNOWN_PERMISSION"));
        assertThrows(
                IllegalArgumentException.class, () -> service.updateRolePermissions(2L, request));
        verifyNoInteractions(links);
    }

    Permission row(String code, long id) {
        var value = new Permission();
        value.setId(id);
        value.setCode(code);
        value.setDescription("Stored description for " + code);
        return value;
    }

    Role role(String name) {
        var role = new Role();
        role.setId(2L);
        role.setName(name);
        return role;
    }

    RolePermission link(Role role, Permission permission) {
        var link = new RolePermission();
        link.setRole(role);
        link.setPermission(permission);
        return link;
    }

    void provisionedCatalogStubs() {
        long id = 1;
        for (var code : Permissions.CATALOG)
            when(permissions.findByCode(code)).thenReturn(Optional.of(row(code, id++)));
    }

    void noAssignmentWrites() {
        verify(permissions, never()).save(any());
        verify(links, never()).save(any());
        verify(links, never()).deleteAll(anyIterable());
    }

    @Test
    void seasonCatalogIsCompleteUniqueAndExcludedFromImplicitBootstrap() {
        assertEquals("MANAGE_RANK_SEASONS", Permissions.MANAGE_RANK_SEASONS);
        assertEquals("FINALIZE_RANK_SEASONS", Permissions.FINALIZE_RANK_SEASONS);
        assertEquals(Permissions.CATALOG.size(), new HashSet<>(Permissions.CATALOG).size());
        assertEquals(45, Permissions.ALL.size());
        assertEquals(48, Permissions.CATALOG.size());
        for (var code : Permissions.EXPLICIT_GRANT_ONLY) {
            assertEquals(1, Collections.frequency(Permissions.CATALOG, code));
            assertFalse(Permissions.ALL.contains(code));
        }
        assertNotEquals(Permissions.MANAGE_RANK_SEASONS, Permissions.FINALIZE_RANK_SEASONS);
        assertThrows(
                UnsupportedOperationException.class, () -> Permissions.CATALOG.add("UNAPPROVED"));
    }

    @Test
    void catalogReadReturnsRealIdsAndSeasonDescriptionsWithoutWritingOrAssigning() {
        provisionedCatalogStubs();
        var result = service.getPermissions();
        assertEquals(Permissions.CATALOG, result.stream().map(r -> r.getCode()).toList());
        var manage =
                result.stream()
                        .filter(r -> r.getCode().equals(Permissions.MANAGE_RANK_SEASONS))
                        .findFirst()
                        .orElseThrow();
        var finalize =
                result.stream()
                        .filter(r -> r.getCode().equals(Permissions.FINALIZE_RANK_SEASONS))
                        .findFirst()
                        .orElseThrow();
        assertTrue(manage.getId() > 0);
        assertTrue(finalize.getId() > 0);
        assertTrue(manage.getDescription().contains("không bao gồm"));
        assertTrue(finalize.getDescription().contains("ADMIN có quyền hiệu lực"));
        assertTrue(finalize.getDescription().contains("tài khoản khác cần grant riêng"));
        noAssignmentWrites();
        verifyNoInteractions(roles, links, users);
    }

    @Test
    void missingSeasonPermissionRowFailsCatalogClosedWithoutProvisioning() {
        provisionedCatalogStubs();
        when(permissions.findByCode(Permissions.FINALIZE_RANK_SEASONS))
                .thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> service.getPermissions());
        noAssignmentWrites();
        verifyNoInteractions(roles, links, users);
    }

    @Test
    void adminRoleListingShowsEffectiveCatalogWithoutClaimingOrCreatingLinks() {
        var admin = role("ADMIN");
        when(roles.findAll()).thenReturn(List.of(admin));
        var result = service.getRoles().getFirst();
        assertEquals(Permissions.ADMIN_EFFECTIVE, result.getPermissions());
        noAssignmentWrites();
        verify(links).findByRole_Id(2L);
        verifyNoInteractions(permissions);
    }

    @Test
    void adminEffectiveRightsDoNotDependOnAnExplicitSeasonLink() {
        var admin = role("ADMIN");
        when(roles.findAll()).thenReturn(List.of(admin));
        assertEquals(47, service.getRoles().getFirst().getPermissions().size());
        noAssignmentWrites();
        verify(links).findByRole_Id(2L);
        verifyNoInteractions(permissions);
    }

    @Test
    void missingExplicitSaveRowCannotDeleteOrInventGrants() {
        var staff = role("STAFF");
        when(roles.findById(2L)).thenReturn(Optional.of(staff));
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of(Permissions.MANAGE_RANK_SEASONS));
        when(permissions.findByCode(Permissions.MANAGE_RANK_SEASONS)).thenReturn(Optional.empty());
        assertThrows(
                com.sporthub.exception.ResourceNotFoundException.class,
                () -> service.updateRolePermissions(2L, request));
        verifyNoInteractions(links);
        verify(permissions, never()).save(any());
    }

    @Test
    void legacyPermissionCodesSaveStillDeduplicatesAndPreservesExistingAssignments() {
        var staff = role("STAFF");
        var view = row(Permissions.VIEW_MATCHES, 3);
        var existing = link(staff, view);
        when(roles.findById(2L)).thenReturn(Optional.of(staff));
        when(permissions.findByCode(Permissions.VIEW_MATCHES)).thenReturn(Optional.of(view));
        when(links.findByRole_Id(2L)).thenReturn(List.of(existing));
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of(Permissions.VIEW_MATCHES, Permissions.VIEW_MATCHES));
        assertEquals(
                List.of(Permissions.VIEW_MATCHES),
                service.updateRolePermissions(2L, request).getPermissions());
        verify(permissions).findByCode(Permissions.VIEW_MATCHES);
        verify(links, never()).save(any());
        verify(links).deleteAll(List.of());
    }

    @Test
    void explicitManualSaveUsesOnlyRequestedProvisionedGrantAndNeverInfersFinalize() {

        var staff = role("STAFF");
        var manage = row(Permissions.MANAGE_RANK_SEASONS, 43);
        var saved = link(staff, manage);
        when(roles.findById(2L)).thenReturn(Optional.of(staff));
        when(permissions.findByCode(Permissions.MANAGE_RANK_SEASONS))
                .thenReturn(Optional.of(manage));
        when(links.findByRole_Id(2L)).thenReturn(List.of(), List.of(saved));
        var request = new UpdateRolePermissionsRequest();
        request.setPermissionCodes(List.of(Permissions.MANAGE_RANK_SEASONS));
        assertEquals(
                List.of(Permissions.MANAGE_RANK_SEASONS),
                service.updateRolePermissions(2L, request).getPermissions());
        var captured = org.mockito.ArgumentCaptor.forClass(RolePermission.class);
        verify(links).save(captured.capture());
        assertEquals(manage, captured.getValue().getPermission());
        verify(permissions, never()).findByCode(Permissions.FINALIZE_RANK_SEASONS);
        verify(permissions, never()).save(any());
    }
}
