package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.service.TournamentDiscoveryService;
import com.sporthub.security.CustomUserDetails;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TournamentDiscoveryControllerTest {
    TournamentDiscoveryService service = mock(TournamentDiscoveryService.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc =
                MockMvcBuilders.standaloneSetup(new TournamentDiscoveryController(service))
                        .setControllerAdvice(new TournamentRegistrationErrors())
                        .build();
    }

    UsernamePasswordAuthenticationToken principal(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(
                        9L, "actor", "fixture@example.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void requiresEnabledRealPrincipalBeforeService() throws Exception {
        mvc.perform(get("/api/tournaments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tournaments").principal(principal(false)))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/tournaments")
                                .principal(
                                        new UsernamePasswordAuthenticationToken(
                                                "ADMIN", null, List.of())))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void listUsesServerActorAndNoStoreWithoutRegistrationSuccess() throws Exception {
        when(service.list(9, "", 0, 20))
                .thenReturn(new TournamentDiscoveryService.Listing(List.of(), 0, 0, 0));
        mvc.perform(get("/api/tournaments").principal(principal(true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content").isEmpty());
        verify(service).list(9, "", 0, 20);
    }

    @Test
    void persistedDenialMissingDataAndInternalErrorsAreSanitized() throws Exception {
        when(service.detail(9, 7)).thenThrow(new SecurityException("private SQL"));
        mvc.perform(get("/api/tournaments/7").principal(principal(true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_ACCESS_FORBIDDEN"));
        doThrow(new com.sporthub.exception.ResourceNotFoundException("private"))
                .when(service)
                .detail(9, 7);
        mvc.perform(get("/api/tournaments/7").principal(principal(true)))
                .andExpect(status().isNotFound());
        doThrow(new IllegalStateException("private JDBC secret")).when(service).detail(9, 7);
        mvc.perform(get("/api/tournaments/7").principal(principal(true)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_REGISTRATION_FAILED"));
    }
}
