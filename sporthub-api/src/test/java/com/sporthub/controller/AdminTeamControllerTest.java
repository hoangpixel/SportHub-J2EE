package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.PageImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminTeamControllerTest {
    @Test
    void administrativeCreateAuthenticatesActorAndRejectsActorInjection() throws Exception {
        when(teams.createForOwner(eq(99L), eq(7L), any()))
                .thenReturn(
                        new TeamResponse(
                                8, 3, "Sport", 7, "Team", null, null, "ACTIVE", null, null,
                                "Owner"));
        mvc.perform(
                        post("/api/admin/teams")
                                .principal(auth)
                                .contentType("application/json")
                                .content("{\"ownerUserId\":7,\"sportId\":3,\"name\":\"Team\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerUserId").value(7));
        verify(teams).createForOwner(eq(99L), eq(7L), any());
        mvc.perform(
                        post("/api/admin/teams")
                                .principal(auth)
                                .contentType("application/json")
                                .content(
                                        "{\"actorUserId\":1,\"ownerUserId\":7,\"sportId\":3,\"name\":\"Team\"}"))
                .andExpect(status().isBadRequest());
    }

    final TeamService teams = mock(TeamService.class);
    final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new AdminTeamController(teams))
                    .setControllerAdvice(new TeamErrors())
                    .build();
    final UsernamePasswordAuthenticationToken auth =
            new UsernamePasswordAuthenticationToken(
                    new CustomUserDetails(99L, "admin", "test@invalid.test", "", true, List.of()),
                    null,
                    List.of());

    @Test
    void readsUseAuthenticatedActorAndReturnOnlyBoundedDtos() throws Exception {
        var view =
                new TeamService.AdminView(
                        new TeamResponse(
                                7,
                                3,
                                "Sport",
                                1,
                                "Team",
                                null,
                                null,
                                "ACTIVE",
                                null,
                                null,
                                "Actual owner"),
                        true,
                        false);
        when(teams.inventory(99, "abc", 3L, "ACTIVE", 0, 20))
                .thenReturn(
                        new PageImpl<>(
                                List.of(view),
                                org.springframework.data.domain.PageRequest.of(0, 20),
                                1));
        when(teams.adminDetail(99, 7)).thenReturn(view);
        mvc.perform(
                        get("/api/admin/teams?keyword=abc&sportId=3&status=ACTIVE&actorUserId=1")
                                .principal(auth))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content[0].team.ownerName").value("Actual owner"))
                .andExpect(jsonPath("$.content[0].canManageMembership").value(false))
                .andExpect(jsonPath("$.content[0].team.password").doesNotExist());
        mvc.perform(get("/api/admin/teams/7").principal(auth)).andExpect(status().isOk());
    }

    @Test
    void unauthorizedAndDeniedReadsNeverExposeInventoryOrInternalErrors() throws Exception {
        mvc.perform(get("/api/admin/teams")).andExpect(status().isUnauthorized());
        verifyNoInteractions(teams);
        when(teams.adminDetail(99, 7)).thenThrow(new SecurityException("private query"));
        mvc.perform(get("/api/admin/teams/7").principal(auth))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TEAM_FORBIDDEN"));
    }
}
