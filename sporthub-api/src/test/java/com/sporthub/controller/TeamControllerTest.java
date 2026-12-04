package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.sporthub.dto.request.TeamRequests.*;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TeamControllerTest {
    @Test
    void multipartLogoUsesServerActorAndDoesNotCreateOrUpdateTeam() throws Exception {
        var file =
                new org.springframework.mock.web.MockMultipartFile(
                        "file", "logo.png", "image/png", new byte[] {1});
        mvc.perform(multipart("/api/teams/logo").file(file)).andExpect(status().isUnauthorized());
        when(teams.uploadLogo(eq(1L), eq(7L), any(), any()))
                .thenReturn("https://example.invalid/logo.png");
        mvc.perform(
                        multipart("/api/teams/logo")
                                .file(file)
                                .param("teamId", "7")
                                .principal(auth(1L, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://example.invalid/logo.png"));
        verify(teams, never()).create(anyLong(), any());
        verify(teams, never()).update(anyLong(), anyLong(), any());
    }

    final TeamService teams = mock(TeamService.class);
    MockMvc mvc;
    final TeamResponse row =
            new TeamResponse(7, 3, "Tennis", 1, "Real Team", null, null, "ACTIVE", null, null);

    @BeforeEach
    void setup() {
        mvc =
                MockMvcBuilders.standaloneSetup(new TeamController(teams))
                        .setControllerAdvice(new TeamErrors())
                        .setMessageConverters(
                                new MappingJackson2HttpMessageConverter(
                                        new ObjectMapper()
                                                .findAndRegisterModules()
                                                .disable(
                                                        DeserializationFeature
                                                                .FAIL_ON_UNKNOWN_PROPERTIES)))
                        .build();
    }

    UsernamePasswordAuthenticationToken auth(Long id, boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(id, "actor", "unused@test.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void ownListDetailCreateUpdateUseServerActorAndReturnOnlyDtos() throws Exception {
        when(teams.mine(1, 0, 20))
                .thenReturn(
                        new PageImpl<>(
                                List.of(row),
                                org.springframework.data.domain.PageRequest.of(0, 20),
                                1));
        when(teams.detail(1, 7)).thenReturn(row);
        when(teams.create(eq(1L), any())).thenReturn(row);
        when(teams.update(eq(1L), eq(7L), any())).thenReturn(row);
        mvc.perform(get("/api/teams/me").principal(auth(1L, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7))
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.content[0].memberCount").doesNotExist());
        mvc.perform(get("/api/teams/7").principal(auth(1L, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sportName").value("Tennis"));
        mvc.perform(
                        post("/api/teams")
                                .principal(auth(1L, true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"sportId\":3,\"name\":\"Real Team\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/teams/7"));
        mvc.perform(
                        put("/api/teams/7")
                                .principal(auth(1L, true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Real Team\"}"))
                .andExpect(status().isOk());
        verify(teams).create(1, new Create(3L, "Real Team", null, null));
        verify(teams).update(1, 7, new Update("Real Team", null, null));
    }

    @Test
    void invalidPrincipalsRejectBeforeServiceAndNoAdminShortcutExists() throws Exception {
        mvc.perform(get("/api/teams/me")).andExpect(status().isUnauthorized());
        for (var principal :
                List.of(
                        auth(null, true),
                        auth(0L, true),
                        auth(1L, false),
                        new UsernamePasswordAuthenticationToken("ADMIN", null, List.of())))
            mvc.perform(get("/api/teams/me").principal(principal))
                    .andExpect(status().isUnauthorized());
        verifyNoInteractions(teams);
    }

    @Test
    void bodyCannotAssignOwnershipStatusMembershipOrUpdateSport() throws Exception {
        for (String field :
                List.of("ownerUserId", "actorUserId", "permissions", "members", "status"))
            mvc.perform(
                            post("/api/teams")
                                    .principal(auth(1L, true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            "{\"sportId\":3,\"name\":\"Team\",\""
                                                    + field
                                                    + "\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("INVALID_TEAM_REQUEST"));
        mvc.perform(
                        put("/api/teams/7")
                                .principal(auth(1L, true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Team\",\"sportId\":99}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(teams);
    }

    @Test
    void metadataBoundsAndUnsafeLogoUrlsAreRejected() throws Exception {
        for (String body :
                List.of(
                        "{}",
                        "{\"sportId\":3,\"name\":\" \"}",
                        "{\"sportId\":3,\"name\":\"Team\",\"logoUrl\":\"javascript:alert(1)\"}"))
            mvc.perform(
                            post("/api/teams")
                                    .principal(auth(1L, true))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest());
        assertThrows(IllegalArgumentException.class, () -> new Update("x".repeat(151), null, null));
        assertThrows(
                IllegalArgumentException.class, () -> new Update("Team", "x".repeat(4001), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Update("Team", null, "https://user:password@example.invalid/logo"));
        verifyNoInteractions(teams);
    }

    @Test
    void deniedCommitFailureAndMissingDataNeverLeakInternalsOrReturnSuccess() throws Exception {
        when(teams.detail(1, 7)).thenThrow(new SecurityException("internal SQL details"));
        mvc.perform(get("/api/teams/7").principal(auth(1L, true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TEAM_FORBIDDEN"));
        when(teams.create(eq(1L), any()))
                .thenThrow(
                        new org.springframework.transaction.TransactionSystemException(
                                "secret commit error"));
        mvc.perform(
                        post("/api/teams")
                                .principal(auth(1L, true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"sportId\":3,\"name\":\"Team\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("TEAM_TRANSACTION_UNAVAILABLE"));
        doThrow(new com.sporthub.exception.ResourceNotFoundException("internal fields"))
                .when(teams)
                .detail(1, 7);
        mvc.perform(get("/api/teams/7").principal(auth(1L, true)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("TEAM_NOT_FOUND"));
    }

    @Test
    void noDeleteOrMembershipInventoryEndpointIsInstalled() throws Exception {
        mvc.perform(delete("/api/teams/7").principal(auth(1L, true)))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/teams/7/members").principal(auth(1L, true)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(teams);
    }

    @Test
    void originalUnpagedFixtureReproduces500AndCapturesSerializationRootCause() throws Exception {

        when(teams.mine(1, 0, 20)).thenReturn(new PageImpl<>(List.of(row)));
        var result =
                mvc.perform(get("/api/teams/me").principal(auth(1L, true)))
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.message").value("TEAM_REQUEST_FAILED"))
                        .andReturn();
        var failure = result.getResolvedException();
        assertInstanceOf(
                org.springframework.http.converter.HttpMessageNotWritableException.class, failure);
        Throwable root = failure;
        while (root.getCause() != null) root = root.getCause();
        assertInstanceOf(UnsupportedOperationException.class, root);
        assertEquals(
                "org.springframework.data.domain.Unpaged", root.getStackTrace()[0].getClassName());
        var diagnostic = new java.io.StringWriter();
        failure.printStackTrace(new java.io.PrintWriter(diagnostic));

        System.out.println("ORIGINAL_UNPAGED_FIXTURE_REPRODUCTION\n" + diagnostic);
    }
}
