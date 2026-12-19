package com.sporthub.controller;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TournamentResultWorkflow;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TournamentResultControllerTest {
    @SuppressWarnings("unchecked")
    ObjectProvider<TournamentResultWorkflow> provider = mock(ObjectProvider.class);

    MockMvc mvc = MockMvcBuilders.standaloneSetup(new TournamentResultController(provider)).build();

    UsernamePasswordAuthenticationToken actor(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(
                        8L, "fixture", "unused@example.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    String body =
            "{\"commandId\":\"00000000-0000-4000-8000-000000000099\",\"expectedVersion\":1,\"homeScore\":2,\"awayScore\":1}";

    @Test
    void absentOrDisabledPrincipalRejectsBeforeWriterResolution() throws Exception {
        mvc.perform(
                        post("/api/admin/tournaments/7/matches/1001/result")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/tournaments/7/results").principal(actor(false)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(provider);
    }

    @Test
    void defaultHasNoWriterNoFakeResultsOrReceipt() throws Exception {
        mvc.perform(get("/api/admin/tournaments/7/results-capabilities").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.writable").value(false));
        mvc.perform(get("/api/admin/tournaments/7/results").principal(actor(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(
                        post("/api/admin/tournaments/7/matches/1001/result")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void invalidScoresUuidAndMissingScoresReject() throws Exception {
        for (String value :
                List.of(
                        body.replace(":2", ":-1"),
                        body.replace("000000000099", "XYZ"),
                        body.replace(",\"homeScore\":2", "")))
            mvc.perform(
                            post("/api/admin/tournaments/7/matches/1001/result")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(value))
                    .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
    }

    @Test
    void actualServiceDefaultSpringCompositionHasNoStoreOrWorkflow() {
        try (var c =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            c.register(TournamentResultController.class);
            c.refresh();
            assertTrue(c.getBeansOfType(TournamentResultWorkflow.class).isEmpty());
            assertTrue(c.getBeansOfType(TournamentResultWorkflow.Store.class).isEmpty());
        }
    }

    @Test
    void mockBoundaryPreservesServerActorAndSanitizesInternalFailure() throws Exception {
        var w = mock(TournamentResultWorkflow.class);
        when(provider.getIfAvailable()).thenReturn(w);
        when(w.record(eq(8L), eq(7L), eq(1001L), any()))
                .thenThrow(new RuntimeException("private provider detail"));
        mvc.perform(
                        post("/api/admin/tournaments/7/matches/1001/result")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("RESULT_FAILED"));
        verify(w).record(eq(8L), eq(7L), eq(1001L), any());
    }
}
