package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.config.TeamMembershipHttpRuntime;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;

class TeamMembershipReadServiceTest {
    final EntityManager em = mock(EntityManager.class);
    final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    final TeamMembershipHttpRuntime guard = mock(TeamMembershipHttpRuntime.class);
    TeamMembershipReadService service;

    @BeforeEach
    void setup() {
        service = new TeamMembershipReadService(guard, tx);
        ReflectionTestUtils.setField(service, "em", em);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        query("SELECT id FROM users", List.of(1L));
        query("SELECT owner_user_id", Collections.singletonList(new Object[] {1L, "ACTIVE"}));
        query("SELECT p.id", List.of());
    }

    Query query(String prefix, List<?> result) {
        var q = mock(Query.class);
        when(em.createNativeQuery(startsWith(prefix))).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.setFirstResult(anyInt())).thenReturn(q);
        when(q.setMaxResults(anyInt())).thenReturn(q);
        doReturn(result).when(q).getResultList();
        return q;
    }

    @Test
    void realDisabledAndUnapprovedGuardsRejectBeforeTransactionOrJpa() {
        for (boolean enabled : List.of(false, true)) {
            var env =
                    new MockEnvironment()
                            .withProperty("sporthub.team.membership.enabled", "" + enabled)
                            .withProperty("sporthub.team.membership.rollout-approved", "true");
            var provider = mock(org.springframework.beans.factory.ObjectProvider.class);
            var real =
                    new TeamMembershipReadService(new TeamMembershipHttpRuntime(env, provider), tx);
            ReflectionTestUtils.setField(real, "em", em);
            assertEquals(
                    503,
                    assertThrows(
                                    org.springframework.web.server.ResponseStatusException.class,
                                    () -> real.members(1, 3, 0, 20))
                            .getStatusCode()
                            .value());
            assertEquals(
                    503,
                    assertThrows(
                                    org.springframework.web.server.ResponseStatusException.class,
                                    () -> real.lookup(1, 3, "user@example.invalid"))
                            .getStatusCode()
                            .value());
            assertEquals(
                    503,
                    assertThrows(
                                    org.springframework.web.server.ResponseStatusException.class,
                                    () -> real.invitations(1, 0, 20))
                            .getStatusCode()
                            .value());
            verifyNoInteractions(em, tx, provider);
        }
    }

    @Test
    void memberListReturnsOnlyPersistedRowsAndBoundedPreconditions() {
        Object[] row = {
            7L,
            3L,
            2L,
            "member",
            "Public name",
            "Team",
            "ACTIVE",
            1L,
            2L,
            "Football",
            "ACTIVE",
            "https://example.invalid/team.png",
            "MEMBER",
            "https://example.invalid/player.png",
            "Current sender",
            "2026-12-02T12:00:00.123456"
        };
        var members = query("SELECT m.id", Collections.singletonList(row));
        var count = query("SELECT COUNT(*) FROM team_members", List.of());
        when(count.getSingleResult()).thenReturn(21L, 20L, 1L);
        var result = service.members(1, 3, 0, 20);
        var member = result.members().getContent().getFirst();
        assertEquals(2, member.userId());
        assertEquals("Public name", member.displayName());
        assertEquals(Status.ACTIVE, member.status());
        assertEquals("Football", member.sportName());
        assertEquals("ACTIVE", member.teamStatus());
        assertEquals("https://example.invalid/player.png", member.avatarUrl());
        assertEquals("https://example.invalid/team.png", member.logoUrl());
        assertEquals(1, member.invitationGeneration());
        assertEquals(2, member.version());
        assertEquals(1, result.actorUserId());
        assertEquals(1, result.ownerUserId());
        assertEquals("MEMBER", member.teamRole());
        assertEquals("Current sender", member.invitedByName());
        assertEquals("2026-12-02T12:00:00.123456", member.invitedAt());
        assertEquals(20L, result.activeTotal());
        assertEquals(1L, result.invitedTotal());
        assertEquals(21, result.members().getTotalElements());
        verify(members).setParameter("team", 3L);
        verify(members).setMaxResults(20);
        verify(em, never()).persist(any());
        verify(tx).commit(any());
    }

    @Test
    void lookupIsOwnerOnlyAndDoesNotEnumerateEmailsForUnrelatedUsers() {
        query("SELECT owner_user_id", Collections.singletonList(new Object[] {99L, "ACTIVE"}));
        assertThrows(SecurityException.class, () -> service.lookup(1, 3, "person@example.invalid"));
        verify(em, never()).createNativeQuery(contains("u.email"));
    }

    @Test
    void exactEmailReturnsRealSubjectAndReinvitePreconditionsWithoutWriting() {
        var users =
                query(
                        "SELECT u.id",
                        Collections.singletonList(
                                new Object[] {2L, "invitee", "Actual user", "ACTIVE"}));
        query(
                "SELECT status,invitation_generation",
                Collections.singletonList(new Object[] {"REMOVED", 3L, 8L}));
        var result = service.lookup(1, 3, " person@example.invalid ");
        assertEquals(2, result.userId());
        assertEquals(3, result.invitationGeneration());
        assertEquals(8, result.expectedVersion());
        verify(users).setParameter("email", "person@example.invalid");
        verify(em, never()).persist(any());
    }

    @Test
    void persistedManagerCanLookUpByUsernameWithoutBecomingOwner() {
        query("SELECT owner_user_id", Collections.singletonList(new Object[] {99L, "ACTIVE"}));
        query("SELECT p.id", List.of(7L));
        query(
                "SELECT u.id",
                Collections.singletonList(
                        new Object[] {
                            2L,
                            "invitee",
                            "Actual user",
                            "ACTIVE",
                            "https://example.invalid/avatar.png"
                        }));
        query("SELECT status,invitation_generation", List.of());
        var result = service.lookup(1, 3, "invitee");
        assertEquals(2, result.userId());
        assertNotNull(result.avatarUrl());
        verify(em, never()).persist(any());
    }

    @Test
    void duplicateAndInactiveInviteesAreRejected() {
        query(
                "SELECT u.id",
                Collections.singletonList(new Object[] {2L, "invitee", "Actual user", "ACTIVE"}));
        query(
                "SELECT status,invitation_generation",
                Collections.singletonList(new Object[] {"INVITED", 1L, 1L}));
        assertThrows(ConflictException.class, () -> service.lookup(1, 3, "person@example.invalid"));
        query(
                "SELECT u.id",
                Collections.singletonList(new Object[] {2L, "invitee", "Actual user", "INACTIVE"}));
        assertThrows(ConflictException.class, () -> service.lookup(1, 3, "person@example.invalid"));
        verify(em, never()).persist(any());
    }

    @Test
    void invitedInboxUsesAuthenticatedActorScope() {
        var rows =
                query(
                        "SELECT m.id",
                        Collections.singletonList(
                                new Object[] {
                                    8L,
                                    3L,
                                    1L,
                                    "me",
                                    "Me",
                                    "Team",
                                    "INVITED",
                                    2L,
                                    4L,
                                    "Football",
                                    "ACTIVE",
                                    null,
                                    "MEMBER",
                                    null
                                }));
        var count = query("SELECT COUNT(*) FROM team_members", List.of());
        when(count.getSingleResult()).thenReturn(1L);
        assertEquals(
                Status.INVITED, service.invitations(1, 0, 20).getContent().getFirst().status());
        verify(rows).setParameter("actor", 1L);
    }

    @Test
    void joinedTeamsExcludeOwnershipAndRequireActiveMembershipWithoutDuplicatingTeams() {
        var q =
                query(
                        "SELECT t.id,t.name",
                        Collections.singletonList(
                                new Object[] {3L, "Joined team", "Sport", "ACTIVE", null}));
        var count = query("SELECT COUNT(*) FROM team_members", List.of());
        when(count.getSingleResult()).thenReturn(1L);
        assertEquals(3, service.joinedTeams(1, 0, 20).getContent().getFirst().id());
        verify(q).setParameter("actor", 1L);
        verify(em, times(2))
                .createNativeQuery(
                        contains("BINARY m.status='ACTIVE' AND t.owner_user_id<>:actor"));
    }

    @Test
    void inactiveActorsMalformedPagesAndMissingTeamFailClosed() {
        assertThrows(
                IllegalArgumentException.class, () -> service.members(1, 3, Integer.MAX_VALUE, 20));
        query("SELECT id FROM users", List.of());
        assertThrows(SecurityException.class, () -> service.members(1, 3, 0, 20));
        query("SELECT id FROM users", List.of(1L));
        query("SELECT owner_user_id", List.of());
        assertThrows(ResourceNotFoundException.class, () -> service.members(1, 3, 0, 20));
        verify(em, never()).persist(any());
    }
}
