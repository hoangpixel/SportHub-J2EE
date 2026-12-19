package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.security.*;
import com.sporthub.dto.request.RegisterRequest;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthubrank.persistence.AccountSeasonEnrollment;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountProvisioningDeferralTest {
    AccountRankInitializationTest f;
    UserRepository users;
    RoleRepository roles;
    UserRoleRepository links;
    final Instant now = Instant.parse("2026-12-01T14:00:00Z");

    @BeforeEach
    void setup() {
        f = new AccountRankInitializationTest();
        f.setup();
        users = mock(UserRepository.class);
        roles = mock(RoleRepository.class);
        links = mock(UserRoleRepository.class);
        when(f.em.contains(any(User.class))).thenReturn(true);
        when(users.save(any()))
                .thenAnswer(
                        c -> {
                            User u = c.getArgument(0);
                            u.setId(7L);
                            return u;
                        });
        Role r = new Role();
        r.setId(1L);
        r.setName("USER");
        when(roles.findByName("USER")).thenReturn(Optional.of(r));
        when(links.saveAndFlush(any())).thenAnswer(c -> c.getArgument(0));
    }

    @AfterEach
    void cleanup() {
        f.cleanup();
    }

    void admission(String status) {
        var p = mock(AccountSeasonEnrollment.class);
        f.initializer.seasonEnrollment(p);
        var s =
                new Season(
                        1,
                        2,
                        SeasonStatus.valueOf(status),
                        3,
                        now.minusSeconds(3600),
                        now.minusSeconds(1),
                        now.minusSeconds(3500));
        when(p.lockAccountInventory(any())).thenReturn(Map.of(2L, List.of(s), 4L, List.of()));
        when(p.accountPlan(any()))
                .thenAnswer(
                        c -> {
                            assertFalse(RankCreationPolicy.admitsAccountRank(2, List.of(s), now));
                            return new AccountSeasonEnrollment.AccountPlan(
                                    now, Map.of(4L, Optional.empty()), List.of(2L));
                        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "CLOSING", "CLOSED", "VOIDED", "UPCOMING"})
    void emailProvisioningSucceedsAndOnlyAdmissibleSportGetsRank(String status) {
        admission(status);
        var service =
                new AuthService(
                        users,
                        roles,
                        links,
                        mock(
                                org.springframework.security.authentication.AuthenticationManager
                                        .class),
                        mock(JwtService.class),
                        mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                        f.initializer);
        var request = new RegisterRequest();
        request.setUsername("newplayer");
        request.setEmail("newplayer@example.test");
        request.setFullName("New player");
        request.setPassword("Synthetic-Test-Only-123!");
        assertEquals(7L, service.register(request).getId());
        assertEquals(Set.of("7:4"), f.stored.keySet());
        verify(f.em.getTransaction(), never()).setRollbackOnly();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "CLOSING", "CLOSED", "VOIDED", "UPCOMING"})
    void firstGoogleProvisioningUsesSameDeferralWithoutChangingIdentityPolicy(String status) {
        admission(status);
        var verifier = mock(GoogleTokenVerifier.class);
        var claims = new com.google.api.client.googleapis.auth.oauth2.GoogleIdToken.Payload();
        claims.setSubject("verified-subject");
        claims.setEmail("google@example.test");
        claims.setEmailVerified(true);
        when(verifier.verify("synthetic-id-token")).thenReturn(claims);
        var details = mock(CustomUserDetailsService.class);
        when(details.loadUserByUsername(anyString()))
                .thenReturn(
                        org.springframework.security.core.userdetails.User.withUsername("newplayer")
                                .password("")
                                .roles("USER")
                                .build());
        var providers = mock(UserAuthProviderRepository.class);
        var service =
                new GoogleAuthService(
                        verifier,
                        providers,
                        users,
                        roles,
                        links,
                        details,
                        mock(JwtService.class),
                        mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                        mock(UserProfileRepository.class),
                        f.em,
                        f.initializer);
        assertEquals(7L, service.login("synthetic-id-token").getUserId());
        assertEquals(Set.of("7:4"), f.stored.keySet());
        verify(providers).saveAndFlush(any());
        verify(f.em.getTransaction(), never()).setRollbackOnly();
    }
}
