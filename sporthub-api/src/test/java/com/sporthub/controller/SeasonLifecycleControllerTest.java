package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.sporthub.config.SecurityConfig;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.domain.ranking.SeasonEvidencePort.*;
import com.sporthub.exception.*;
import com.sporthub.security.*;
import com.sporthubrank.persistence.*;
import java.sql.SQLException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SeasonLifecycleControllerTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({
        SecurityConfig.class,
        SeasonLifecycleController.class,
        SeasonLifecycleErrors.class,
        GlobalExceptionHandler.class
    })
    static class Beans {
        @Bean
        static org.springframework.validation.beanvalidation.MethodValidationPostProcessor
                methodValidation() {
            return new org.springframework.validation.beanvalidation
                    .MethodValidationPostProcessor();
        }

        @Bean
        JpaSeasonLifecycleWriter writer() {
            return mock(JpaSeasonLifecycleWriter.class);
        }

        @Bean
        RankSeasonJpaRepository seasons() {
            return mock(RankSeasonJpaRepository.class);
        }

        @Bean
        SeasonCommandAuthorization authorization() {
            return mock(SeasonCommandAuthorization.class);
        }

        @Bean
        CustomUserDetailsService details() {
            return mock(CustomUserDetailsService.class);
        }

        @Bean
        JwtService jwt() {
            return mock(JwtService.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return mock(PasswordEncoder.class);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        }

        @Bean
        JwtAuthenticationFilter jwtFilter(JwtService jwt, CustomUserDetailsService details) {
            return new JwtAuthenticationFilter(jwt, details);
        }
    }

    AnnotationConfigWebApplicationContext context;
    MockMvc mvc;
    JpaSeasonLifecycleWriter writer;
    RankSeasonJpaRepository seasons;
    SeasonCommandAuthorization authorization;
    static final String FP = "A".repeat(64), ROOT = "/api/rank-seasons";
    static final String CREATE =
            "{\"sportId\":3,\"seasonNumber\":1,\"name\":\"Season\",\"startAt\":\"2026-11-28T08:00:00.123456Z\",\"endAt\":\"2026-11-28T09:00:00Z\"}";
    static final String FINALIZE =
            "{\"expectedVersion\":3,\"expectedEvidenceFingerprint\":\""
                    + FP
                    + "\",\"confirmation\":\"FINALIZE_SEASON_V1\"}";
    static final String VOID =
            "{\"expectedVersion\":3,\"expectedEvidenceFingerprint\":\""
                    + FP
                    + "\",\"reason\":\" Empty \"}";

    CustomUserDetails operator(String... grants) {
        return new CustomUserDetails(
                42L,
                "operator",
                "operator@test.invalid",
                "",
                true,
                Arrays.stream(grants).map(SimpleGrantedAuthority::new).toList());
    }

    void open(boolean enabled) {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment()
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "jwt-test-only",
                                Map.of(
                                        "jwt.expiration",
                                        "3600000",
                                        "jwt.secret",
                                        "offline-test-unused-secret")));
        if (enabled)
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                            new MapPropertySource(
                                    "season-test",
                                    Map.of("sporthub.rank.seasons.enabled", "true")));
        context.register(Beans.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        writer = context.getBean(JpaSeasonLifecycleWriter.class);
        seasons = context.getBean(RankSeasonJpaRepository.class);
        authorization = context.getBean(SeasonCommandAuthorization.class);
        when(seasons.findSportIdBySeasonId(9)).thenReturn(Optional.of(3L));
    }

    @AfterEach
    void close() {
        if (context != null) context.close();
    }

    @Test
    void previewAuthenticationAndDisabledGateNeverAccessPersistence() throws Exception {
        open(false);
        for (String operation : List.of("finalize", "void"))
            for (String suffix : List.of("", "/")) {
                String path = ROOT + "/9/" + operation + "-preview" + suffix;
                mvc.perform(get(path))
                        .andExpect(status().isUnauthorized())
                        .andExpect(
                                header().string(
                                                "Cache-Control",
                                                org.hamcrest.Matchers.containsString("no-store")));
                mvc.perform(get(path).with(user(operator())))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(header().string("Cache-Control", "no-store"));
            }
        verifyNoInteractions(writer, seasons, authorization);
    }

    @Test
    void previewDeniedExistingAndMissingIdsDoNotDiscloseExistence() throws Exception {
        open(true);
        doThrow(new SecurityException("Denied"))
                .when(authorization)
                .require(eq(42L), any(Grant.class));
        for (long id : List.of(9L, 999L))
            for (String operation : List.of("finalize", "void"))
                mvc.perform(
                                get(ROOT + "/" + id + "/" + operation + "-preview")
                                        .with(
                                                user(
                                                        operator(
                                                                "ROLE_ADMIN",
                                                                "FINALIZE_RANK_SEASONS"))))
                        .andExpect(status().isForbidden())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.expectedEvidenceFingerprint").doesNotExist());
        verify(authorization, times(2)).require(42, Grant.FINALIZE_RANK_SEASONS);
        verify(authorization, times(2)).require(42, Grant.MANAGE_RANK_SEASONS);
        verifyNoInteractions(writer, seasons);
    }

    @Test
    void previewUsesSeparateFinalizeGrantEvenForAdminWithManageAuthority() throws Exception {
        open(true);
        doThrow(new SecurityException("No finalize grant"))
                .when(authorization)
                .require(42, Grant.FINALIZE_RANK_SEASONS);
        mvc.perform(
                        get(ROOT + "/9/finalize-preview")
                                .with(user(operator("ROLE_ADMIN", "MANAGE_RANK_SEASONS"))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(writer, seasons);
    }

    @Test
    void authorizedMissingPreviewSeasonIs404AfterGrantPrecheck() throws Exception {
        open(true);
        for (String operation : List.of("finalize", "void"))
            mvc.perform(get(ROOT + "/999/" + operation + "-preview").with(user(operator())))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string("Cache-Control", "no-store"));
        var order = inOrder(authorization, seasons);
        order.verify(authorization).require(42, Grant.FINALIZE_RANK_SEASONS);
        order.verify(seasons).findSportIdBySeasonId(999);
        order.verify(authorization).require(42, Grant.MANAGE_RANK_SEASONS);
        order.verify(seasons).findSportIdBySeasonId(999);
        verifyNoInteractions(writer);
    }

    @Test
    void verifiedPreviewAliasesForwardOneWriterResultAndNeverMutate() throws Exception {
        open(true);
        when(writer.terminalEvidence(3, 9, 42, true))
                .thenReturn(
                        new TerminalEvidence(new Evidence(Status.VERIFIED, 3, 9, 17), FP, null));
        when(writer.terminalEvidence(3, 9, 42, false))
                .thenReturn(
                        new TerminalEvidence(
                                new Evidence(Status.VERIFIED, 3, 9, 23),
                                "b".repeat(64),
                                EmptyClassification.B));
        for (String suffix : List.of("", "/")) {
            mvc.perform(get(ROOT + "/9/finalize-preview" + suffix).with(user(operator())))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.operation").value("FINALIZE"))
                    .andExpect(jsonPath("$.sportId").value(3))
                    .andExpect(jsonPath("$.seasonId").value(9))
                    .andExpect(jsonPath("$.expectedVersion").value(17))
                    .andExpect(jsonPath("$.evidenceStatus").value("VERIFIED"))
                    .andExpect(jsonPath("$.expectedEvidenceFingerprint").value(FP))
                    .andExpect(jsonPath("$.classification").isEmpty())
                    .andExpect(jsonPath("$.readyToFinalize").doesNotExist());
            mvc.perform(get(ROOT + "/9/void-preview" + suffix).with(user(operator())))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.operation").value("VOID"))
                    .andExpect(jsonPath("$.sportId").value(3))
                    .andExpect(jsonPath("$.seasonId").value(9))
                    .andExpect(jsonPath("$.expectedVersion").value(23))
                    .andExpect(jsonPath("$.evidenceStatus").value("VERIFIED"))
                    .andExpect(jsonPath("$.expectedEvidenceFingerprint").value("b".repeat(64)))
                    .andExpect(jsonPath("$.classification").value("B"));
        }
        var order = inOrder(authorization, seasons, writer);
        order.verify(authorization).require(42, Grant.FINALIZE_RANK_SEASONS);
        order.verify(seasons).findSportIdBySeasonId(9);
        order.verify(writer).terminalEvidence(3, 9, 42, true);
        verify(writer, times(2)).terminalEvidence(3, 9, 42, true);
        verify(writer, times(2)).terminalEvidence(3, 9, 42, false);
        verifyNoMoreInteractions(writer);
        verify(authorization, times(2)).require(42, Grant.MANAGE_RANK_SEASONS);
    }

    @Test
    void nonVerifiedPreviewNeverExposesEvenAnAccidentallySuppliedFingerprint() throws Exception {
        open(true);
        for (Status evidence : List.of(Status.UNKNOWN, Status.BLOCKED, Status.MISSING))
            for (boolean finalize : List.of(true, false)) {
                when(writer.terminalEvidence(3, 9, 42, finalize))
                        .thenReturn(
                                new TerminalEvidence(new Evidence(evidence, 3, 9, 3), FP, null));
                mvc.perform(
                                get(ROOT + "/9/" + (finalize ? "finalize" : "void") + "-preview")
                                        .with(user(operator())))
                        .andExpect(status().is(evidence == Status.MISSING ? 503 : 409))
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.expectedEvidenceFingerprint").doesNotExist())
                        .andExpect(
                                content()
                                        .string(
                                                org.hamcrest.Matchers.not(
                                                        org.hamcrest.Matchers.containsString(FP))));
            }
        verify(writer, times(3)).terminalEvidence(3, 9, 42, true);
        verify(writer, times(3)).terminalEvidence(3, 9, 42, false);
        verifyNoMoreInteractions(writer);
    }

    @Test
    void previewPreservesTypedWriterFailuresAndUnexpectedFailureIsNotAConflict() throws Exception {
        open(true);
        for (RuntimeException failure :
                List.of(
                        new ConflictException("Terminal evidence requires CLOSING"),
                        new RankPersistenceException(
                                RankPersistenceException.Kind.MISSING_SCHEMA,
                                new RuntimeException()),
                        new IllegalStateException("internal test detail"))) {
            doThrow(failure).when(writer).terminalEvidence(3, 9, 42, true);
            mvc.perform(get(ROOT + "/9/finalize-preview").with(user(operator())))
                    .andExpect(
                            status().is(
                                            failure instanceof ConflictException
                                                    ? 409
                                                    : failure instanceof RankPersistenceException
                                                            ? 503
                                                            : 500))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.expectedEvidenceFingerprint").doesNotExist())
                    .andExpect(
                            content()
                                    .string(
                                            org.hamcrest.Matchers.not(
                                                    org.hamcrest.Matchers.containsString(
                                                            "internal test detail"))));
        }
    }

    @Test
    void invalidPreviewSeasonIdIs400WithoutPersistence() throws Exception {
        open(true);
        mvc.perform(get(ROOT + "/0/finalize-preview").with(user(operator())))
                .andExpect(status().isBadRequest());
        mvc.perform(get(ROOT + "/not-a-number/void-preview").with(user(operator())))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(writer, seasons, authorization);
    }

    @Test
    void everyCommandRequiresAuthentication() throws Exception {
        open(true);
        for (String path : List.of("", "/9/activate", "/9/close", "/9/finalize", "/9/void"))
            mvc.perform(post(ROOT + path).contentType(MediaType.APPLICATION_JSON).content(CREATE))
                    .andExpect(status().isUnauthorized());
        verifyNoInteractions(writer, seasons, authorization);
    }

    @Test
    void disabledByDefaultReturnsNotReadyWithoutResolvingPersistence() throws Exception {
        open(false);
        assertEquals(1, context.getBeansOfType(SeasonLifecycleController.class).size());
        for (String path :
                List.of(
                        "",
                        "/",
                        "/9/activate",
                        "/9/activate/",
                        "/9/close",
                        "/9/close/",
                        "/9/finalize",
                        "/9/finalize/",
                        "/9/void",
                        "/9/void/"))
            mvc.perform(
                            post(ROOT + path)
                                    .with(
                                            user(
                                                    operator(
                                                            "ROLE_ADMIN",
                                                            "MANAGE_RANK_SEASONS",
                                                            "FINALIZE_RANK_SEASONS")))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            path.isEmpty() || path.equals("/")
                                                    ? CREATE
                                                    : path.contains("finalize")
                                                            ? FINALIZE
                                                            : path.contains("void") ? VOID : "{}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value("SEASON_RUNTIME_NOT_READY"));
        verifyNoInteractions(writer, seasons, authorization);
    }

    @Test
    void createUsesJwtServerIdentityAndPreserves201VersusRetry200() throws Exception {
        open(true);
        var principal = operator("ROLE_ADMIN");
        var jwt = context.getBean(JwtService.class);
        var details = context.getBean(CustomUserDetailsService.class);
        when(jwt.extractUsername("test-token")).thenReturn("operator");
        when(details.loadUserByUsername("operator")).thenReturn(principal);
        when(jwt.isTokenValid("test-token", principal)).thenReturn(true);
        when(writer.create(any(), eq(42L)))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.UPCOMING, 1, true, 123L),
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.UPCOMING, 1, false, null));
        String spoofed =
                CREATE.substring(0, CREATE.length() - 1)
                        + ",\"actorId\":999,\"grants\":[\"FINALIZE_RANK_SEASONS\"]}";
        mvc.perform(
                        post(ROOT)
                                .header("Authorization", "Bearer test-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(spoofed))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", ROOT + "/9"))
                .andExpect(jsonPath("$.auditId").value(123));
        mvc.perform(
                        post(ROOT)
                                .with(user(principal))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(CREATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false));
        verify(writer, times(2)).create(argThat(c -> c.sportId() == 3 && c.number() == 1), eq(42L));
    }

    @Test
    void writerRecheckRejectsGrantRevokedAfterSuccessfulEarlyPrecheck() throws Exception {
        open(true);
        when(writer.finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1"))
                .thenThrow(new SecurityException("Current persisted terminal grant required"));
        mvc.perform(
                        post(ROOT + "/9/finalize")
                                .with(user(operator("ROLE_ADMIN", "FINALIZE_RANK_SEASONS")))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(FINALIZE))
                .andExpect(status().isForbidden());
        verify(writer).finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1");
        verify(authorization).require(42, Grant.FINALIZE_RANK_SEASONS);
    }

    @Test
    void genericOrDisabledPrincipalCannotSupplyAnActor() throws Exception {
        open(true);
        mvc.perform(
                        post(ROOT)
                                .with(user("operator"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(CREATE))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(writer, seasons);
    }

    @Test
    void enabledHttpBoundaryWithoutRuntimeBeansReturns503WithoutASuccessReceipt() throws Exception {
        var empty = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        var controller =
                new SeasonLifecycleController(
                        empty.getBeanProvider(JpaSeasonLifecycleWriter.class),
                        empty.getBeanProvider(RankSeasonJpaRepository.class),
                        empty.getBeanProvider(SeasonCommandAuthorization.class),
                        new org.springframework.mock.env.MockEnvironment()
                                .withProperty("sporthub.rank.seasons.enabled", "true"));
        var isolated =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(
                                new SeasonLifecycleErrors(), new GlobalExceptionHandler())
                        .build();
        var auth =
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        operator(), null, List.of());
        isolated.perform(
                        post(ROOT)
                                .principal(auth)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(CREATE))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("SEASON_RUNTIME_NOT_READY"))
                .andExpect(jsonPath("$.auditId").doesNotExist());
    }

    @Test
    void invalidVersionFingerprintAcknowledgementAndUtcPrecisionNeverReachWriter()
            throws Exception {
        open(true);
        for (String body :
                List.of(
                        FINALIZE.replace("\"expectedVersion\":3", "\"expectedVersion\":0"),
                        FINALIZE.replace(FP, "bad"),
                        FINALIZE.replace("FINALIZE_SEASON_V1", "finalize"),
                        "{}"))
            mvc.perform(
                            post(ROOT + "/9/finalize")
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest());
        mvc.perform(
                        post(ROOT + "/9/activate")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedVersion\":-1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        post(ROOT)
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(CREATE.replace("123456Z", "123456789Z")))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        post(ROOT + "/0/close")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(writer, seasons);
    }

    @Test
    void exactTransitionAndTerminalRetryInputsAreDelegatedWithoutRewriting() throws Exception {
        open(true);
        when(writer.activate(3, 9, null, 42))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.ACTIVE, 2, false, null));
        when(writer.close(3, 9, 2, 42))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.CLOSING, 3, true, 124L));
        when(writer.finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1"))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.CLOSED, 4, false, 125L));
        when(writer.voidSeason(3, 9, 3, 42, FP, " Empty "))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.VOIDED, 4, false, 126L));
        for (var request :
                Map.of(
                                "activate",
                                "{}",
                                "close",
                                "{\"expectedVersion\":2}",
                                "finalize",
                                FINALIZE,
                                "void",
                                VOID)
                        .entrySet())
            mvc.perform(
                            post(ROOT + "/9/" + request.getKey())
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(request.getValue()))
                    .andExpect(status().isOk());
        verify(writer).activate(3, 9, null, 42);
        verify(writer).close(3, 9, 2, 42);
        verify(writer).finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1");
        verify(writer).voidSeason(3, 9, 3, 42, FP, " Empty ");
    }

    @Test
    void unauthorizedExistingAndMissingSeasonsAre403BeforeAnyLookupOrWriter() throws Exception {
        open(true);
        doThrow(new SecurityException("Denied persisted grant"))
                .when(authorization)
                .require(eq(42L), any(Grant.class));
        for (long id : List.of(9L, 999L))
            for (var command :
                    Map.of("activate", "{}", "close", "{}", "finalize", FINALIZE, "void", VOID)
                            .entrySet())
                mvc.perform(
                                post(ROOT + "/" + id + "/" + command.getKey())
                                        .with(user(operator("ROLE_ADMIN", "FINALIZE_RANK_SEASONS")))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(command.getValue()))
                        .andExpect(status().isForbidden());
        mvc.perform(
                        post(ROOT)
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(CREATE))
                .andExpect(status().isForbidden());
        verifyNoInteractions(seasons, writer);
    }

    @Test
    void authorizedMissingSeasonIs404AfterPersistedGrantPrecheck() throws Exception {
        open(true);
        when(seasons.findSportIdBySeasonId(999)).thenReturn(Optional.empty());
        mvc.perform(
                        post(ROOT + "/999/activate")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isNotFound());
        var order = inOrder(authorization, seasons);
        order.verify(authorization).require(42, Grant.MANAGE_RANK_SEASONS);
        order.verify(seasons).findSportIdBySeasonId(999);
        verifyNoInteractions(writer);
    }

    @Test
    void managePermissionDoesNotSubstituteForIndependentFinalizePermission() throws Exception {
        open(true);
        doThrow(new SecurityException("No persisted finalize grant"))
                .when(authorization)
                .require(42, Grant.FINALIZE_RANK_SEASONS);
        when(writer.close(3, 9, 2, 42))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.CLOSING, 3, true, 124L));
        mvc.perform(
                        post(ROOT + "/9/close")
                                .with(user(operator("ROLE_ADMIN", "MANAGE_RANK_SEASONS")))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedVersion\":2}"))
                .andExpect(status().isOk());
        var order = inOrder(authorization, seasons, writer);
        order.verify(authorization).require(42, Grant.MANAGE_RANK_SEASONS);
        order.verify(seasons).findSportIdBySeasonId(9);
        order.verify(writer).close(3, 9, 2, 42);
        clearInvocations(writer, seasons);
        mvc.perform(
                        post(ROOT + "/9/finalize")
                                .with(user(operator("ROLE_ADMIN", "FINALIZE_RANK_SEASONS")))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(FINALIZE))
                .andExpect(status().isForbidden());
        verifyNoInteractions(writer, seasons);
    }

    @Test
    void allFiveCommandsSupportLocalTrailingSlashAliasesWithSameGrantAndReceipt() throws Exception {
        open(true);
        when(writer.create(any(), eq(42L)))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.UPCOMING, 1, true, 123L));
        when(writer.activate(3, 9, null, 42))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.ACTIVE, 2, false, null));
        when(writer.close(3, 9, 2, 42))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.CLOSING, 3, true, 124L));
        when(writer.finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1"))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.CLOSED, 4, false, 125L));
        when(writer.voidSeason(3, 9, 3, 42, FP, " Empty "))
                .thenReturn(
                        new JpaSeasonLifecycleWriter.Receipt(
                                9, 3, SeasonStatus.VOIDED, 4, false, 126L));
        for (String suffix : List.of("", "/")) {
            mvc.perform(
                            post(ROOT + suffix)
                                    .with(user(operator()))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(CREATE))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.seasonId").value(9));
            for (var command :
                    Map.of(
                                    "activate",
                                    "{}",
                                    "close",
                                    "{\"expectedVersion\":2}",
                                    "finalize",
                                    FINALIZE,
                                    "void",
                                    VOID)
                            .entrySet())
                mvc.perform(
                                post(ROOT + "/9/" + command.getKey() + suffix)
                                        .with(user(operator()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(command.getValue()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.seasonId").value(9));
        }
        verify(authorization, times(8)).require(42, Grant.MANAGE_RANK_SEASONS);
        verify(authorization, times(2)).require(42, Grant.FINALIZE_RANK_SEASONS);
    }

    @Test
    void conflictNotReadyAndFailedPersistenceNeverReturnSuccess() throws Exception {
        open(true);
        when(writer.close(3, 9, 2, 42))
                .thenThrow(new ConflictException("UNBOUND_MATCH_EVIDENCE_NOT_VERIFIED"));
        mvc.perform(
                        post(ROOT + "/9/close")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedVersion\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("UNBOUND_MATCH_EVIDENCE_NOT_VERIFIED"));
        when(writer.finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1"))
                .thenThrow(
                        new RankPersistenceException(
                                RankPersistenceException.Kind.MISSING_SCHEMA,
                                new RuntimeException()));
        mvc.perform(
                        post(ROOT + "/9/finalize")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(FINALIZE))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("SEASON_SCHEMA_NOT_READY"));
        doThrow(
                        new RankPersistenceException(
                                RankPersistenceException.Kind.OTHER,
                                new RuntimeException(new SQLException("test failure"))))
                .when(writer)
                .finalizeSeason(3, 9, 3, 42, FP, "FINALIZE_SEASON_V1");
        mvc.perform(
                        post(ROOT + "/9/finalize")
                                .with(user(operator()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(FINALIZE))
                .andExpect(status().isInternalServerError());
    }
}
