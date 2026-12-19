package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.service.*;
import com.sporthub.security.CustomUserDetails;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;

class TournamentCompetitionControllerTest {
    TournamentCompetitionReadService service = mock(TournamentCompetitionReadService.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new TournamentCompetitionController(service)).build();
    }

    UsernamePasswordAuthenticationToken actor(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(
                        9L, "user", "synthetic@example.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void ordinaryAuthenticatedUserNeedsNoAdminGrantAndLargeIdsStayStrings() throws Exception {
        long id = 9007199254740993L;
        when(service.read(9, id))
                .thenReturn(
                        new TournamentCompetitionView(
                                "TOURNAMENT_COMPETITION_V1",
                                Long.toString(id),
                                "UPCOMING",
                                "UNGENERATED",
                                "PENDING",
                                "NOT_APPLICABLE",
                                null,
                                List.of(),
                                List.of(),
                                List.of()));
        mvc.perform(get("/api/tournaments/" + id + "/competition").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.tournamentId").value(Long.toString(id)));
        verify(service).read(9, id);
    }

    @Test
    void absentDisabledOrForgedPrincipalRejectsBeforeRead() throws Exception {
        mvc.perform(get("/api/tournaments/7/competition")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tournaments/7/competition").principal(actor(false)))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/tournaments/7/competition")
                                .principal(
                                        new UsernamePasswordAuthenticationToken(
                                                "ADMIN", null, List.of())))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void persistedDiscoveryDenialAndEvidenceFailuresStaySanitized() throws Exception {
        when(service.read(9, 7)).thenThrow(new SecurityException("private"));
        mvc.perform(get("/api/tournaments/7/competition").principal(actor(true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TOURNAMENT_VIEW_FORBIDDEN"));
        doThrow(new com.sporthub.exception.ConflictException("private receipt"))
                .when(service)
                .read(9, 7);
        mvc.perform(get("/api/tournaments/7/competition").principal(actor(true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMPETITION_EVIDENCE_UNAVAILABLE"));
        doThrow(new IllegalStateException("private credentials")).when(service).read(9, 7);
        mvc.perform(get("/api/tournaments/7/competition").principal(actor(true)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void endpointHasNoWriteOperation() throws Exception {
        mvc.perform(post("/api/tournaments/7/competition").principal(actor(true)))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
