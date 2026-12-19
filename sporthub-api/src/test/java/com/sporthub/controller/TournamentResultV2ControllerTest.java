package com.sporthub.controller;

import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.*;
import com.sporthub.exception.ConflictException;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TournamentResultV2ControllerTest {
    @SuppressWarnings("unchecked")
    ObjectProvider<TournamentResultV2Access> provider = mock(ObjectProvider.class);

    MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new TournamentResultV2Controller(provider)).build();
    final String base = "/api/admin/tournaments/4/matches/9",
            uuid = "00000000-0000-4000-8000-000000000099";
    final String attestation =
            "{\"commandId\":\""
                    + uuid
                    + "\",\"expectedVersion\":3,\"homeFairPlay\":0,\"awayFairPlay\":-2}";
    final String result =
            "{\"commandId\":\"00000000-0000-4000-8000-000000000098\",\"expectedVersion\":3,\"homeScore\":2,\"awayScore\":1,\"team1Players\":[7],\"team2Players\":[8]}";

    UsernamePasswordAuthenticationToken actor(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(
                        99L, "manager", "test@example.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    TournamentResultV2Access service() {
        var s = mock(TournamentResultV2Access.class);
        when(provider.getIfAvailable()).thenReturn(s);
        return s;
    }

    @Test
    void unauthenticatedAndDisabledRejectBeforeComposition() throws Exception {
        mvc.perform(get(base + "/result-v2")).andExpect(status().isUnauthorized());
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(false))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(provider);
    }

    @Test
    void missingRuntimeOrReadinessIs503NeverSuccess() throws Exception {
        mvc.perform(get(base + "/result-v2").principal(actor(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(
                        post(base + "/fair-play-attestation")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(attestation))
                .andExpect(status().isServiceUnavailable());
        var s = service();
        doThrow(new IllegalStateException("private schema")).when(s).requireAvailable();
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("RESULT_V2_NOT_READY"));
        verify(s, never()).result(anyLong(), anyLong(), any());
    }

    @Test
    void explicitAttestationThenDistinctV2ResultRoutesPreserveInput() throws Exception {
        var s = service();
        when(s.attest(eq(4L), eq(9L), any()))
                .thenReturn(
                        new JpaTournamentFairPlayRecorder.Receipt(
                                "FAIR_PLAY_ATTEST_V1",
                                uuid,
                                "9",
                                "4",
                                "A",
                                "B",
                                "2026-11-30T00:00:00.000000Z",
                                "1"));
        when(s.result(eq(4L), eq(9L), any()))
                .thenReturn(
                        new TournamentResultWorkflow.Receipt(
                                "TOURNAMENT_MATCH_V2",
                                "result",
                                "hash",
                                "4",
                                "9",
                                "start",
                                "generation",
                                "4"));
        mvc.perform(
                        post(base + "/fair-play-attestation")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(attestation))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commandId").value(uuid));
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.protocol").value("TOURNAMENT_MATCH_V2"));
        var order = inOrder(s);
        order.verify(s).requireAvailable();
        order.verify(s)
                .attest(
                        eq(4L),
                        eq(9L),
                        argThat(
                                c ->
                                        c.home() == 0
                                                && c.away() == -2
                                                && c.expectedMatchVersion() == 3));
        order.verify(s).requireAvailable();
        order.verify(s)
                .result(
                        eq(4L),
                        eq(9L),
                        argThat(
                                c ->
                                        c.team1Players().equals(List.of(7L))
                                                && c.team2Players().equals(List.of(8L))));
    }

    @Test
    void dtoRejectsMissingPositiveTotalsAndForgedAuthorityFields() throws Exception {
        for (String body :
                List.of(
                        attestation.replace("\"homeFairPlay\":0,", ""),
                        attestation.replace("\"homeFairPlay\":0", "\"homeFairPlay\":1"),
                        attestation.replace("}", ",\"actor\":1}")))
            mvc.perform(
                            post(base + "/fair-play-attestation")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
    }

    @Test
    void resultRejectsMissingScoreDuplicatePlayersAndForgedScope() throws Exception {
        for (String body :
                List.of(
                        result.replace("\"homeScore\":2,", ""),
                        result.replace("[7]", "[7,7]"),
                        result.replace("[8]", "[7]"),
                        result.replace("}", ",\"seasonId\":5}"),
                        result.replace("000000000098", "BAD")))
            mvc.perform(
                            post(base + "/result-v2")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
    }

    @Test
    void unauthorizedStaleScopeAndCorruptAttestationErrorsRemainSanitized() throws Exception {
        var s = service();
        when(s.result(anyLong(), anyLong(), any()))
                .thenThrow(new SecurityException("private grant"));
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isForbidden());
        doThrow(new ConflictException("corrupt receipt"))
                .when(s)
                .result(anyLong(), anyLong(), any());
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("RESULT_V2_CONFLICT"));
    }

    @Test
    void exactRetryDoesNotChangeCommandAndUnknownOutcomeDoesNotResend() throws Exception {
        var s = service();
        var r =
                new TournamentResultWorkflow.Receipt(
                        "TOURNAMENT_MATCH_V2", uuid, "hash", "4", "9", "start", "generation", "4");
        when(s.result(anyLong(), anyLong(), any())).thenReturn(r);
        for (int i = 0; i < 2; i++)
            mvc.perform(
                            post(base + "/result-v2")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fingerprint").value("hash"));
        verify(s, times(2)).result(eq(4L), eq(9L), any());
        reset(s);
        when(s.result(anyLong(), anyLong(), any()))
                .thenThrow(new jakarta.persistence.RollbackException("private outcome"));
        mvc.perform(
                        post(base + "/result-v2")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(result))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message").value("RESULT_V2_FAILED_RECONCILE_ORIGINAL_COMMAND"));
        verify(s, times(1)).result(anyLong(), anyLong(), any());
    }

    @Test
    void minimumReadAndNegativeScope() throws Exception {
        var s = service();
        when(s.read(4, 9))
                .thenReturn(
                        new JpaTournamentResultStore.MatchRead(
                                "4",
                                "9",
                                "3",
                                "IN_PROGRESS",
                                "GROUP",
                                "901",
                                "902",
                                "start",
                                null));
        mvc.perform(get(base + "/result-v2").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("3"));
        mvc.perform(get("/api/admin/tournaments/0/matches/9/result-v2").principal(actor(true)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void initialCreatedReadAndCompetitionReadAreAuthenticatedAndNeverWrite() throws Exception {
        var s = service();
        when(s.read(4, 9))
                .thenReturn(
                        new JpaTournamentResultStore.MatchRead(
                                "4", "9", "1", "CREATED", "GROUP", "901", "902", null, null));
        mvc.perform(get(base + "/result-v2").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.version").value("1"));
        when(s.competition(4, 9))
                .thenReturn(
                        new TournamentResultWorkflow.View(
                                "TOURNAMENT_RESULT_V1",
                                "4",
                                "start",
                                "generation",
                                List.of(),
                                List.of()));
        mvc.perform(get(base + "/competition-results-v2").principal(actor(true)))
                .andExpect(status().isOk());
        mvc.perform(get(base + "/competition-results-v2")).andExpect(status().isUnauthorized());
        verify(s, never()).result(anyLong(), anyLong(), any());
        verify(s, never()).attest(anyLong(), anyLong(), any());
    }

    @Test
    void defaultContextRegistersOnlyControllerNotAvailableStore() {
        try (var c =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            c.register(TournamentResultV2Controller.class);
            c.refresh();
            assertTrue(c.getBeansOfType(TournamentResultV2Access.class).isEmpty());
            assertTrue(c.getBeansOfType(JpaTournamentResultStore.class).isEmpty());
        }
    }
}
