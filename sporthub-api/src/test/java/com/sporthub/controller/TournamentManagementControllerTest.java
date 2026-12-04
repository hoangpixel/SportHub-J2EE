package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.service.TournamentManagementService;
import com.sporthub.service.TournamentManagementService.*;
import com.sporthub.security.CustomUserDetails;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.*;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class TournamentManagementControllerTest {
    com.sporthub.service.TournamentImageService images =
            mock(com.sporthub.service.TournamentImageService.class);
    TournamentManagementService service = mock(TournamentManagementService.class);
    MockMvc mvc;
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    @BeforeEach
    void setup() {
        var controller = new TournamentManagementController(service);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "images", images);
        mvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new TournamentManagementErrors())
                        .setMessageConverters(new MappingJackson2HttpMessageConverter(json))
                        .build();
    }

    UsernamePasswordAuthenticationToken actor(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(9L, "test", "unused@invalid.test", "", enabled, List.of()),
                null,
                List.of());
    }

    String write() {
        return "{\"commandId\":\"a8d5650d-a343-426d-b0af-af19e1a6bd1b\",\"tournament\":{\"name\":\"Cup\",\"sportId\":1,\"registrationStart\":\"2027-01-01\",\"registrationEnd\":\"2027-01-02\",\"startDate\":\"2027-01-03\",\"endDate\":\"2027-01-05\",\"maxTeams\":8,\"bracketType\":\"SINGLE_ELIMINATION\",\"options\":{\"fourTeams\":\"Knockout\",\"twelveTeams\":\"ThreeGroups\",\"tieBreaker\":\"H2hFirst\"}}}";
    }

    View view() {
        return new View(
                7,
                "Cup",
                null,
                1,
                "Sport",
                "UPCOMING",
                null,
                null,
                null,
                null,
                8,
                "SINGLE_ELIMINATION",
                null,
                false,
                1,
                5,
                37,
                5,
                1L,
                null,
                0,
                0,
                0,
                true);
    }

    @Test
    void rosterLimitsRejectFractionalStringsAndInvalidRangesBeforeService() throws Exception {
        for (String fields :
                List.of(
                        "\"minPlayersPerTeam\":1.5",
                        "\"maxPlayersPerTeam\":2.5",
                        "\"minPlayersPerTeam\":\"2\"",
                        "\"minPlayersPerTeam\":0",
                        "\"maxPlayersPerTeam\":101",
                        "\"minPlayersPerTeam\":3,\"maxPlayersPerTeam\":2"))
            mvc.perform(
                            post("/api/admin/tournaments")
                                    .principal(actor(true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(write().replace("\"name\":", fields + ",\"name\":")))
                    .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void requiresRealEnabledPrincipalBeforeService() throws Exception {
        mvc.perform(get("/api/admin/tournaments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/tournaments").principal(actor(false)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void listDetailCreateEditCancelAreRegisteredAndUseServerActor() throws Exception {
        when(service.list(9, "", null, null, 0, 20))
                .thenReturn(new Listing(List.of(view()), 0, 1, 1));
        when(service.detail(9, 7)).thenReturn(view());
        when(service.create(eq(9L), any())).thenReturn(view());
        when(service.update(eq(9L), eq(7L), any())).thenReturn(view());
        when(service.cancel(eq(9L), eq(7L), any())).thenReturn(view());
        mvc.perform(get("/api/admin/tournaments").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7));
        mvc.perform(get("/api/admin/tournaments/7").principal(actor(true)))
                .andExpect(status().isOk());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/admin/tournaments/7"));
        mvc.perform(
                        put("/api/admin/tournaments/7")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        write().replace(
                                                        "\"tournament\":",
                                                        "\"expectedVersion\":1,\"tournament\":")))
                .andExpect(status().isOk());
        mvc.perform(
                        post("/api/admin/tournaments/7/cancel")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"commandId\":\"a8d5650d-a343-426d-b0af-af19e1a6bd1b\",\"expectedVersion\":1,\"reason\":\"Calendar conflict\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void invalidRequestAndPersistedDenialAreSanitized() throws Exception {
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest());
        doThrow(new SecurityException("private details")).when(service).detail(9, 7);
        mvc.perform(get("/api/admin/tournaments/7").principal(actor(true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_MANAGEMENT_FORBIDDEN"));
    }

    @Test
    void unavailableSchemaAndCommitFailureNeverBecomeSuccess() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "sensitive"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isServiceUnavailable());
        doThrow(
                        new org.springframework.transaction.TransactionSystemException(
                                "private commit failure"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_REQUEST_FAILED"));
    }

    @Test
    void invalidEngineModesAndFormatFamilyRejectWithoutWriterAndUnsupportedActualCountIsExplicit()
            throws Exception {
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write().replace("Knockout", "Unsupported")))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write().replace("SINGLE_ELIMINATION", "Unsupported")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
        doThrow(new IllegalArgumentException("UNSUPPORTED_TEAM_COUNT"))
                .when(service)
                .preview(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments/preview")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"sportId\":1,\"maxTeams\":16,\"startDate\":\"2027-01-03\",\"endDate\":\"2027-01-05\",\"entrants\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("UNSUPPORTED_TEAM_COUNT"));
    }

    @Test
    void locationCapabilitiesAreAuthenticatedAndOldDtosRemainAccepted() throws Exception {
        when(service.locationCapabilities(9))
                .thenReturn(
                        new com.sporthub.service.TournamentLocationService.Capabilities(
                                true, false, "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT", true));
        mvc.perform(get("/api/admin/tournaments/location-capabilities"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/tournaments/location-capabilities").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueSupported").value(true))
                .andExpect(jsonPath("$.defaultCourtSupported").value(false));
        when(service.locationVenues(9, 0, 50))
                .thenReturn(
                        new com.sporthub.service.TournamentLocationService.VenueOptions(
                                List.of(
                                        new com.sporthub.service.TournamentLocationService
                                                .VenueOption(41L, "Allowed venue", "ACTIVE")),
                                0,
                                1,
                                1));
        mvc.perform(get("/api/admin/tournaments/location-venues").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(41));
    }

    @Test
    void organizationLocationDenialsKeepTheirStatusAndMessage() throws Exception {
        doThrow(new com.sporthub.exception.ForbiddenException("TOURNAMENT_VENUE_FORBIDDEN"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_VENUE_FORBIDDEN"));
        reset(service);
        doThrow(new IllegalArgumentException("TOURNAMENT_VENUE_REQUIRED"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_VENUE_REQUIRED"));
    }

    @Test
    void unsupportedCourtAndLocationConflictHaveNarrowSanitizedCodes() throws Exception {
        doThrow(
                        new org.springframework.web.server.ResponseStatusException(
                                HttpStatus.SERVICE_UNAVAILABLE,
                                "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(
                        jsonPath("$.message").value("DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT"));
        doThrow(new com.sporthub.exception.ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE"))
                .when(service)
                .create(eq(9L), any());
        mvc.perform(
                        post("/api/admin/tournaments")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(write()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("TOURNAMENT_LOCATION_UNAVAILABLE"));
    }

    @Test
    void imageEndpointsAuthenticateValidateAndDelegateActor() throws Exception {
        var image =
                new com.sporthub.service.TournamentImageService.Image(
                        null, "https://example.com/venue.png", "https://example.com/venue.png", 0);
        when(images.read(9, 7)).thenReturn(image);
        when(images.save(eq(9L), eq(7L), any())).thenReturn(image);
        mvc.perform(get("/api/admin/tournaments/7/image")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/tournaments/7/image").principal(actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueImageUrl").value("https://example.com/venue.png"));
        mvc.perform(
                        put("/api/admin/tournaments/7/image")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"imageUrl\":\"javascript:alert(1)\",\"expectedVersion\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        put("/api/admin/tournaments/7/image")
                                .principal(actor(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"imageUrl\":null,\"expectedVersion\":0}"))
                .andExpect(status().isOk());
        verify(images).save(9, 7, new com.sporthub.service.TournamentImageService.Update(null, 0));
        doThrow(new SecurityException()).when(images).read(9, 7);
        mvc.perform(get("/api/admin/tournaments/7/image").principal(actor(true)))
                .andExpect(status().isForbidden());
    }
}
