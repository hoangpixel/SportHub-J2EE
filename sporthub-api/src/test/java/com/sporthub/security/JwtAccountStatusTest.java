package com.sporthub.security;

import com.sporthub.config.SecurityConfig;
import com.sporthub.controller.UserController;
import com.sporthub.entity.Role;
import com.sporthub.entity.User;
import com.sporthub.entity.UserRole;
import com.sporthub.enums.UserStatus;
import com.sporthub.repository.PermissionRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.MatchHistoryService;
import com.sporthub.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
        value = UserController.class,
        properties = {
            "jwt.secret=YXBpLXRlc3Qtb25seS0yMDI2MTEyMC0wMTIzNDU2Nzg5LWFiY2RlZg==",
            "jwt.expiration=3600000"
        })
@Import({
    SecurityConfig.class,
    JwtAuthenticationFilter.class,
    JwtService.class,
    CustomUserDetailsService.class
})
class JwtAccountStatusTest {
    private static final String SECRET = "YXBpLXRlc3Qtb25seS0yMDI2MTEyMC0wMTIzNDU2Nzg5LWFiY2RlZg==";

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwtService;
    @Autowired private CustomUserDetailsService detailsService;
    @MockBean private UserRepository users;
    @MockBean private PermissionRepository permissions;
    @MockBean private PasswordEncoder passwordEncoder;
    @MockBean private UserService userService;
    @MockBean private MatchHistoryService matchHistoryService;

    @ParameterizedTest
    @ValueSource(strings = {"USER", "OWNER", "STAFF", "ADMIN"})
    void existingJwtIsRejectedImmediatelyAfterDeactivationForEveryRole(String roleName)
            throws Exception {
        User account = account(roleName);
        String token = token(account);
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        account.setStatus(UserStatus.INACTIVE);
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("status").value(401));
        verify(userService, times(1)).getCurrentUser(account.getUsername());

        account.setStatus(UserStatus.ACTIVE);
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        verify(users, times(4)).findWithRolesByUsername(account.getUsername());
        verify(userService, times(2)).getCurrentUser(account.getUsername());
    }

    @Test
    void tokenValidationRejectsDisabledDetailsEvenWithValidSignatureAndExpiry() {
        User account = account("USER");
        String token = token(account);
        assertTrue(
                jwtService.isTokenValid(
                        token, detailsService.loadUserByUsername(account.getUsername())));
        account.setStatus(UserStatus.INACTIVE);
        assertFalse(
                jwtService.isTokenValid(
                        token, detailsService.loadUserByUsername(account.getUsername())));
    }

    @Test
    void deletedAccountJwtReturnsUnauthorizedInsteadOfAnUnhandledLookupError() throws Exception {
        User account = account("USER");
        String token = token(account);
        when(users.findWithRolesByUsername(account.getUsername())).thenReturn(Optional.empty());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("status").value(401));
        verifyNoInteractions(userService);
    }

    @Test
    void invalidSignatureStillReturnsUnauthorized() throws Exception {
        User account = account("USER");
        String token = token(account);
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token + "invalid"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userService);
    }

    @Test
    void expiredTokenStillReturnsUnauthorized() throws Exception {
        String expired =
                Jwts.builder()
                        .subject("jwt-account")
                        .expiration(new Date(System.currentTimeMillis() - 60000))
                        .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)))
                        .compact();
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(users, userService);
    }

    @Test
    void missingTokenStillReturnsUnauthorized() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        verifyNoInteractions(users, userService);
    }

    private User account(String roleName) {
        User account = new User();
        account.setId(7L);
        account.setUsername("jwt-account");
        account.setEmail("jwt-account@example.test");
        account.setPasswordHash("test-only");
        account.setStatus(UserStatus.ACTIVE);
        Role role = new Role();
        role.setName(roleName);
        UserRole assignment = new UserRole();
        assignment.setUser(account);
        assignment.setRole(role);
        account.getUserRoles().add(assignment);
        when(users.findWithRolesByUsername(account.getUsername())).thenReturn(Optional.of(account));
        return account;
    }

    private String token(User account) {
        return jwtService.generateToken(
                detailsService.loadUserByUsername(account.getUsername()),
                account.getId(),
                account.getEmail());
    }
}
