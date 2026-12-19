package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.*;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class GoogleAuthServiceTest {
    @Mock GoogleTokenVerifier verifier;
    @Mock UserAuthProviderRepository providers;
    @Mock UserRepository users;
    @Mock RoleRepository roles;
    @Mock UserRoleRepository userRoles;
    @Mock CustomUserDetailsService details;
    @Mock JwtService jwt;
    @Mock PasswordEncoder encoder;
    @Mock UserProfileRepository profiles;
    @Mock jakarta.persistence.EntityManager em;
    @Mock AccountRankInitialization rankInitialization;
    @Mock AccountRankInitialization.Prepared rankScope;
    @InjectMocks GoogleAuthService service;
    GoogleIdToken.Payload claims;
    User user;

    @BeforeEach
    void setup() {
        lenient().when(rankInitialization.prepare()).thenReturn(rankScope);
        claims = new GoogleIdToken.Payload();
        claims.setSubject("google-sub");
        claims.setEmail("u@test.com");
        claims.setEmailVerified(true);
        user = new User();
        user.setId(7L);
        user.setUsername("customer");
        user.setEmail("u@test.com");
    }

    void token() {
        when(verifier.verify("token")).thenReturn(claims);
    }

    void session() {
        var d =
                org.springframework.security.core.userdetails.User.withUsername("customer")
                        .password("")
                        .roles("USER")
                        .build();
        when(details.loadUserByUsername(anyString())).thenReturn(d);
        when(jwt.generateToken(any(), eq(7L), anyString())).thenReturn("sporthub-jwt");
    }

    @Test
    void linkedAccountUsesExistingInternalSession() {
        token();
        var p = new UserAuthProvider();
        p.setUser(user);
        when(providers.findByProviderAndProviderSubject("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(p));
        session();
        var result = service.login("token");
        assertEquals("sporthub-jwt", result.getAccessToken());
        assertEquals(7L, result.getUserId());
        verify(users, never()).save(any());
        verifyNoInteractions(rankInitialization, rankScope);
    }

    @Test
    void emailCollisionNeverAutoLinks() {
        token();
        when(users.findByEmailIgnoreCase("u@test.com")).thenReturn(Optional.of(user));
        assertThrows(ConflictException.class, () -> service.login("token"));
        verify(providers, never()).saveAndFlush(any());
        verify(jwt, never()).generateToken(any(), any(), any());
    }

    @Test
    void newGoogleOnlyAccountHasNoPasswordAndOnlyUserRole() {
        token();
        when(users.save(any()))
                .thenAnswer(
                        i -> {
                            User u = i.getArgument(0);
                            u.setId(7L);
                            return u;
                        });
        var role = new Role();
        role.setId(2L);
        role.setName("USER");
        when(roles.findByName("USER")).thenReturn(Optional.of(role));
        when(userRoles.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        session();
        var response = service.login("token");
        var captor = ArgumentCaptor.forClass(User.class);
        verify(users).save(captor.capture());
        verify(rankScope).initialize(captor.getValue());
        var order = inOrder(rankInitialization, users, rankScope);
        order.verify(rankInitialization).prepare();
        order.verify(users).save(any());
        order.verify(rankScope).initialize(any());
        assertNull(captor.getValue().getPasswordHash());
        assertNotNull(captor.getValue().getProfile());
        assertTrue(captor.getValue().getUsername().matches("[a-zA-Z0-9]{4,50}"));
        assertEquals(List.of("ROLE_USER"), response.getRoles());
        verify(roles, never()).findByName("ADMIN");
        verify(providers).saveAndFlush(any());
    }

    @Test
    void rankFailureOnFirstGoogleAccountNeverIssuesSuccessfulLogin() {
        token();
        when(users.save(any()))
                .thenAnswer(
                        call -> {
                            User u = call.getArgument(0);
                            u.setId(7L);
                            return u;
                        });
        var role = new Role();
        role.setId(1L);
        role.setName("USER");
        when(roles.findByName("USER")).thenReturn(Optional.of(role));
        when(userRoles.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        doThrow(new IllegalStateException("injected initialization"))
                .when(rankScope)
                .initialize(any());
        assertThrows(IllegalStateException.class, () -> service.login("token"));
        verify(jwt, never()).generateToken(any(), any(), any());
    }

    @Test
    void disabledAccountCannotLogin() {
        token();
        user.setStatus(UserStatus.INACTIVE);
        var p = new UserAuthProvider();
        p.setUser(user);
        when(providers.findByProviderAndProviderSubject(anyString(), anyString()))
                .thenReturn(Optional.of(p));
        assertThrows(DisabledException.class, () -> service.login("token"));
        verify(jwt, never()).generateToken(any(), any(), any());
    }

    @Test
    void invalidTokenNeverCreatesUser() {
        when(verifier.verify("fake")).thenThrow(new BadCredentialsException("Invalid Google"));
        assertThrows(BadCredentialsException.class, () -> service.login("fake"));
        verifyNoInteractions(users, providers);
    }

    @Test
    void linkRequiresCurrentAccountPassword() {
        user.setPasswordHash("hash");
        when(users.findByUsername("customer")).thenReturn(Optional.of(user));
        when(encoder.matches("wrong", "hash")).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> service.link("customer", "token", "wrong"));
        verifyNoInteractions(verifier, providers);
    }

    @Test
    void linkVerifiedIdentityAfterReauthentication() {
        user.setPasswordHash("hash");
        when(users.findByUsername("customer")).thenReturn(Optional.of(user));
        when(encoder.matches("password", "hash")).thenReturn(true);
        token();
        service.link("customer", "token", "password");
        var cap = ArgumentCaptor.forClass(UserAuthProvider.class);
        verify(providers).saveAndFlush(cap.capture());
        assertSame(user, cap.getValue().getUser());
        assertEquals("google-sub", cap.getValue().getProviderSubject());
    }

    @Test
    void cannotStealOtherUsersLinkedIdentity() {
        user.setPasswordHash("hash");
        when(users.findByUsername("customer")).thenReturn(Optional.of(user));
        when(encoder.matches("password", "hash")).thenReturn(true);
        token();
        var p = new UserAuthProvider();
        var other = new User();
        other.setId(9L);
        p.setUser(other);
        when(providers.findByProviderAndProviderSubject(anyString(), anyString()))
                .thenReturn(Optional.of(p));
        assertThrows(ConflictException.class, () -> service.link("customer", "token", "password"));
        verify(providers, never()).saveAndFlush(any());
    }

    @Test
    void invalidOrOversizedPictureIsNotStoredAsABrokenTruncatedUrl() {
        var identity = new UserAuthProvider();
        identity.setUser(user);
        when(providers.findByProviderAndProviderSubject("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(identity));
        token();
        session();
        for (String value :
                List.of(
                        "http://lh3.googleusercontent.com/a",
                        "https://googleusercontent.com.evil.invalid/a",
                        "https://lh3.googleusercontent.com/" + "x".repeat(260))) {
            claims.set("picture", value);
            assertNull(service.login("token").getAvatarUrl());
        }
    }

    @Test
    void refreshUnderLockPreservesCustomAvatarCommittedAfterAccountLoad() {
        var p = new UserProfile();
        p.setId(10L);
        p.setUser(user);
        p.setAvatarUrl("https://lh3.googleusercontent.com/old");
        user.setProfile(p);
        var identity = new UserAuthProvider();
        identity.setUser(user);
        when(providers.findByProviderAndProviderSubject("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(identity));
        when(profiles.findLockedByUserId(7L)).thenReturn(Optional.of(p));
        doAnswer(
                        i -> {
                            p.setAvatarUrl("https://fixture.blob.core.windows.net/avatars/new.png");
                            return null;
                        })
                .when(em)
                .refresh(p, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        token();
        session();
        claims.set("picture", "https://lh3.googleusercontent.com/new");
        assertEquals(
                "https://fixture.blob.core.windows.net/avatars/new.png",
                service.login("token").getAvatarUrl());
    }
}
