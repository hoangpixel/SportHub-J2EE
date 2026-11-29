package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.sporthub.security.CustomUserDetails;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Standalone HTTP/principal checks only; no full SecurityConfig/JPA/database or writer exists. */
class TournamentRegistrationControllerTest {
    private MockMvc mvc;
    private static final String ROOT = "/api/tournaments/4/registrations";
    private static final String SUBMIT = "{\"teamId\":2,\"memberUserIds\":[5,8]}";
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new TournamentRegistrationController())
            .setControllerAdvice(new TournamentRegistrationErrors())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES))).build();
    }
    private UsernamePasswordAuthenticationToken principal(Long id, boolean enabled) {
        return new UsernamePasswordAuthenticationToken(new CustomUserDetails(id, "actor", "unused@test.invalid", "", enabled, List.of()), null, List.of());
    }
    @Test void validSubmissionAndApprovalAlwaysReturnSanitized503WithoutSuccess() throws Exception {
        for (String slash : List.of("", "/")) {
            mvc.perform(post(ROOT + slash).principal(principal(1L, true)).contentType(MediaType.APPLICATION_JSON).content(SUBMIT))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value("TOURNAMENT_REGISTRATION_RUNTIME_NOT_READY"))
                .andExpect(jsonPath("$.entryId").doesNotExist());
            mvc.perform(post(ROOT + "/7/approve" + slash).principal(principal(9L, true)).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":1}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.newVersion").doesNotExist());
        }
    }
    @Test void anonymousInvalidAndDisabledPrincipalsCannotReachRegistration() throws Exception {
        mvc.perform(post(ROOT).contentType(MediaType.APPLICATION_JSON).content(SUBMIT)).andExpect(status().isUnauthorized());
        for (var auth : List.of(principal(null, true), principal(0L, true), principal(1L, false),
                new UsernamePasswordAuthenticationToken("generic-admin", null, List.of())))
            mvc.perform(post(ROOT).principal(auth).contentType(MediaType.APPLICATION_JSON).content(SUBMIT))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("TOURNAMENT_AUTHENTICATION_REQUIRED"));
    }
    @Test void malformedScopeMembersVersionAndActorInjectionAre400NotSuccess() throws Exception {
        for (String body : List.of("{}", SUBMIT.replace("[5,8]", "[5,5]"), SUBMIT.replace("\"teamId\"", "\"actorUserId\":99,\"teamId\"")))
            mvc.perform(post(ROOT).principal(principal(1L, true)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("INVALID_TOURNAMENT_REGISTRATION_COMMAND"));
        mvc.perform(post("/api/tournaments/0/registrations").principal(principal(1L, true)).contentType(MediaType.APPLICATION_JSON).content(SUBMIT))
            .andExpect(status().isBadRequest());
        mvc.perform(post(ROOT + "/7/approve").principal(principal(9L, true)).contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":0}"))
            .andExpect(status().isBadRequest());
    }
}
