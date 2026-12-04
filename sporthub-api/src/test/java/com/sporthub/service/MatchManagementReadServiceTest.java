package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.repository.MatchRepository;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.data.domain.*;

class MatchManagementReadServiceTest {
    MatchRepository repo = mock(MatchRepository.class);
    MatchLifecycleService lifecycle = mock(MatchLifecycleService.class);
    ContractScope scope = mock(ContractScope.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    MatchManagementReadService service =
            new MatchManagementReadService(repo, lifecycle, scope, jdbc);

    org.springframework.security.core.Authentication actor(String role, String grant) {
        return new UsernamePasswordAuthenticationToken(
                "actor",
                "",
                List.of(new SimpleGrantedAuthority(role), new SimpleGrantedAuthority(grant)));
    }

    @BeforeEach
    void setup() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("actor"))).thenReturn(1);
        when(jdbc.queryForList("SELECT id FROM venues", Long.class)).thenReturn(List.of(10L, 20L));
    }

    @Test
    void adminUsesOriginalGlobalList() {
        var auth = actor("ROLE_ADMIN", "MANAGE_MATCHES");
        when(lifecycle.filteredList(null, null, null, "", 0, 20)).thenReturn(Page.empty());
        service.list(auth, null, null, null, "", 0, 20);
        verify(lifecycle).filteredList(null, null, null, "", 0, 20);
        verifyNoInteractions(repo, scope);
    }

    @Test
    void ownerAndStaffQueriesAreScopedBeforePaginationAndTournamentFiltering() {
        for (String role : List.of("ROLE_OWNER", "ROLE_STAFF")) {
            var auth = actor(role, "VIEW_MATCHES");
            when(scope.venueReadable(auth, 10)).thenReturn(true);
            when(scope.venueReadable(auth, 20)).thenReturn(false);
            when(repo.searchManagementScoped(
                            eq(List.of(10L)),
                            eq(999L),
                            isNull(),
                            isNull(),
                            isNull(),
                            isNull(),
                            any(),
                            any(),
                            any()))
                    .thenReturn(Page.empty());
            service.list(auth, 999L, null, null, "", 0, 20);
            verify(repo, atLeastOnce())
                    .searchManagementScoped(
                            eq(List.of(10L)),
                            eq(999L),
                            isNull(),
                            isNull(),
                            isNull(),
                            isNull(),
                            any(),
                            any(),
                            any());
        }
        verifyNoInteractions(lifecycle);
    }

    @Test
    void emptyAssignmentReturnsEmptyWithoutGlobalFallback() {
        var auth = actor("ROLE_STAFF", "VIEW_MATCHES");
        assertEquals(0, service.list(auth, null, null, null, "", 0, 20).getTotalElements());
        assertTrue(service.tournaments(auth).isEmpty());
        verifyNoInteractions(repo, lifecycle);
    }

    @Test
    void missingRolePermissionOrRevokedGrantCannotRead() {
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () ->
                        service.list(
                                actor("ROLE_USER", "VIEW_MATCHES"), null, null, null, "", 0, 20));
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> service.list(actor("ROLE_STAFF", "VIEW_TEAMS"), null, null, null, "", 0, 20));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq("actor"))).thenReturn(0);
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> service.tournaments(actor("ROLE_STAFF", "VIEW_MATCHES")));
        verifyNoInteractions(repo, lifecycle, scope);
    }
}
