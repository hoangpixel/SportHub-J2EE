package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sporthub.config.SecurityConfig;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.exception.GlobalExceptionHandler;
import com.sporthub.security.*;
import com.sporthub.service.TeamService;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.TransactionSystemException;

@WebMvcTest(
        properties = {
            "spring.config.location=optional:classpath:/phase9-no-config/",
            "spring.flyway.enabled=false"
        })
@ContextConfiguration(
        classes = {
            TeamController.class,
            AdminTeamController.class,
            TeamErrors.class,
            GlobalExceptionHandler.class,
            SecurityConfig.class,
            JwtAuthenticationFilter.class
        })
class TeamHttpSecurityWiringTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;
    @MockBean TeamService teams;
    @MockBean CustomUserDetailsService details;
    @MockBean JwtService jwt;
    @MockBean PasswordEncoder encoder;

    private void bearer(boolean enabled) {
        var user =
                new CustomUserDetails(
                        42L, "actor", "actor@example.invalid", "", enabled, List.of());
        when(jwt.extractUsername("synthetic-token")).thenReturn("actor");
        when(details.loadUserByUsername("actor")).thenReturn(user);
        when(jwt.isTokenValid("synthetic-token", user)).thenReturn(true);
    }

    @Test
    void anonymousCannotReadOrMutateTeams() throws Exception {
        for (var request :
                List.of(
                        get("/api/admin/teams"),
                        get("/api/admin/teams/7"),
                        get("/api/teams/me"),
                        get("/api/teams/7"),
                        post("/api/teams")
                                .contentType("application/json")
                                .content("{\"sportId\":3,\"name\":\"Team\"}"),
                        put("/api/teams/7")
                                .contentType("application/json")
                                .content("{\"name\":\"Team\"}")))
            mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(teams);
    }

    @Test
    void administrativeReadKeepsJwtIdentityAndPropagatesPersistedGrantRejection() throws Exception {
        bearer(true);
        when(teams.adminDetail(42, 7)).thenThrow(new SecurityException("Persisted VIEW revoked"));
        mvc.perform(
                        get("/api/admin/teams/7?actorUserId=999")
                                .header("Authorization", "Bearer synthetic-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TEAM_FORBIDDEN"));
        verify(teams).adminDetail(42, 7);
    }

    @Test
    void disabledPrincipalIsRejectedBeforeServiceEvenWithValidMockToken() throws Exception {
        bearer(false);
        mvc.perform(get("/api/teams/me").header("Authorization", "Bearer synthetic-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verifyNoInteractions(teams);
    }

    @Test
    void filterPrincipalReachesControllerAndReturnsOnlyServiceDto() throws Exception {
        bearer(true);
        when(teams.detail(42, 7))
                .thenReturn(
                        new TeamResponse(
                                7, 3, "Tennis", 42, "Team", null, null, "ACTIVE", null, null));
        mvc.perform(
                        get("/api/teams/7?actorUserId=999")
                                .header("Authorization", "Bearer synthetic-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.ownerUserId").value(42))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.memberCount").doesNotExist());
        verify(teams).detail(42, 7);
    }

    @Test
    void scopedAdviceWinsOverGlobalAdviceForValidationDenialAndCommitFailure() throws Exception {
        bearer(true);
        mvc.perform(
                        post("/api/teams")
                                .header("Authorization", "Bearer synthetic-token")
                                .contentType("application/json")
                                .content("{\"sportId\":3,\"name\":\"Team\",\"ownerUserId\":999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("INVALID_TEAM_REQUEST"));
        verifyNoInteractions(teams);
        when(teams.detail(42, 7)).thenThrow(new SecurityException("internal grant details"));
        mvc.perform(get("/api/teams/7").header("Authorization", "Bearer synthetic-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("TEAM_FORBIDDEN"));
        when(teams.create(eq(42L), any()))
                .thenThrow(new TransactionSystemException("internal SQL"));
        mvc.perform(
                        post("/api/teams")
                                .header("Authorization", "Bearer synthetic-token")
                                .contentType("application/json")
                                .content("{\"sportId\":3,\"name\":\"Team\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("TEAM_TRANSACTION_UNAVAILABLE"));
    }

    @Test
    void sliceHasNoDatabaseOrUnapprovedRuntimeWriters() {
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(context.getBeansOfType(EntityManagerFactory.class).isEmpty());
        assertTrue(
                context.getBeansOfType(com.sporthubrank.persistence.JpaTeamMembershipWriter.class)
                        .isEmpty());
        assertTrue(
                context.getBeansOfType(com.sporthubrank.persistence.JpaSeasonLifecycleWriter.class)
                        .isEmpty());
    }
}
