package com.sporthub.controller;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.SecurityConfig;
import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.security.CustomUserDetailsService;
import com.sporthub.security.JwtAuthenticationFilter;
import com.sporthub.security.JwtService;
import com.sporthub.service.RankService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class RankPublicSecurityTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, RankController.class})
    static class TestConfig {
        @Bean
        RankService ranks() {
            return mock(RankService.class);
        }

        @Bean
        CustomUserDetailsService details() {
            return mock(CustomUserDetailsService.class);
        }

        @Bean
        JwtService jwt() {
            return mock(JwtService.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return mock(PasswordEncoder.class);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        JwtAuthenticationFilter jwtFilter(JwtService jwt, CustomUserDetailsService details) {
            return new JwtAuthenticationFilter(jwt, details);
        }
    }

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private RankService ranks;
    private static final List<String> ROOTS = List.of("/api/ranks", "/api/user-sport-ranks");

    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.getEnvironment()
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "rank-security-test",
                                Map.of(
                                        "jwt.expiration",
                                        "3600000",
                                        "jwt.secret",
                                        "test-only-unused-secret")));
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        ranks = context.getBean(RankService.class);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void closeContext() {
        if (context != null) context.close();
    }

    private RankSummaryDto publicRank() {
        return new RankSummaryDto(
                7L,
                "player",
                "Public name",
                null,
                2L,
                "Badminton",
                -351,
                "IRON",
                10,
                3,
                5,
                2,
                12L,
                null);
    }

    @Test
    void anonymousCanReadPublicUserRanksAndPagedLeaderboardsWithoutPrivateFields()
            throws Exception {
        when(ranks.getUserRanks(7L)).thenReturn(List.of(publicRank()));
        when(ranks.getRank(7L, 2L)).thenReturn(publicRank());
        when(ranks.leaderboard(2L, 1, 5))
                .thenReturn(new PageImpl<>(List.of(publicRank()), PageRequest.of(1, 5), 6));
        for (String root : ROOTS) {
            mvc.perform(get(root + "/users/7"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].ratingPoints").value(-351))
                    .andExpect(jsonPath("$[0].email").doesNotExist())
                    .andExpect(jsonPath("$[0].phone").doesNotExist());
            mvc.perform(get(root + "/users/7/sports/2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rankTier").value("IRON"))
                    .andExpect(jsonPath("$.passwordHash").doesNotExist())
                    .andExpect(jsonPath("$.credentialVersion").doesNotExist())
                    .andExpect(jsonPath("$.userRoles").doesNotExist());
            for (String board :
                    List.of(root + "/leaderboard?sportId=2", root + "/sports/2/leaderboard")) {
                mvc.perform(get(board).param("page", "1").param("size", "5"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.number").value(1))
                        .andExpect(jsonPath("$.size").value(5))
                        .andExpect(jsonPath("$.totalElements").value(6))
                        .andExpect(jsonPath("$.content[0].ratingPoints").value(-351))
                        .andExpect(jsonPath("$.content[0].email").doesNotExist());
            }
        }
        verify(ranks, never()).getMyRanks(anyString());
        verify(ranks, never()).getMyRank(anyString(), anyLong());
        verify(ranks, never()).getOrCreateRank(anyLong(), anyLong());
        verify(ranks, never()).lockOrCreate(anyLong(), anyLong());
    }

    @Test
    void anonymousMeRequestsAre401AndNeverReachPrivateReads() throws Exception {
        for (String root : ROOTS) {
            for (String path : List.of("/me", "/me?sportId=2", "/me/2")) {
                mvc.perform(get(root + path))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.ratingPoints").doesNotExist())
                        .andExpect(jsonPath("$.userId").doesNotExist());
            }
        }
        verifyNoInteractions(ranks);
    }

    @Test
    void bearerMeUsesTheCurrentPrincipalWithoutAdministrativeGrants() throws Exception {
        var account = User.withUsername("player").password("unused").authorities(List.of()).build();
        when(context.getBean(JwtService.class).extractUsername("rank-test-token"))
                .thenReturn("player");
        when(context.getBean(CustomUserDetailsService.class).loadUserByUsername("player"))
                .thenReturn(account);
        when(context.getBean(JwtService.class).isTokenValid("rank-test-token", account))
                .thenReturn(true);
        when(ranks.getMyRank("player", 2L)).thenReturn(publicRank());
        for (String root : ROOTS) {
            mvc.perform(get(root + "/me/2").header("Authorization", "Bearer rank-test-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value(7));
        }
        verify(ranks, times(2)).getMyRank("player", 2L);
    }

    @Test
    void publicAllowlistDoesNotOpenMutationsPrivateSubpathsAdminOrSupport() throws Exception {
        for (String root : ROOTS) {
            for (String path :
                    List.of("/users/7", "/users/7/sports/2", "/leaderboard", "/me/sports/2")) {
                mvc.perform(post(root + path)).andExpect(status().isUnauthorized());
                mvc.perform(put(root + path)).andExpect(status().isUnauthorized());
                mvc.perform(delete(root + path)).andExpect(status().isUnauthorized());
            }
            for (String path : List.of("/users/7/private", "/users/export", "/admin")) {
                mvc.perform(get(root + path)).andExpect(status().isUnauthorized());
            }
        }
        for (String path :
                List.of(
                        "/api/admin/users",
                        "/api/staff/conversations",
                        "/api/support/conversations")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/rank-seasons/1/finalize")).andExpect(status().isUnauthorized());
        verifyNoInteractions(ranks);
    }
}
