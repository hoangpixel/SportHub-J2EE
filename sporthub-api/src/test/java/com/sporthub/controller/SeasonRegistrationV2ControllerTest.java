package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthubrank.persistence.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.RegistrationDisplayNames;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SeasonRegistrationV2ControllerTest {
    ObjectProvider<SeasonWorkflowV2> seasons;
    ObjectProvider<RegistrationWorkflowV2> registrations;
    ObjectProvider<RegistrationDisplayNames> displayNames;
    MockMvc mvc;
    static final String ROOT = "/api/workflows/v2", ID = "20d08858-a0a9-4d8c-bd0c-8beecf88fa4a";

    @Test
    void approvalPreviewReturnsProfileAvatarsOnlyAfterAuthorizedRead() throws Exception {
        String route = ROOT + "/tournaments/2/registrations/11/approval-preview";
        var writer = mock(RegistrationWorkflowV2.class);
        when(registrations.getIfAvailable()).thenReturn(writer);
        mvc.perform(get(route)).andExpect(status().isUnauthorized());
        verifyNoInteractions(writer, displayNames);
        doThrow(new SecurityException()).when(writer).preview(7, 2, 11);
        mvc.perform(get(route).principal(principal(true))).andExpect(status().isForbidden());
        verifyNoInteractions(displayNames);

        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(
                new org.springframework.jdbc.datasource.DriverManagerDataSource(
                        "jdbc:h2:mem:preview_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE user_profiles(user_id BIGINT PRIMARY KEY, avatar_url VARCHAR(200))");
        jdbc.update("INSERT INTO user_profiles VALUES (?, ?)", 8L, "https://example.invalid/avatar.jpg");
        when(displayNames.getObject()).thenReturn(new RegistrationDisplayNames(jdbc));
        doReturn(new RegistrationWorkflowV2.ApprovalPreview(
                        "11", "1", "2", false, Instant.parse("2026-11-30T00:00:00Z"),
                        List.of(
                                new FrozenPlayer(8, 18, 1, false, null, null, null, null),
                                new FrozenPlayer(9, 19, 1, false, null, null, null, null)),
                        false))
                .when(writer).preview(7, 2, 11);
        mvc.perform(get(route).principal(principal(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationId").value("11"))
                .andExpect(jsonPath("$.expectedVersion").value("1"))
                .andExpect(jsonPath("$.frozen").value(false))
                .andExpect(jsonPath("$.proposedPlayers.length()").value(2))
                .andExpect(jsonPath("$.proposedPlayers[0].userId").value("8"))
                .andExpect(jsonPath("$.proposedPlayers[0].membershipId").value("18"))
                .andExpect(jsonPath("$.proposedPlayers[0].avatarUrl").value("https://example.invalid/avatar.jpg"))
                .andExpect(jsonPath("$.proposedPlayers[1].avatarUrl").doesNotExist());
        verify(writer, never()).execute(anyLong(), anyLong(), any());
    }

    @Test
    void preparationRequiresRuntimeAndUsesAuthenticatedActorNotClientAuthority() throws Exception {
        mvc.perform(get(ROOT + "/tournaments/2/registration-preparation?teamId=7"))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get(ROOT + "/tournaments/2/registration-preparation?teamId=7")
                                .principal(principal(true)))
                .andExpect(status().isServiceUnavailable());
        var writer = mock(RegistrationWorkflowV2.class);
        when(registrations.getIfAvailable()).thenReturn(writer);
        when(writer.prepare(7, 2, 7))
                .thenReturn(
                        new RegistrationWorkflowV2.Preparation(
                                "2",
                                "7",
                                "1",
                                2,
                                4,
                                List.of(),
                                java.time.Instant.parse("2026-11-30T00:00:00Z")));
        mvc.perform(
                        get(ROOT + "/tournaments/2/registration-preparation?teamId=7&actorUserId=1")
                                .principal(principal(true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.minimum").value(2));
        verify(writer).prepare(7, 2, 7);
    }

    @Test
    void recoveryIsAuthenticatedNoStoreGetUsingServerPrincipalAndExistingRuntime()
            throws Exception {
        String route = ROOT + "/tournaments/2/registration-commands/" + ID + "?teamId=7";
        mvc.perform(get(route)).andExpect(status().isUnauthorized());
        mvc.perform(get(route).principal(principal(true)))
                .andExpect(status().isServiceUnavailable());
        var writer = mock(RegistrationWorkflowV2.class);
        when(registrations.getIfAvailable()).thenReturn(writer);
        when(writer.recoverNomination(7, 2, 7, ID))
                .thenReturn(new RegistrationWorkflowV2.NominationRecovery(null, List.of("9")));
        mvc.perform(get(route + "&actorUserId=999").principal(principal(true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.memberUserIds[0]").value("9"));
        verify(writer).recoverNomination(7, 2, 7, ID);
        verify(writer, never()).execute(anyLong(), anyLong(), any());
        doThrow(new SecurityException()).when(writer).recoverNomination(7, 2, 7, ID);
        mvc.perform(get(route).principal(principal(true))).andExpect(status().isForbidden());
        doThrow(new com.sporthub.exception.ResourceNotFoundException("missing"))
                .when(writer)
                .recoverNomination(7, 2, 7, ID);
        mvc.perform(get(route).principal(principal(true))).andExpect(status().isNotFound());
        doThrow(new com.sporthub.exception.ConflictException("corrupt"))
                .when(writer)
                .recoverNomination(7, 2, 7, ID);
        mvc.perform(get(route).principal(principal(true))).andExpect(status().isConflict());
    }

    @Test
    void preparationPublishesSafeReasonsAndSanitizesUnexpectedConflicts() throws Exception {
        var writer = mock(RegistrationWorkflowV2.class);
        when(registrations.getIfAvailable()).thenReturn(writer);
        String route = ROOT + "/tournaments/2/registration-preparation?teamId=7";
        for (String code :
                List.of(
                        "REGISTRATION_NOT_OPEN_YET",
                        "REGISTRATION_WINDOW_ENDED",
                        "TEAM_SPORT_MISMATCH")) {
            doThrow(new com.sporthub.exception.ConflictException(code))
                    .when(writer)
                    .prepare(7, 2, 7);
            mvc.perform(get(route).principal(principal(true)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(code));
        }
        doThrow(new com.sporthub.exception.ConflictException("audit internals"))
                .when(writer)
                .prepare(7, 2, 7);
        mvc.perform(get(route).principal(principal(true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("WORKFLOW_CONFLICT"));
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        seasons = mock(ObjectProvider.class);
        registrations = mock(ObjectProvider.class);
        displayNames = mock(ObjectProvider.class);
        var controller = new SeasonRegistrationV2Controller(seasons, registrations);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "displayNames", displayNames);
        mvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new SeasonRegistrationV2Errors())
                        .build();
    }

    java.security.Principal principal(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(7L, "user", "user@example.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void disabledSubmissionIs503NeverSuccess() throws Exception {
        mvc.perform(
                        post(ROOT + "/tournaments/3/registrations")
                                .principal(principal(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"commandId\":\""
                                                + ID
                                                + "\",\"teamId\":\"4\",\"memberUserIds\":[\"7\"]}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("WORKFLOW_RUNTIME_NOT_READY"));
        verify(registrations).getIfAvailable();
        verifyNoInteractions(seasons);
    }

    @Test
    void invalidPrincipalRejectedBeforeResolution() throws Exception {
        for (java.security.Principal who :
                Arrays.asList(
                        null,
                        principal(false),
                        new UsernamePasswordAuthenticationToken("admin", "", List.of()))) {
            var request =
                    post(ROOT + "/tournaments/3/registrations")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}");
            if (who != null) request.principal(who);
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(seasons, registrations);
    }

    @Test
    void actorRankAndTimestampInjectionRejected() throws Exception {
        mvc.perform(
                        post(ROOT + "/tournaments/3/registrations")
                                .principal(principal(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"commandId\":\""
                                                + ID
                                                + "\",\"teamId\":4,\"memberUserIds\":[7],\"actorUserId\":1}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(registrations);
    }

    @Test
    void rejectionNeedsReasonBeforeWriterResolution() throws Exception {
        mvc.perform(
                        post(ROOT + "/tournaments/3/registrations/9/reject")
                                .principal(principal(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"commandId\":\""
                                                + ID
                                                + "\",\"expectedVersion\":1,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(registrations);
    }

    @Test
    void reviewCannotReplaceNominees() throws Exception {
        mvc.perform(
                        post(ROOT + "/tournaments/3/registrations/9/approve")
                                .principal(principal(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"commandId\":\""
                                                + ID
                                                + "\",\"expectedVersion\":1,\"memberUserIds\":[7]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(registrations);
    }

    @Test
    void disabledSeasonAndInventory503AndNoDatabaseBeanNeeded() throws Exception {
        mvc.perform(get(ROOT + "/sports/1/seasons").principal(principal(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get(ROOT + "/tournaments/3/registrations").principal(principal(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get(ROOT + "/capabilities").principal(principal(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void providerFailureSanitizedNotSqlLeak() throws Exception {
        when(registrations.getIfAvailable())
                .thenThrow(new IllegalStateException("jdbc:mysql://private/password"));
        mvc.perform(get(ROOT + "/tournaments/3/registrations").principal(principal(true)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("WORKFLOW_REQUEST_FAILED"));
    }

    @Test
    void explicitSpringCompositionDoesNotInstantiatePersistenceOrRuntimeBeans() {
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.registerBean(
                    SeasonRegistrationV2Controller.class,
                    () ->
                            new SeasonRegistrationV2Controller(
                                    context.getBeanProvider(SeasonWorkflowV2.class),
                                    context.getBeanProvider(RegistrationWorkflowV2.class)));
            context.refresh();
            assertNotNull(context.getBean(SeasonRegistrationV2Controller.class));
            assertEquals(0, context.getBeanNamesForType(SeasonWorkflowV2.class).length);
            assertEquals(0, context.getBeanNamesForType(RegistrationWorkflowV2.class).length);
            assertEquals(0, context.getBeanNamesForType(javax.sql.DataSource.class).length);
        }
    }
}
