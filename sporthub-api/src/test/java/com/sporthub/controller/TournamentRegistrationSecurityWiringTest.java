package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.config.SecurityConfig;
import com.sporthub.security.*;
import com.sporthub.service.TournamentDiscoveryService;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        properties = {
            "spring.config.location=optional:classpath:/registration-no-config/",
            "spring.flyway.enabled=false"
        })
@ContextConfiguration(
        classes = {
            TournamentRegistrationController.class,
            TournamentDiscoveryController.class,
            TournamentRegistrationErrors.class,
            SecurityConfig.class,
            JwtAuthenticationFilter.class
        })
class TournamentRegistrationSecurityWiringTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;
    @MockBean TournamentDiscoveryService reads;
    @MockBean CustomUserDetailsService details;
    @MockBean JwtService jwt;
    @MockBean PasswordEncoder encoder;

    void bearer(boolean enabled) {
        var user =
                new CustomUserDetails(
                        42L, "actor", "fixture@example.invalid", "", enabled, List.of());
        when(jwt.extractUsername("fixture-token")).thenReturn("actor");
        when(details.loadUserByUsername("actor")).thenReturn(user);
        when(jwt.isTokenValid("fixture-token", user)).thenReturn(true);
    }

    @Test
    void anonymousAndDisabledPrincipalsCannotReadRegistrationOrUseMutation() throws Exception {
        for (String path :
                List.of(
                        "/api/tournaments",
                        "/api/tournaments/4/registrations",
                        "/api/tournaments/4/registrations/capabilities"))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        bearer(false);
        mvc.perform(
                        get("/api/tournaments/4/registrations/capabilities")
                                .header("Authorization", "Bearer fixture-token"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(reads);
    }

    @Test
    void enabledPrincipalGetsTruthfulDisabledCapabilityAndNeverAReceipt() throws Exception {
        bearer(true);
        mvc.perform(
                        get("/api/tournaments/4/registrations/capabilities")
                                .header("Authorization", "Bearer fixture-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitAvailable").value(false));
        mvc.perform(
                        post("/api/tournaments/4/registrations")
                                .header("Authorization", "Bearer fixture-token")
                                .contentType("application/json")
                                .content(
                                        "{\"commandId\":\"a8d5650d-a343-426d-b0af-af19e1a6bd1b\",\"teamId\":2,\"memberUserIds\":[8]}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.entryId").doesNotExist());
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(
                context.getBeansOfType(jakarta.persistence.EntityManagerFactory.class).isEmpty());
        assertTrue(
                context.getBeansOfType(
                                com.sporthubrank.persistence.JpaTournamentRegistrationWriter.class)
                        .isEmpty());
    }

    @Test
    void serverPrincipalReachesReadServiceWithoutJwtRoleBypass() throws Exception {
        bearer(true);
        when(reads.list(42, "", 0, 20))
                .thenReturn(new TournamentDiscoveryService.Listing(List.of(), 0, 0, 0));
        mvc.perform(
                        get("/api/tournaments?actorUserId=999")
                                .header("Authorization", "Bearer fixture-token"))
                .andExpect(status().isOk());
        verify(reads).list(42, "", 0, 20);
    }
}
