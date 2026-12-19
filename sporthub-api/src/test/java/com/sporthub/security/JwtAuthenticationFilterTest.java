package com.sporthub.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {
    @Mock private CustomUserDetailsService userDetailsService;
    private JwtService jwtService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        jwtService = new JwtService();
        ReflectionTestUtils.setField(
                jwtService, "jwtSecret", Base64.getEncoder().encodeToString(new byte[32]));
        ReflectionTestUtils.setField(jwtService, "jwtExpiration", 60000L);
        filter = new JwtAuthenticationFilter(jwtService, userDetailsService);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({
        "DISABLED, false", "LOCKED, false", "ACCOUNT_EXPIRED, false", "CREDENTIALS_EXPIRED, false",
        "DISABLED, true", "LOCKED, true", "ACCOUNT_EXPIRED, true", "CREDENTIALS_EXPIRED, true"
    })
    void issuedTokenIsRejectedWhenCurrentAccountBecomesInvalid(String status, boolean staleContext)
            throws Exception {
        UserDetails active = account("USER").build();
        String token = jwtService.generateToken(active, 1L, "jwt@example.com");
        when(userDetailsService.loadUserByUsername("jwtuser")).thenReturn(active);
        request(
                token,
                authentication -> {
                    assertNotNull(authentication);
                    assertTrue(authentication.isAuthenticated());
                    assertSame(active, authentication.getPrincipal());
                });

        User.UserBuilder changed = account("USER");
        switch (status) {
            case "DISABLED" -> changed.disabled(true);
            case "LOCKED" -> changed.accountLocked(true);
            case "ACCOUNT_EXPIRED" -> changed.accountExpired(true);
            case "CREDENTIALS_EXPIRED" -> changed.credentialsExpired(true);
            default -> throw new IllegalArgumentException(status);
        }
        when(userDetailsService.loadUserByUsername("jwtuser")).thenReturn(changed.build());
        if (staleContext) {
            seedStaleAuthentication();
        } else {
            SecurityContextHolder.clearContext();
        }
        request(token, authentication -> assertNull(authentication));
        verify(userDetailsService, times(2)).loadUserByUsername("jwtuser");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "OWNER", "ADMIN"})
    void validRoleUsesCurrentAuthorities(String role) throws Exception {
        UserDetails current = account(role).build();
        when(userDetailsService.loadUserByUsername("jwtuser")).thenReturn(current);
        String token = jwtService.generateToken(current, 1L, "jwt@example.com");
        request(
                token,
                authentication -> {
                    assertNotNull(authentication);
                    assertTrue(authentication.isAuthenticated());
                    assertSame(current, authentication.getPrincipal());
                    assertEquals(
                            Set.copyOf(current.getAuthorities()),
                            Set.copyOf(authentication.getAuthorities()));
                });
    }

    @Test
    void currentAuthoritiesReplaceOldJwtClaimsAndStaleAuthentication() throws Exception {
        String token = jwtService.generateToken(account("ADMIN").build(), 1L, "jwt@example.com");
        UserDetails current = account("USER").build();
        when(userDetailsService.loadUserByUsername("jwtuser")).thenReturn(current);
        seedStaleAuthentication();
        request(
                token,
                authentication -> {
                    assertNotNull(authentication);
                    assertSame(current, authentication.getPrincipal());
                    assertEquals(
                            Set.copyOf(current.getAuthorities()),
                            Set.copyOf(authentication.getAuthorities()));
                    assertFalse(
                            authentication.getAuthorities().stream()
                                    .anyMatch(
                                            authority ->
                                                    authority.getAuthority().equals("ROLE_ADMIN")));
                });
        verify(userDetailsService).loadUserByUsername("jwtuser");
    }

    @Test
    void removedUserClearsStaleAuthenticationAndContinuesUnauthenticated() throws Exception {
        String token = jwtService.generateToken(account("USER").build(), 1L, "jwt@example.com");
        when(userDetailsService.loadUserByUsername("jwtuser"))
                .thenThrow(new UsernameNotFoundException("Account removed"));
        seedStaleAuthentication();
        request(token, authentication -> assertNull(authentication));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService).loadUserByUsername("jwtuser");
    }

    @Test
    void malformedTokenClearsStaleAuthentication() throws Exception {
        seedStaleAuthentication();
        request("not-a-jwt", authentication -> assertNull(authentication));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void mismatchedUserDetailsCannotRetainStaleAuthentication() throws Exception {
        String token = jwtService.generateToken(account("USER").build(), 1L, "jwt@example.com");
        when(userDetailsService.loadUserByUsername("jwtuser"))
                .thenReturn(
                        User.withUsername("otheruser").password("unused").roles("USER").build());
        seedStaleAuthentication();
        request(token, authentication -> assertNull(authentication));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService).loadUserByUsername("jwtuser");
    }

    @Test
    void missingBearerTokenContinuesWithoutAuthentication() throws Exception {
        request(null, authentication -> assertNull(authentication));
        verifyNoInteractions(userDetailsService);
    }

    private User.UserBuilder account(String role) {
        return User.withUsername("jwtuser").password("unused").roles(role);
    }

    private void seedStaleAuthentication() {
        UserDetails stale = account("ADMIN").build();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                stale, null, stale.getAuthorities()));
    }

    private void request(String token, Consumer<Authentication> assertion) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/me");
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }
        boolean[] continued = {false};
        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> {
                    continued[0] = true;
                    assertion.accept(SecurityContextHolder.getContext().getAuthentication());
                });
        assertTrue(continued[0]);
    }
}
