package com.sporthub.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.constant.Permissions;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthubrank.persistence.JpaSeasonAuthorization;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class SeasonPermissionConsistencyTest {
    UserRepository users = mock(UserRepository.class);
    PermissionRepository permissions = mock(PermissionRepository.class);
    CustomUserDetailsService service = new CustomUserDetailsService(users, permissions);
    User account;

    @BeforeEach
    void setup() {
        account = new User();
        account.setId(42L);
        account.setUsername("offline-operator");
        account.setEmail("operator@test.invalid");
        when(users.findWithRolesByUsername(account.getUsername())).thenReturn(Optional.of(account));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    void role(String name) {
        var role = new Role();
        role.setName(name);
        var link = new UserRole();
        link.setUser(account);
        link.setRole(role);
        account.getUserRoles().add(link);
    }

    Permission grant(String code) {
        var p = new Permission();
        p.setId(1L);
        p.setCode(code);
        return p;
    }

    CustomUserDetails load(String... persistedCodes) {
        when(permissions.findPermissionsByUsername(account.getUsername()))
                .thenReturn(Arrays.stream(persistedCodes).map(this::grant).toList());
        return (CustomUserDetails) service.loadUserByUsername(account.getUsername());
    }

    Set<String> authorities(CustomUserDetails user) {
        return user.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void activeAdminNeedsAnExplicitRefundGrantWithoutCreatingPermissionRows() {
        role("ADMIN");
        var actual = authorities(load());
        assertTrue(actual.contains("ROLE_ADMIN"));
        assertTrue(actual.containsAll(Permissions.ADMIN_EFFECTIVE));
        assertFalse(actual.contains(Permissions.VIEW_USER_SPORT_RANKS));
        assertFalse(actual.contains(Permissions.REFUND_PAYMENT));
        verify(permissions).findPermissionsByUsername(account.getUsername());
        verify(permissions, never()).save(any());
        assertTrue(authorities(load(Permissions.REFUND_PAYMENT)).contains(Permissions.REFUND_PAYMENT));
    }

    @Test
    void adminManageAssignmentDoesNotLimitEffectiveFinalize() {
        role("ADMIN");
        var actual = authorities(load(Permissions.MANAGE_RANK_SEASONS));
        assertTrue(actual.contains(Permissions.MANAGE_RANK_SEASONS));
        assertTrue(actual.contains(Permissions.FINALIZE_RANK_SEASONS));
    }

    @Test
    void adminFinalizeAssignmentDoesNotLimitEffectiveManagement() {
        role("ADMIN");
        var actual = authorities(load(Permissions.FINALIZE_RANK_SEASONS));
        assertTrue(actual.contains(Permissions.FINALIZE_RANK_SEASONS));
        assertTrue(actual.contains(Permissions.MANAGE_RANK_SEASONS));
    }

    @Test
    void nonAdminRoleNamesNeverImplyEitherGrantAndExistingPersistedPermissionsRemain() {
        for (var name : List.of("USER", "OWNER", "MANAGER", "STAFF")) {
            account.getUserRoles().clear();
            role(name);
            var actual = authorities(load(Permissions.VIEW_MATCHES));
            assertTrue(actual.contains(Permissions.VIEW_MATCHES));
            assertFalse(actual.contains(Permissions.MANAGE_RANK_SEASONS));
            assertFalse(actual.contains(Permissions.FINALIZE_RANK_SEASONS));
        }
    }

    @Test
    void nonAdminExplicitGrantsStayIndependent() {
        role("USER");
        var manage = authorities(load(Permissions.MANAGE_RANK_SEASONS));
        assertTrue(manage.contains(Permissions.MANAGE_RANK_SEASONS));
        assertFalse(manage.contains(Permissions.FINALIZE_RANK_SEASONS));
        var finalize = authorities(load(Permissions.FINALIZE_RANK_SEASONS));
        assertTrue(finalize.contains(Permissions.FINALIZE_RANK_SEASONS));
        assertFalse(finalize.contains(Permissions.MANAGE_RANK_SEASONS));
    }

    @Test
    void removedPersistedAdminRoleRemovesImplicitAuthoritiesOnNextDetailsLoad() {
        role("ADMIN");
        assertTrue(
                authorities(load(Permissions.FINALIZE_RANK_SEASONS))
                        .contains(Permissions.FINALIZE_RANK_SEASONS));
        account.getUserRoles().clear();
        role("USER");
        assertFalse(authorities(load()).contains(Permissions.FINALIZE_RANK_SEASONS));
        verify(permissions, never()).save(any());
    }

    @Test
    void inactiveAdminAndNonCanonicalRoleDoNotGainImplicitSeasonRights() {
        role("ADMIN");
        account.setStatus(com.sporthub.enums.UserStatus.INACTIVE);
        assertFalse(load().isEnabled());
        assertFalse(authorities(load()).contains(Permissions.FINALIZE_RANK_SEASONS));
        account.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        account.getUserRoles().clear();
        role("admin");
        assertFalse(authorities(load()).contains(Permissions.MANAGE_RANK_SEASONS));
        verify(permissions, never()).save(any());
    }

    @Test
    void jwtConstructionContainsOnlyResolvedSeasonAuthorities() {

        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) 7);
        var jwt = new JwtService();
        ReflectionTestUtils.setField(jwt, "jwtSecret", Base64.getEncoder().encodeToString(bytes));
        ReflectionTestUtils.setField(jwt, "jwtExpiration", 60000L);
        role("ADMIN");
        for (var codes :
                List.of(
                        List.<String>of(),
                        List.of(Permissions.MANAGE_RANK_SEASONS),
                        List.of(Permissions.FINALIZE_RANK_SEASONS))) {
            var details = load(codes.toArray(String[]::new));
            String token = jwt.generateToken(details, 42L, account.getEmail());
            var claims =
                    Jwts.parser()
                            .verifyWith(Keys.hmacShaKeyFor(bytes))
                            .build()
                            .parseSignedClaims(token)
                            .getPayload();
            var emitted = claims.get("permissions", List.class);
            assertTrue(emitted.contains(Permissions.MANAGE_RANK_SEASONS));
            assertTrue(emitted.contains(Permissions.FINALIZE_RANK_SEASONS));
            assertTrue(jwt.isTokenValid(token, details));
        }
    }

    @Test
    void forgedAdminAndFinalizeAuthoritiesCannotBypassActualPersistedGrantAdapter() {
        role("ADMIN");
        var details = load(Permissions.FINALIZE_RANK_SEASONS);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                details, null, details.getAuthorities()));
        var em = mock(EntityManager.class);
        var active = mock(Query.class);
        var grants = mock(Query.class);
        var roles = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(contains("FROM roles"))).thenReturn(roles);
        when(em.createNativeQuery(contains("FROM users"))).thenReturn(active);
        when(em.createNativeQuery(contains("FROM permissions"))).thenReturn(grants);
        when(active.setParameter(anyString(), any())).thenReturn(active);
        when(grants.setParameter(anyString(), any())).thenReturn(grants);
        when(active.getResultList()).thenReturn(List.of(42L));
        when(grants.getResultList()).thenReturn(List.of());
        boolean previous = TransactionSynchronizationManager.isActualTransactionActive();
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            assertFalse(
                    new JpaSeasonAuthorization(em)
                            .hasCurrentGrant(null, 42L, Grant.FINALIZE_RANK_SEASONS));
            verify(grants).setParameter("grant", Permissions.FINALIZE_RANK_SEASONS);
            verify(em, never()).persist(any());
            verify(em, never()).flush();
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(previous);
        }
    }
}
