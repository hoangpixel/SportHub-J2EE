package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.TeamMembershipHttpRuntime;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamMembershipReadService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;

class TeamMembershipReadControllerTest {
    final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    final org.springframework.beans.factory.ObjectProvider provider =
            mock(org.springframework.beans.factory.ObjectProvider.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        var reads =
                new TeamMembershipReadService(
                        new TeamMembershipHttpRuntime(new MockEnvironment(), provider), tx);
        mvc =
                MockMvcBuilders.standaloneSetup(new TeamMembershipReadController(reads))
                        .setControllerAdvice(new TeamMembershipErrors())
                        .setMessageConverters(
                                new MappingJackson2HttpMessageConverter(
                                        new ObjectMapper().findAndRegisterModules()))
                        .build();
    }

    UsernamePasswordAuthenticationToken auth(boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(1L, "actor", "unused@test.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void allReadsAndLookupReturnSanitized503WithNoPersistence() throws Exception {
        mvc.perform(get("/api/teams/3/members").principal(auth(true)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("MEMBERSHIP_RUNTIME_NOT_READY"));
        mvc.perform(get("/api/team-memberships/invitations/me").principal(auth(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(
                        post("/api/teams/3/membership-invitee")
                                .principal(auth(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"person@example.invalid\"}"))
                .andExpect(status().isServiceUnavailable());
        verifyNoInteractions(tx, provider);
    }

    @Test
    void missingDisabledAndForgedPrincipalRejectBeforeRuntime() throws Exception {
        mvc.perform(get("/api/teams/3/members")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/teams/3/members").principal(auth(false)))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/teams/3/members")
                                .principal(
                                        new UsernamePasswordAuthenticationToken(
                                                "ADMIN", null, List.of())))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(tx, provider);
    }

    @Test
    void actorAndGrantsCannotBeSuppliedInLookupJson() throws Exception {
        mvc.perform(
                        post("/api/teams/3/membership-invitee")
                                .principal(auth(true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"person@example.invalid\",\"actorUserId\":9}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(tx, provider);
    }
}
