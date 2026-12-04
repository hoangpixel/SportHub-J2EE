package com.sporthub.service;

import com.sporthub.constant.*;
import com.sporthub.seeder.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreshAdminCatalogBootstrapTest {
    Set<String> codes(OneCommandDevelopmentBootstrapTest.Defaults f, String role) {
        return f.links.stream()
                .filter(l -> l.getRole().getName().equals(role))
                .map(l -> l.getPermission().getCode())
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void newAdminGetsExactly48PersistedMockLinksAndOtherRoleDefaultsStayDistinct() {
        var f = new OneCommandDevelopmentBootstrapTest.Defaults();
        f.database.run();
        assertEquals(new HashSet<>(Permissions.CATALOG), codes(f, Roles.ADMIN));
        assertEquals(
                48,
                f.links.stream()
                        .filter(link -> link.getRole().getName().equals(Roles.ADMIN))
                        .count());
        assertEquals(12, codes(f, Roles.USER).size());
        var owner = codes(f, Roles.OWNER);
        assertEquals(25, owner.size());
        assertTrue(
                owner.containsAll(
                        Set.of(
                                Permissions.MANAGE_TOURNAMENTS,
                                Permissions.DELETE_TOURNAMENTS,
                                Permissions.MANAGE_MATCHES,
                                Permissions.MODERATE_REVIEWS)));
        assertFalse(owner.contains(Permissions.MANAGE_VOUCHERS));
        assertEquals(14, codes(f, Roles.STAFF).size());
        for (String role : List.of(Roles.USER, Roles.OWNER, Roles.STAFF)) {
            assertTrue(
                    Collections.disjoint(
                            codes(f, role),
                            Set.of(
                                    Permissions.MANAGE_RANK_SEASONS,
                                    Permissions.FINALIZE_RANK_SEASONS,
                                    Permissions.VIEW_USER_SPORT_RANKS)));
        }
        assertEquals(47, Permissions.ADMIN_EFFECTIVE.size());
        assertFalse(Permissions.ADMIN_EFFECTIVE.contains(Permissions.VIEW_USER_SPORT_RANKS));
    }

    @Test
    void existingAdminRevocationsAndEmptyAssignmentsAreNeverBackfilled() {
        var f = new OneCommandDevelopmentBootstrapTest.Defaults();
        f.database.run();
        f.links.removeIf(
                l ->
                        l.getRole().getName().equals(Roles.ADMIN)
                                && Set.of(
                                                Permissions.VIEW_USER_SPORT_RANKS,
                                                Permissions.MANAGE_RANK_SEASONS)
                                        .contains(l.getPermission().getCode()));
        var before = Set.copyOf(codes(f, Roles.ADMIN));
        clearInvocations(f.rolePermissions);
        f.database.run();
        assertEquals(before, codes(f, Roles.ADMIN));
        verify(f.rolePermissions, never()).save(any());
        f.links.removeIf(l -> l.getRole().getName().equals(Roles.ADMIN));
        f.database.run();
        assertTrue(codes(f, Roles.ADMIN).isEmpty());
        verify(f.rolePermissions, never()).save(any());
    }

    @Test
    void metadataOnlySeederDoesNotGrantExistingRoles() {
        var f = new OneCommandDevelopmentBootstrapTest.Defaults();
        f.database.run();
        f.links.clear();
        clearInvocations(f.rolePermissions);
        new PermissionSeeder(f.permissionRepository, f.roleRepository, f.rolePermissions).seed();
        assertTrue(f.links.isEmpty());
        verify(f.rolePermissions, never()).save(any());
    }
}
