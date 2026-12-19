package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.entity.*;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

class TournamentDiscoveryServiceTest {
    EntityManager em = mock(EntityManager.class);
    User actor = new User();
    TournamentDiscoveryService service = new TournamentDiscoveryService();
    Tournament tournament = new Tournament();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "em", em);
        actor.setId(1L);
        actor.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        when(em.find(User.class, 1L)).thenReturn(actor);
        var sport = new Sport();
        sport.setId(3L);
        sport.setName("Real sport");
        tournament.setId(9007199254740993L);
        tournament.setSport(sport);
        tournament.setName("Real tournament");
    }

    @Test
    void listFetchesMetadataAndOneGroupedCountWithoutReadingDraftRosterOrLeakingOwner() {
        TypedQuery<Long> count = mock(TypedQuery.class);
        when(count.setParameter(anyString(), any())).thenReturn(count);
        when(count.getSingleResult()).thenReturn(1L);
        when(em.createQuery(startsWith("SELECT COUNT(t)"), eq(Long.class))).thenReturn(count);
        TypedQuery<Tournament> rows = mock(TypedQuery.class);
        when(rows.setParameter(anyString(), any())).thenReturn(rows);
        when(rows.setFirstResult(anyInt())).thenReturn(rows);
        when(rows.setMaxResults(anyInt())).thenReturn(rows);
        when(rows.getResultList()).thenReturn(List.of(tournament));
        when(em.createQuery(startsWith("SELECT t FROM"), eq(Tournament.class))).thenReturn(rows);
        TypedQuery<Object[]> counts = mock(TypedQuery.class);
        when(counts.setParameter(anyString(), any())).thenReturn(counts);
        when(counts.getResultList())
                .thenReturn(Collections.singletonList(new Object[] {tournament.getId(), 2L}));
        when(em.createQuery(startsWith("SELECT e.tournament.id"), eq(Object[].class)))
                .thenReturn(counts);
        tournament.setDescription("Persisted description");
        tournament.setMinPlayersPerTeam(2);
        tournament.setMaxPlayersPerTeam(4);
        var result = service.list(1, "%_!", 0, 20);
        assertEquals(1, result.totalElements());
        assertEquals("9007199254740993", result.content().getFirst().id());
        assertEquals(2, result.content().getFirst().registeredTeams());
        assertFalse(result.content().getFirst().registrationAvailable());
        verify(count).setParameter("keyword", "%!%!_!!%");
        verify(em, times(1)).find(User.class, 1L);
        verify(em, never()).createNativeQuery(anyString());
        verify(em, never()).persist(any());
        verify(em, never()).flush();
        assertEquals(2, result.content().getFirst().minPlayersPerTeam());
        assertEquals(4, result.content().getFirst().maxPlayersPerTeam());
        assertEquals("Persisted description", result.content().getFirst().description());
        service.list(1, "", 3L, "UPCOMING", 0, 20);
        verify(count).setParameter("sport", 3L);
        verify(rows).setParameter("status", "UPCOMING");
        verify(em, atLeastOnce())
                .createQuery(contains("registrationStatus='APPROVED'"), eq(Object[].class));
    }

    @Test
    void inactiveAccountAndInvalidPageNeverQueryTournamentData() {
        actor.setStatus(com.sporthub.enums.UserStatus.INACTIVE);
        assertThrows(SecurityException.class, () -> service.list(1, "", 0, 20));
        verify(em, never()).createQuery(anyString(), any(Class.class));
        actor.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        assertThrows(IllegalArgumentException.class, () -> service.list(1, "", -1, 20));
        assertThrows(
                IllegalArgumentException.class, () -> service.list(1, "", Integer.MAX_VALUE, 50));
    }

    @Test
    void detailIsBoundedAndMissingTournamentIs404() {
        TypedQuery<Tournament> rows = mock(TypedQuery.class);
        when(rows.setParameter(anyString(), any())).thenReturn(rows);
        when(rows.getResultList()).thenReturn(List.of());
        when(em.createQuery(anyString(), eq(Tournament.class))).thenReturn(rows);
        assertThrows(
                com.sporthub.exception.ResourceNotFoundException.class, () -> service.detail(1, 7));
    }
}
