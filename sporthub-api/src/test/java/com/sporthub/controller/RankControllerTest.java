package com.sporthub.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.exception.GlobalExceptionHandler;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.service.RankService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RankControllerTest {
    private final RankService service = mock(RankService.class);
    private final UsernamePasswordAuthenticationToken player =
            new UsernamePasswordAuthenticationToken("player", "unused", List.of());
    private RankController controller;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var factory = new ProxyFactory(new RankController(service));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        controller = (RankController) factory.getProxy();
        mvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
        SecurityContextHolder.getContext().setAuthentication(player);
    }

    @AfterEach
    void clearPrincipal() {
        SecurityContextHolder.clearContext();
    }

    private RankSummaryDto zeroRank() {
        return new RankSummaryDto(
                7L, "player", null, null, 2L, "Badminton", 0, "IRON", 0, 0, 0, 0, 12L, null);
    }

    @Test
    void currentUserReadsUseAuthenticatedNameAndKeepLegacyAndHandoffRoutes() throws Exception {
        when(service.getMyRank("player", 2L)).thenReturn(zeroRank());
        mvc.perform(get("/api/ranks/me").param("sportId", "2").principal(player))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(12));
        mvc.perform(get("/api/user-sport-ranks/me/2").principal(player))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ratingPoints").value(0));
        verify(service, times(2)).getMyRank("player", 2L);
    }

    @Test
    void absentRankIs404WherePersistedZeroIs200() throws Exception {
        when(service.getMyRank("player", 2L))
                .thenThrow(new ResourceNotFoundException("Rank not found"));
        mvc.perform(get("/api/ranks/me/2").principal(player)).andExpect(status().isNotFound());
        doReturn(zeroRank()).when(service).getMyRank("player", 2L);
        mvc.perform(get("/api/ranks/me/2").principal(player))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rankTier").value("IRON"));
    }

    @Test
    void listAndUserDetailReadsNeedNoAdminOrFinalizeGrant() throws Exception {
        when(service.getMyRanks("player")).thenReturn(List.of());
        when(service.getUserRanks(7L)).thenReturn(List.of(zeroRank()));
        when(service.getRank(7L, 2L)).thenReturn(zeroRank());
        mvc.perform(get("/api/user-sport-ranks/me").principal(player))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        mvc.perform(get("/api/ranks/users/7").principal(player))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sportId").value(2));
        mvc.perform(get("/api/user-sport-ranks/users/7/sports/2").principal(player))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(7));
        assertTrue(player.getAuthorities().isEmpty());
    }

    @Test
    void leaderboardAliasesForwardZeroBasedPaging() throws Exception {
        when(service.leaderboard(2L, 1, 5)).thenReturn(Page.empty(PageRequest.of(1, 5)));
        mvc.perform(
                        get("/api/ranks/leaderboard")
                                .param("sportId", "2")
                                .param("page", "1")
                                .param("size", "5")
                                .principal(player))
                .andExpect(status().isOk());
        mvc.perform(
                        get("/api/user-sport-ranks/sports/2/leaderboard")
                                .param("page", "1")
                                .param("size", "5")
                                .principal(player))
                .andExpect(status().isOk());
        verify(service, times(2)).leaderboard(2L, 1, 5);
    }

    @Test
    void anonymousPrincipalCannotReadPrivateRankContracts() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new AnonymousAuthenticationToken(
                                "key",
                                "anonymousUser",
                                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThrows(AccessDeniedException.class, () -> controller.me(player, 2L));
        assertThrows(AccessDeniedException.class, () -> controller.mine(player));
        assertThrows(AccessDeniedException.class, () -> controller.mySport(player, 2L));
        verifyNoInteractions(service);
    }

    @Test
    void explicitCreateRemainsUnavailableUntilSeasonBarrierExists() throws Exception {

        mvc.perform(post("/api/user-sport-ranks/me/sports/2").principal(player))
                .andExpect(result -> assertNull(result.getHandler()));
        mvc.perform(
                        put("/api/ranks/users/7/sports/2")
                                .contentType("application/json")
                                .content("{\"ratingPoints\":999}")
                                .principal(player))
                .andExpect(result -> assertNull(result.getHandler()));
        verifyNoInteractions(service);
    }
}
