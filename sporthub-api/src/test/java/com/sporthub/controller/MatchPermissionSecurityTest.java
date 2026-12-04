package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.*;

class MatchPermissionSecurityTest {
    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean
        ContractScope contractScope() {
            return mock(ContractScope.class);
        }

        @Bean
        TournamentResultV2Access access() {
            return mock(TournamentResultV2Access.class);
        }

        @Bean
        JpaTournamentMatchLifecycle writer() {
            return mock(JpaTournamentMatchLifecycle.class);
        }

        @Bean
        TournamentResultV2Controller results(ObjectProvider<TournamentResultV2Access> access) {
            return new TournamentResultV2Controller(access);
        }

        @Bean
        TournamentMatchLifecycleV2Controller lifecycle(
                ObjectProvider<JpaTournamentMatchLifecycle> writer) {
            return new TournamentMatchLifecycleV2Controller(writer);
        }
    }

    AnnotationConfigApplicationContext context;
    ContractScope scope;
    TournamentResultV2Access access;
    org.springframework.security.core.Authentication actor;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigApplicationContext(Config.class);
        scope = context.getBean(ContractScope.class);
        access = context.getBean(TournamentResultV2Access.class);
    }

    @AfterEach
    void close() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    void login(String role, String... permissions) {
        var grants = new ArrayList<SimpleGrantedAuthority>();
        grants.add(new SimpleGrantedAuthority(role));
        for (String p : permissions) grants.add(new SimpleGrantedAuthority(p));
        actor =
                new UsernamePasswordAuthenticationToken(
                        new CustomUserDetails(
                                8L, "staff", "fixture@invalid.test", "", true, grants),
                        null,
                        grants);
        SecurityContextHolder.getContext().setAuthentication(actor);
    }

    @Test
    void viewGrantCannotEnterResultWriterEvenWithinScope() {
        login("ROLE_STAFF", "VIEW_MATCHES");
        when(scope.matchAllowed(actor, 7)).thenReturn(true);
        assertThrows(
                AccessDeniedException.class,
                () -> context.getBean(TournamentResultV2Controller.class).read(actor, 4, 7));
        assertThrows(
                AccessDeniedException.class,
                () ->
                        context.getBean(TournamentResultV2Controller.class)
                                .result(actor, 4, 7, null));
        verifyNoInteractions(access);
    }

    @Test
    void operatorCannotReadOrWriteAnotherVenuesMatch() {
        login("ROLE_STAFF", "MANAGE_MATCHES");
        when(scope.matchAllowed(actor, 7)).thenReturn(false);
        assertThrows(
                AccessDeniedException.class,
                () -> context.getBean(TournamentResultV2Controller.class).read(actor, 4, 7));
        assertThrows(
                AccessDeniedException.class,
                () ->
                        context.getBean(TournamentResultV2Controller.class)
                                .result(actor, 4, 7, null));
        verifyNoInteractions(access);
    }

    @Test
    void scopedOperatorCanReadThroughExistingVerifiedService() {
        login("ROLE_OWNER", "MANAGE_MATCHES");
        when(scope.matchAllowed(actor, 7)).thenReturn(true);
        context.getBean(TournamentResultV2Controller.class).read(actor, 4, 7);
        verify(access).requireAvailable();
        verify(access).read(4, 7);
    }

    @Test
    void schedulingRequiresBothSchedulingGrantAndTargetCourtScope() {
        login("ROLE_STAFF", "MANAGE_MATCHES");
        when(scope.matchAllowed(actor, 7)).thenReturn(true);
        var command =
                new TournamentMatchLifecycleV2Controller.Schedule(
                        "00000000-0000-4000-8000-000000000001",
                        1,
                        99,
                        java.time.Instant.now(),
                        java.time.Instant.now().plusSeconds(900));
        assertThrows(
                AccessDeniedException.class,
                () ->
                        context.getBean(TournamentMatchLifecycleV2Controller.class)
                                .schedule(actor, 4, 7, command));
        login("ROLE_STAFF", "MANAGE_TOURNAMENTS");
        when(scope.matchAllowed(actor, 7)).thenReturn(true);
        when(scope.courtAllowed(actor, 99L)).thenReturn(false);
        assertThrows(
                AccessDeniedException.class,
                () ->
                        context.getBean(TournamentMatchLifecycleV2Controller.class)
                                .schedule(actor, 4, 7, command));
        verifyNoInteractions(context.getBean(JpaTournamentMatchLifecycle.class));
    }
}
