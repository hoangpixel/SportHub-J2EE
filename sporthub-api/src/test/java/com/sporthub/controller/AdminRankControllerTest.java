package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.dto.response.AdminRankResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.AdminRankService;
import com.sporthub.exception.ResourceNotFoundException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminRankControllerTest {
    AdminRankService ranks = mock(AdminRankService.class);
    MockMvc mvc;
    AdminRankResponse row =
            new AdminRankResponse(
                    9007199254740993L,
                    7L,
                    "player",
                    "p@test.invalid",
                    null,
                    null,
                    2L,
                    "Tennis",
                    -351,
                    "IRON",
                    3,
                    1,
                    1,
                    1,
                    null,
                    null);
    static final String URL = "/api/admin/user-sport-ranks";

    @BeforeEach
    void setup() {
        mvc =
                MockMvcBuilders.standaloneSetup(new AdminRankController(ranks))
                        .setControllerAdvice(new AdminRankErrors())
                        .setMessageConverters(
                                new MappingJackson2HttpMessageConverter(
                                        new ObjectMapper().findAndRegisterModules()))
                        .build();
    }

    UsernamePasswordAuthenticationToken auth(Long id, boolean enabled) {
        return new UsernamePasswordAuthenticationToken(
                new CustomUserDetails(id, "actor", "actor@test.invalid", "", enabled, List.of()),
                null,
                List.of());
    }

    @Test
    void listAndDetailReturnDtosAndLosslessIdsOnly() throws Exception {
        when(ranks.list(7, "player", 2L, "IRON", 0, 20))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 20), 1));
        when(ranks.detail(7, row.id())).thenReturn(row);
        mvc.perform(
                        get(URL).principal(auth(7L, true))
                                .param("keyword", "player")
                                .param("sportId", "2")
                                .param("tier", "IRON"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.content[0].ratingPoints").value(-351))
                .andExpect(jsonPath("$.content[0].user").doesNotExist())
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist());
        mvc.perform(get(URL + "/" + row.id()).principal(auth(7L, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rankTier").value("IRON"))
                .andExpect(jsonPath("$.userId").value("7"));
    }

    @Test
    void invalidPrincipalIsRejectedBeforeServiceEvenWithRoleNamedAdmin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        for (var principal :
                List.of(
                        auth(null, true),
                        auth(0L, true),
                        auth(7L, false),
                        new UsernamePasswordAuthenticationToken("ADMIN", null, List.of())))
            mvc.perform(get(URL).principal(principal)).andExpect(status().isUnauthorized());
        verifyNoInteractions(ranks);
    }

    @Test
    void clientActorCannotOverrideServerPrincipal() throws Exception {
        when(ranks.detail(7, 11)).thenReturn(row);
        mvc.perform(get(URL + "/11").param("actorUserId", "999").principal(auth(7L, true)))
                .andExpect(status().isOk());
        verify(ranks).detail(7, 11);
        verifyNoMoreInteractions(ranks);
    }

    @Test
    void invalidTypesAndOverflowAre400BeforeService() throws Exception {
        for (String suffix : List.of("?sportId=nope", "?page=2147483648", "/9223372036854775808"))
            mvc.perform(get(URL + suffix).principal(auth(7L, true)))
                    .andExpect(status().isBadRequest());
        verifyNoInteractions(ranks);
    }

    @Test
    void deniedMissingAndUnavailableReadsAreSanitized() throws Exception {
        when(ranks.detail(7, 11)).thenThrow(new SecurityException("private permission SQL"));
        mvc.perform(get(URL + "/11").principal(auth(7L, true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("RANK_READ_FORBIDDEN"));
        doThrow(new ResourceNotFoundException("private identity")).when(ranks).detail(7, 11);
        mvc.perform(get(URL + "/11").principal(auth(7L, true))).andExpect(status().isNotFound());
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("secret JDBC URL"))
                .when(ranks)
                .detail(7, 11);
        mvc.perform(get(URL + "/11").principal(auth(7L, true)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("RANK_READ_UNAVAILABLE"));
        doThrow(new IllegalStateException("private stack")).when(ranks).detail(7, 11);
        mvc.perform(get(URL + "/11").principal(auth(7L, true)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("RANK_READ_FAILED"));
    }

    @Test
    void writesAreNotRegistered() throws Exception {
        for (String verb : List.of("POST", "PUT", "DELETE"))
            mvc.perform(
                            org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                    .request(
                                            org.springframework.http.HttpMethod.valueOf(verb),
                                            URL + "/11")
                                    .principal(auth(7L, true)))
                    .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(ranks);
    }
}
