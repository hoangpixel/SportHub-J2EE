package com.sporthub.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.constant.Permissions;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.seeder.PermissionSeeder;
import com.sporthub.service.AccessControlService;
import java.util.*;
import org.junit.jupiter.api.*;

class AdminRankPermissionTest {
    UserRepository users = mock(UserRepository.class);
    PermissionRepository grants = mock(PermissionRepository.class);
    CustomUserDetailsService details = new CustomUserDetailsService(users, grants);

    Permission read() {
        var p = new Permission();
        p.setId(45L);
        p.setCode(Permissions.VIEW_USER_SPORT_RANKS);
        return p;
    }

    User account(String role) {
        var u = new User();
        u.setId(7L);
        u.setUsername("operator");
        u.setEmail("operator@test.invalid");
        var r = new Role();
        r.setId(2L);
        r.setName(role);
        var link = new UserRole();
        link.setUser(u);
        link.setRole(r);
        u.getUserRoles().add(link);
        when(users.findWithRolesByUsername("operator")).thenReturn(Optional.of(u));
        return u;
    }

    boolean allowed() {
        return details.loadUserByUsername("operator").getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(Permissions.VIEW_USER_SPORT_RANKS));
    }

    @Test
    void noRoleAutomaticallyReceivesNewGrantIncludingAdmin() {
        for (var name : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            account(name);
            when(grants.findPermissionsByUsername("operator")).thenReturn(List.of());
            assertFalse(allowed(), name);
        }
        assertFalse(Permissions.ALL.contains(Permissions.VIEW_USER_SPORT_RANKS));
        assertFalse(Permissions.ADMIN_EFFECTIVE.contains(Permissions.VIEW_USER_SPORT_RANKS));
        assertEquals(47, Permissions.ADMIN_EFFECTIVE.size());
        assertEquals(48, Permissions.CATALOG.size());
    }

    @Test
    void explicitGrantAndRevocationAreResolvedForEveryRole() {
        for (var name : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            account(name);
            when(grants.findPermissionsByUsername("operator"))
                    .thenReturn(List.of(read()), List.of());
            assertTrue(allowed(), name);
            assertFalse(allowed(), name);
        }
        verify(grants, never()).save(any());
    }

    @Test
    void adminRoleReadDoesNotAdvertiseUnassignedNewGrant() {
        var roles = mock(RoleRepository.class);
        var links = mock(RolePermissionRepository.class);
        var userRoles = mock(UserRoleRepository.class);
        var role = new Role();
        role.setId(2L);
        role.setName("ADMIN");
        when(roles.findAll()).thenReturn(List.of(role));
        var service = new AccessControlService(roles, grants, links, userRoles);
        assertFalse(
                service.getRoles()
                        .getFirst()
                        .getPermissions()
                        .contains(Permissions.VIEW_USER_SPORT_RANKS));
        var link = new RolePermission();
        link.setPermission(read());
        link.setRole(role);
        when(links.findByRole_Id(2L)).thenReturn(List.of(link));
        assertTrue(
                service.getRoles()
                        .getFirst()
                        .getPermissions()
                        .contains(Permissions.VIEW_USER_SPORT_RANKS));
        verify(links, never()).save(any());
    }

    @Test
    void seederAssignsFullCatalogOnlyForFreshAdmin() {
        var roles = mock(RoleRepository.class);
        var links = mock(RolePermissionRepository.class);
        for (var name : List.of("ADMIN", "OWNER", "STAFF", "USER")) {
            var r = new Role();
            r.setId((long) name.length());
            r.setName(name);
            when(roles.findByName(name)).thenReturn(Optional.of(r));
        }
        when(grants.findByCode(anyString()))
                .thenAnswer(
                        a -> {
                            var p = new Permission();
                            p.setId((long) Permissions.CATALOG.indexOf(a.getArgument(0)) + 1);
                            p.setCode(a.getArgument(0));
                            return Optional.of(p);
                        });
        new PermissionSeeder(grants, roles, links).seed(Set.of("ADMIN", "OWNER", "STAFF", "USER"));
        var saved = org.mockito.ArgumentCaptor.forClass(RolePermission.class);
        verify(links, atLeastOnce()).save(saved.capture());
        assertEquals(
                new HashSet<>(Permissions.CATALOG),
                saved.getAllValues().stream()
                        .filter(l -> "ADMIN".equals(l.getRole().getName()))
                        .map(l -> l.getPermission().getCode())
                        .collect(java.util.stream.Collectors.toSet()));
        assertTrue(
                saved.getAllValues().stream()
                        .filter(l -> !"ADMIN".equals(l.getRole().getName()))
                        .noneMatch(
                                l ->
                                        Permissions.VIEW_USER_SPORT_RANKS.equals(
                                                        l.getPermission().getCode())
                                                || Permissions.EXPLICIT_GRANT_ONLY.contains(
                                                        l.getPermission().getCode())));
        verify(grants, times(2)).findByCode(Permissions.VIEW_USER_SPORT_RANKS);
    }
}
