package com.sporthub.controller;

import com.sporthub.security.CustomUserDetails;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TournamentStartControllerTest {
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new TournamentStartController()).build();

    UsernamePasswordAuthenticationToken actor(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(9L, "fixture", "unused@invalid.test", "", enabled, List.of()),
                null,
                List.of());
    }

    String body = "{\"commandId\":\"a8d5650d-a343-426d-b0af-af19e1a6bd1b\",\"expectedVersion\":1}";

    @Test
    void missingOrDisabledPrincipalCannotReachStart() throws Exception {
        mvc.perform(
                        post("/api/admin/tournaments/1/start")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        post("/api/admin/tournaments/1/start")
                                .principal(actor(false))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enabledPrincipalNeverGetsSimulatedWriteOrStructure() throws Exception {
        for (int i = 0; i < 2; i++)
            mvc.perform(
                            post("/api/admin/tournaments/1/start")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value(TournamentStartController.BLOCKED));
        mvc.perform(get("/api/admin/tournaments/1/structure").principal(actor(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/admin/tournaments/1/competition-capabilities").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void invalidVersionUuidOrPathReject() throws Exception {
        for (String b :
                List.of("{}", body.replace(":1", ":0"), body.replace("a8d5650d", "A8D5650D")))
            mvc.perform(
                            post("/api/admin/tournaments/1/start")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(b))
                    .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/tournaments/0/structure").principal(actor(true)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void defaultSpringCompositionContainsNoWriterAndKeepsCapabilityOff() {
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.register(TournamentStartController.class);
            context.refresh();
            org.junit.jupiter.api.Assertions.assertTrue(
                    context.getBeansOfType(com.sporthubrank.persistence.TournamentStartWriter.class)
                            .isEmpty());
            org.junit.jupiter.api.Assertions.assertFalse(
                    context.getBean(TournamentStartController.class)
                            .capabilities(actor(true), 1)
                            .available());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void readinessGetIsAuthenticatedNoStoreAndUsesServerActor() throws Exception {
        mvc.perform(get("/api/admin/tournaments/3/start-readiness"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/tournaments/3/start-readiness").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.blockers[0]").value("RUNTIME_NOT_READY"));
        var controller = new TournamentStartController();
        var provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        var writer =
                org.mockito.Mockito.mock(com.sporthubrank.persistence.TournamentStartWriter.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(writer);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "writers", provider);
        org.mockito.Mockito.when(writer.readiness(9, 3))
                .thenReturn(
                        new com.sporthubrank.persistence.TournamentStartWriter.Inspection(
                                true,
                                false,
                                "3",
                                null,
                                null,
                                null,
                                false,
                                null,
                                List.of("REGISTRATION_CLOSURE_REQUIRED")));
        var actual = MockMvcBuilders.standaloneSetup(controller).build();
        actual.perform(
                        get("/api/admin/tournaments/3/start-readiness?actorUserId=999")
                                .principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.blockers[0]").value("REGISTRATION_CLOSURE_REQUIRED"));
        org.mockito.Mockito.verify(writer).readiness(9, 3);
        org.mockito.Mockito.verify(writer, org.mockito.Mockito.never())
                .start(
                        org.mockito.ArgumentMatchers.anyLong(),
                        org.mockito.ArgumentMatchers.anyLong(),
                        org.mockito.ArgumentMatchers.any());
    }

    @Test
    void MOCK_writerContractUsesServerActorAndNeverHidesCommitFailure() throws Exception {
        var controller = new TournamentStartController();
        var provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        var writer =
                org.mockito.Mockito.mock(com.sporthubrank.persistence.TournamentStartWriter.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(writer);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "writers", provider);
        var actual = MockMvcBuilders.standaloneSetup(controller).build();
        org.mockito.Mockito.doThrow(
                        new org.springframework.transaction.TransactionSystemException(
                                "sensitive commit details"))
                .when(writer)
                .start(
                        org.mockito.ArgumentMatchers.eq(9L),
                        org.mockito.ArgumentMatchers.eq(1L),
                        org.mockito.ArgumentMatchers.any());
        actual.perform(
                        post("/api/admin/tournaments/1/start")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_START_FAILED"));
        actual.perform(
                        post("/api/admin/tournaments/1/start")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized());
        org.mockito.Mockito.verify(writer, org.mockito.Mockito.times(1))
                .start(
                        org.mockito.ArgumentMatchers.eq(9L),
                        org.mockito.ArgumentMatchers.eq(1L),
                        org.mockito.ArgumentMatchers.any());
    }
}
