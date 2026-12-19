package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.sporthub.config.*;
import com.sporthub.domain.team.TeamMembershipPolicy.*;
import com.sporthub.exception.*;
import com.sporthub.security.*;
import com.sporthubrank.persistence.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class TeamMembershipControllerTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({
        SecurityConfig.class,
        TeamMembershipController.class,
        TeamMembershipErrors.class,
        GlobalExceptionHandler.class
    })
    static class Beans {
        @Bean
        CustomUserDetailsService details() {
            return mock(CustomUserDetailsService.class);
        }

        @Bean
        JwtService jwt() {
            return mock(JwtService.class);
        }

        @Bean
        PasswordEncoder encoder() {
            return mock(PasswordEncoder.class);
        }

        @Bean
        ObjectMapper json() {
            return new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        }

        @Bean
        JwtAuthenticationFilter jwtFilter(JwtService jwt, CustomUserDetailsService details) {
            return new JwtAuthenticationFilter(jwt, details);
        }

        @Bean
        @Lazy
        JpaTeamMembershipWriter writer() {
            throw new AssertionError("Unapproved writer must never be resolved");
        }

        @Bean
        TeamMembershipHttpRuntime runtime(
                Environment env, ObjectProvider<JpaTeamMembershipWriter> writers) {
            return spy(new TeamMembershipHttpRuntime(env, writers));
        }
    }

    private static final String ROOT = "/api/teams/11/memberships/22/";
    private static final String ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final String BODY =
            "{\"commandId\":\""
                    + ID
                    + "\",\"invitationGeneration\":1,\"expectedVersion\":2,\"reason\":\" original reason \"}";
    private AnnotationConfigWebApplicationContext context;
    private TeamMembershipHttpRuntime runtime;
    private MockMvc mvc;

    private void open(boolean enabled) {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment()
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "isolated-test",
                                Map.of(
                                        "sporthub.team.membership.enabled",
                                        String.valueOf(enabled),
                                        "sporthub.team.membership.rollout-approved",
                                        String.valueOf(enabled),
                                        "jwt.secret",
                                        "offline-unused-test-placeholder",
                                        "jwt.expiration",
                                        "3600000")));
        context.register(Beans.class);
        context.refresh();
        runtime = context.getBean(TeamMembershipHttpRuntime.class);
        clearInvocations(runtime);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        assertFalse(context.getBeanFactory().containsSingleton("writer"));
    }

    private CustomUserDetails principal(Long id, boolean enabled, String... authorities) {
        return new CustomUserDetails(
                id,
                "operator",
                "unused@test.invalid",
                "",
                enabled,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    private CustomUserDetails operator() {
        return principal(42L, true);
    }

    private String route(Operation op) {
        return ROOT + op.name().toLowerCase(Locale.ROOT);
    }

    private JpaTeamMembershipWriter.Receipt receipt(Operation op) {
        Instant now = Instant.parse("2026-11-28T08:00:00.123456Z");
        return new JpaTeamMembershipWriter.Receipt(
                8,
                ID,
                "f".repeat(64),
                9,
                11,
                22,
                42,
                op.name(),
                Status.INVITED,
                1,
                3,
                42,
                now,
                null,
                null,
                now,
                " original reason ");
    }

    @AfterEach
    void close() {
        try {
            if (context != null) {
                assertFalse(context.getBeanFactory().containsSingleton("writer"));
                context.close();
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void allSixRoutesAndTrailingAliasesReturn503WithRealDisabledGuard() throws Exception {
        open(false);
        for (Operation op : Operation.values())
            for (String slash : List.of("", "/"))
                mvc.perform(
                                post(route(op) + slash)
                                        .with(user(operator()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(BODY))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.message").value("MEMBERSHIP_RUNTIME_NOT_READY"))
                        .andExpect(jsonPath("$.auditId").doesNotExist());
    }

    @Test
    void bothFlagsTrueStillReturn503BeforeUnapprovedWriterResolution() throws Exception {
        open(true);
        for (Operation op : Operation.values())
            mvc.perform(
                            post(route(op))
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(BODY))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value("MEMBERSHIP_RUNTIME_NOT_READY"));
    }

    @Test
    void anonymousRequestsArePrivateAndNeverReachRuntime() throws Exception {
        open(false);
        for (Operation op : Operation.values())
            mvc.perform(post(route(op)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnauthorized());
        verifyNoInteractions(runtime);
    }

    @Test
    void nonCustomDisabledMissingAndNonpositiveIdsAre401BeforeRuntime() throws Exception {
        open(false);
        mvc.perform(
                        post(ROOT + "invite")
                                .with(user("generic-admin").roles("ADMIN"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isUnauthorized());
        for (CustomUserDetails invalid :
                List.of(
                        principal(null, true),
                        principal(0L, true),
                        principal(-1L, true),
                        principal(42L, false)))
            mvc.perform(
                            post(ROOT + "invite")
                                    .with(user(invalid))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(BODY))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("MEMBERSHIP_AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(runtime);
    }

    @Test
    void invalidJsonScopeAndInjectedIdentityAre400WithoutRuntimeAccess() throws Exception {
        open(false);
        for (String body :
                List.of(
                        "{}",
                        BODY.replace(ID, ID.toUpperCase()),
                        BODY.replace("\"expectedVersion\":2", "\"expectedVersion\":-1"),
                        BODY.replace("\"commandId\"", "\"actorUserId\":999,\"commandId\""),
                        BODY.replace("\"commandId\"", "\"ownerUserId\":999,\"commandId\"")))
            mvc.perform(
                            post(ROOT + "invite")
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("INVALID_MEMBERSHIP_COMMAND"));
        for (String scope :
                List.of(
                        "/api/teams/0/memberships/22/invite",
                        "/api/teams/11/memberships/-1/invite",
                        "/api/teams/bad/memberships/22/invite"))
            mvc.perform(
                            post(scope)
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(BODY))
                    .andExpect(status().isBadRequest());
        mvc.perform(
                        post(ROOT + "remove")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY.replace(",\"reason\":\" original reason \"", "")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(runtime);
    }

    @Test
    void MOCKSuccessRoutesPreserveCommandAndOriginalReceiptIncludingRetry() throws Exception {
        open(false);
        for (Operation op : Operation.values()) {
            var original = receipt(op);
            doAnswer(
                            call -> {
                                JpaTeamMembershipWriter.Command c = call.getArgument(0);
                                assertEquals(op, c.operation());
                                assertEquals(ID, c.commandId());
                                assertEquals(11, c.teamId());
                                assertEquals(22, c.userId());
                                assertEquals(1, c.invitationGeneration());
                                assertEquals(2, c.expectedVersion());
                                assertEquals(" original reason ", c.reason());
                                assertEquals(
                                        42L,
                                        ((CustomUserDetails)
                                                        SecurityContextHolder.getContext()
                                                                .getAuthentication()
                                                                .getPrincipal())
                                                .getId());
                                return original;
                            })
                    .when(runtime)
                    .execute(any());
            for (int attempt = 0; attempt < 2; attempt++)
                mvc.perform(
                                post(route(op))
                                        .with(user(operator()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(BODY))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.auditId").value(8))
                        .andExpect(jsonPath("$.commandId").value(ID))
                        .andExpect(jsonPath("$.version").value(3))
                        .andExpect(jsonPath("$.reason").value(" original reason "));
        }
        verify(runtime, times(12)).execute(any());
    }

    @Test
    void MOCKPersistedDenialIs403EvenForAdminAndSelfOperationsNeverRewriteSubject()
            throws Exception {
        open(false);
        doThrow(new SecurityException("internal owner/grant details")).when(runtime).execute(any());
        for (Operation op : Operation.values())
            mvc.perform(
                            post(route(op))
                                    .with(user(principal(42L, true, "ROLE_ADMIN")))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(BODY))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("MEMBERSHIP_FORBIDDEN"));
        var capture = org.mockito.ArgumentCaptor.forClass(JpaTeamMembershipWriter.Command.class);
        verify(runtime, times(6)).execute(capture.capture());
        assertTrue(
                capture.getAllValues().stream()
                        .allMatch(c -> c.userId() == 22 && c.teamId() == 11));
    }

    @Test
    void MOCKFailuresAndNullReceiptCannotBecomeSuccessOrLeakInternals() throws Exception {
        open(false);
        List<RuntimeException> failures =
                List.of(
                        new ConflictException("sensitive SQL"),
                        new ResourceNotFoundException("sensitive SQL"),
                        new IllegalArgumentException("sensitive SQL"),
                        new IllegalStateException("sensitive SQL"));
        int[] expected = {409, 404, 400, 500};
        for (int i = 0; i < failures.size(); i++) {
            doThrow(failures.get(i)).when(runtime).execute(any());
            var response =
                    mvc.perform(
                                    post(ROOT + "invite")
                                            .with(user(operator()))
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(BODY))
                            .andExpect(status().is(expected[i]))
                            .andExpect(jsonPath("$.auditId").doesNotExist())
                            .andReturn();
            assertFalse(response.getResponse().getContentAsString().contains("sensitive SQL"));
        }
        for (RankPersistenceException.Kind kind : RankPersistenceException.Kind.values()) {
            doThrow(new RankPersistenceException(kind, new IllegalStateException("secret SQL")))
                    .when(runtime)
                    .execute(any());
            int status =
                    switch (kind) {
                        case DUPLICATE_KEY, CONSTRAINT -> 409;
                        case MISSING_SCHEMA, DEADLOCK, LOCK_TIMEOUT -> 503;
                        case OTHER -> 500;
                    };
            var response =
                    mvc.perform(
                                    post(ROOT + "invite")
                                            .with(user(operator()))
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(BODY))
                            .andExpect(status().is(status))
                            .andReturn();
            assertFalse(response.getResponse().getContentAsString().contains("secret SQL"));
        }
        doReturn(null).when(runtime).execute(any());
        mvc.perform(
                        post(ROOT + "invite")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("MEMBERSHIP_REQUEST_FAILED"));
    }
}
