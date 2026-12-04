package com.sporthub.security;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.sporthub.config.SecurityConfig;
import com.sporthub.controller.*;
import com.sporthub.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        controllers = {
            StaffMatchController.class,
            RankController.class,
            UserController.class,
            AdminUserController.class,
            AdminAccessController.class
        })
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class ModuleHttpSecurityTest {
    @Autowired MockMvc mvc;
    @MockBean CustomUserDetailsService details;
    @MockBean JwtService jwt;
    @MockBean PasswordEncoder encoder;
    @MockBean MatchLifecycleService matches;
    @MockBean MatchManagementReadService matchReads;
    @MockBean RankService ranks;
    @MockBean UserService users;
    @MockBean MatchHistoryService history;
    @MockBean AccessControlService access;

    @MockBean(name = "contractScope")
    ContractScope contractScope;

    @Test
    void anonymousHas401ForPrivateEndpoints() throws Exception {
        for (String path :
                new String[] {
                    "/api/ranks/me?sportId=1",
                    "/api/ranks/me",
                    "/api/users/me",
                    "/api/users/me/match-history",
                    "/api/admin/users",
                    "/api/staff/matches"
                }) mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "STAFF")
    void roleAloneCannotWriteResultsOrManageUsers() throws Exception {
        mvc.perform(put("/api/staff/matches/1/start")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/users")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/access/roles")).andExpect(status().isForbidden());
        verifyNoInteractions(matches, users, access);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_STAFF", "MANAGE_MATCHES"})
    void permissionAllowsStartAndValidResult() throws Exception {
        when(contractScope.matchAllowed(any(), eq(1L))).thenReturn(true);
        mvc.perform(put("/api/staff/matches/1/start")).andExpect(status().isOk());
        mvc.perform(
                        put("/api/staff/matches/1/result")
                                .contentType("application/json")
                                .content(
                                        "{\"team1Score\":11,\"team2Score\":7,\"team1PlayerIds\":[1],\"team2PlayerIds\":[2]}"))
                .andExpect(status().isOk());
        verify(matches).start(1L);
        verify(matches).complete(eq(1L), any(), eq("user"));
    }

    @Test
    @WithMockUser(authorities = {"ROLE_STAFF", "MANAGE_MATCHES", "VIEW_USERS"})
    void staffPermissionDoesNotExposeUnassignedMatchesOrGlobalCustomers() throws Exception {
        mvc.perform(put("/api/staff/matches/1/start")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/users")).andExpect(status().isForbidden());
        verifyNoInteractions(matches, users);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_STAFF", "MANAGE_MATCHES"})
    void invalidResultBodyHas400() throws Exception {
        mvc.perform(
                        put("/api/staff/matches/1/result")
                                .contentType("application/json")
                                .content(
                                        "{\"team1Score\":-1,\"team2Score\":7,\"team1PlayerIds\":[],\"team2PlayerIds\":[2]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(matches);
    }

    @Test
    @WithMockUser(username = "alice")
    void historyAlwaysUsesAuthenticatedUsername() throws Exception {
        mvc.perform(get("/api/users/me/match-history?userId=999&sportId=2&result=WIN"))
                .andExpect(status().isOk());
        verify(history).getMyMatchHistory("alice", 0, 10, 2L, com.sporthub.enums.MatchResult.WIN);
    }

    @Test
    void jwtForDeletedUserRemains401InsteadOf500() throws Exception {
        when(jwt.extractUsername("deleted")).thenReturn("gone");
        when(details.loadUserByUsername("gone"))
                .thenThrow(
                        new org.springframework.security.core.userdetails.UsernameNotFoundException(
                                "gone"));
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer deleted"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"ROLE_ADMIN", "VIEW_USERS"})
    void adminUserSearchFiltersArePassedThrough() throws Exception {
        mvc.perform(
                        get(
                                "/api/admin/users?keyword=abc&status=ACTIVE&role=STAFF&sortBy=username&direction=asc"))
                .andExpect(status().isOk());
        verify(users)
                .getUsers(
                        "abc",
                        0,
                        10,
                        com.sporthub.enums.UserStatus.ACTIVE,
                        "STAFF",
                        "username",
                        "asc");
    }

    @Test
    @WithMockUser
    void invalidFilterOrSportIdHas400() throws Exception {
        mvc.perform(get("/api/users/me/match-history?result=INVALID"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/ranks/me?sportId=not-a-number")).andExpect(status().isBadRequest());
        verifyNoInteractions(history, ranks);
    }

    @Test
    @WithMockUser(username = "alice")
    void personalRankWithoutSportReturnsPersistedRankList() throws Exception {
        var persisted =
                new com.sporthub.dto.response.RankSummaryDto(
                        7L,
                        "alice",
                        "Alice",
                        null,
                        1L,
                        "Badminton",
                        0,
                        "IRON",
                        0,
                        0,
                        0,
                        0,
                        42L,
                        null);
        when(ranks.getMyRanks("alice")).thenReturn(java.util.List.of(persisted));
        mvc.perform(get("/api/ranks/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(42))
                .andExpect(jsonPath("$[0].userId").value(7))
                .andExpect(jsonPath("$[0].ratingPoints").value(0));
        verify(ranks).getMyRanks("alice");
        verify(ranks, never()).getMyRank(anyString(), anyLong());
    }

    @Test
    @WithMockUser(roles = "USER")
    void ordinaryUserCanReadLeaderboardWithoutStaffPermission() throws Exception {
        when(ranks.leaderboard(1L, 0, 20)).thenReturn(org.springframework.data.domain.Page.empty());
        mvc.perform(get("/api/ranks/leaderboard?sportId=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("totalElements").value(0));
        verify(ranks).leaderboard(1L, 0, 20);
    }

    @Test
    @WithMockUser(username = "alice")
    void personalRankIgnoresCallerSuppliedUserId() throws Exception {
        mvc.perform(get("/api/ranks/me?sportId=1&userId=999")).andExpect(status().isOk());
        verify(ranks).getMyRank("alice", 1L);
    }
}
