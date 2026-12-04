package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.dto.request.TeamRequests.*;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class TeamServiceTest {
    final TeamRepository teams = mock(TeamRepository.class);
    final SportRepository sports = mock(SportRepository.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final EntityManager em = mock(EntityManager.class);
    final Query actor = mock(Query.class), grant = mock(Query.class), adminRole = mock(Query.class);
    final Sport sport = new Sport();
    final User owner = new User();
    final Team team = new Team();
    TeamService service;

    @Test
    void globalInventoryUsesPersistedViewGrantEscapedFiltersAndActualOwner() {
        when(teams.findInventory(any(), any(), anyString(), any()))
                .thenReturn(new PageImpl<>(List.of(team)));
        var result = service.inventory(99, "%_!", 3L, "ACTIVE", 0, 20).getContent().getFirst();
        assertEquals(1, result.team().ownerUserId());
        assertEquals("Public owner name", result.team().ownerName());
        assertTrue(result.canEditMetadata());
        assertTrue(result.canManageMembership());
        verify(teams)
                .findInventory(
                        3L, "ACTIVE", "%!%!_!!%", PageRequest.of(0, 20, Sort.by("id").ascending()));
        verify(grant).setParameter("code", "VIEW_TEAMS");
        verify(em, never()).persist(any());
    }

    @Test
    void revokedViewOrInactiveActorRejectsBeforeGlobalRepositoryAccess() {
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> service.inventory(99, null, null, null, 0, 20));
        verifyNoInteractions(teams);
        verify(adminRole, never()).getResultList();
        when(actor.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> service.adminDetail(99, 7));
        verifyNoInteractions(teams);
    }

    @Test
    void globalDetailExposesMetadataCapabilityButNeverGivesAdminMembershipOwnership() {
        when(teams.findDetailed(7L)).thenReturn(Optional.of(team));

        var currentCode = new java.util.concurrent.atomic.AtomicReference<String>();
        when(grant.setParameter(eq("code"), any()))
                .thenAnswer(
                        call -> {
                            currentCode.set(call.getArgument(1));
                            return grant;
                        });
        when(grant.getResultList())
                .thenAnswer(
                        call -> "VIEW_TEAMS".equals(currentCode.get()) ? List.of(5L) : List.of());
        var readonly = service.adminDetail(99, 7);
        assertFalse(readonly.canEditMetadata());
        assertFalse(readonly.canManageMembership());
        when(adminRole.getResultList()).thenReturn(List.of(4L));
        var admin = service.adminDetail(99, 7);
        assertTrue(admin.canEditMetadata());
        assertFalse(admin.canManageMembership());
        var ownerView = service.adminDetail(1, 7);
        assertTrue(ownerView.canManageMembership());
        assertSame(owner, team.getOwnerUser());
    }

    @Test
    void invalidInventoryFiltersDoNotQueryOrOpenTransactions() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.inventory(1, null, null, "UNKNOWN", 0, 20));
        assertThrows(
                IllegalArgumentException.class, () -> service.inventory(1, null, 0L, null, 0, 20));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.inventory(1, "x".repeat(151), null, null, 0, 20));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.inventory(1, null, null, null, Integer.MAX_VALUE, 50));
        verifyNoInteractions(teams, manager);
    }

    @BeforeEach
    void setup() {
        service = new TeamService(teams, sports, manager);
        ReflectionTestUtils.setField(service, "em", em);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus(true));
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(em.createNativeQuery(startsWith("SELECT id FROM users"))).thenReturn(actor);
        when(em.createNativeQuery(startsWith("SELECT p.id"))).thenReturn(grant);
        when(em.createNativeQuery(startsWith("SELECT r.id"))).thenReturn(adminRole);
        when(adminRole.setParameter(anyString(), any())).thenReturn(adminRole);
        when(adminRole.getResultList()).thenReturn(List.of());
        when(actor.setParameter(anyString(), any())).thenReturn(actor);
        when(grant.setParameter(anyString(), any())).thenReturn(grant);
        when(actor.getResultList()).thenReturn(List.of(1L));
        when(grant.getResultList()).thenReturn(List.of(5L));
        sport.setId(3L);
        sport.setName("Tennis");
        sport.setStatus(SportStatus.ACTIVE);
        owner.setId(1L);
        owner.setUsername("owner-from-database");
        var profile = new UserProfile();
        profile.setUser(owner);
        profile.setFullName("Public owner name");
        owner.setProfile(profile);
        profile.setAvatarUrl("https://example.invalid/owner.png");
        team.setId(7L);
        team.setName("Original");
        team.setOwnerUser(owner);
        team.setSport(sport);
        when(sports.findLockedById(3L)).thenReturn(Optional.of(sport));
        when(teams.findSportId(7L)).thenReturn(Optional.of(3L));
        when(em.find(Team.class, 7L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(team);
        when(em.getReference(User.class, 1L)).thenReturn(owner);
    }

    @Test
    void administrativeCreateUsesSelectedOwnerAndChecksBothPersistedGrants() {
        doAnswer(
                        call -> {
                            ((Team) call.getArgument(0)).setId(8L);
                            return null;
                        })
                .when(em)
                .persist(any(Team.class));
        var result = service.createForOwner(99, 1, new Create(3L, "Admin team", null, null));
        assertEquals(1, result.ownerUserId());
        verify(grant).setParameter("code", "CREATE_TEAM");
        verify(grant).setParameter("code", "MANAGE_TEAMS");
        verify(actor).setParameter("actor", 99L);
        verify(actor).setParameter("actor", 1L);
    }

    @Test
    void ownerPortraitComesFromOwnerProfileNotTeamLogo() {
        team.setLogoUrl("https://example.invalid/team.png");
        when(teams.findDetailed(7L)).thenReturn(Optional.of(team));
        var response = service.detail(1, 7);
        assertEquals("https://example.invalid/owner.png", response.ownerAvatarUrl());
        assertEquals("https://example.invalid/team.png", response.logoUrl());
    }

    @Test
    void administrativeCreateCannotUseRevokedGrant() {
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(
                SecurityException.class,
                () -> service.createForOwner(99, 1, new Create(3L, "Team", null, null)));
        verify(em, never()).persist(any());
    }

    @Test
    void createLocksSportThenActorAndUsesPersistedGrantAndRealOwner() {
        doAnswer(
                        call -> {
                            ((Team) call.getArgument(0)).setId(8L);
                            return null;
                        })
                .when(em)
                .persist(any(Team.class));
        var result = service.create(1, new Create(3L, "New Team", null, null));
        assertEquals(8, result.id());
        assertEquals(1, result.ownerUserId());
        assertEquals("Public owner name", result.ownerName());
        assertEquals("ACTIVE", result.status());
        verify(grant).setParameter("code", "CREATE_TEAM");
        var order = inOrder(sports, em, manager);
        order.verify(sports).findLockedById(3L);
        order.verify(em).refresh(sport, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).createNativeQuery(contains("users WHERE"));
        order.verify(em).persist(any(Team.class));
        order.verify(em).flush();
        order.verify(manager).commit(any());
        verify(em, never()).createNativeQuery(contains("team_members"));
    }

    @Test
    void missingGrantAndInactiveUserCannotCreateEvenWithoutRoleChecks() {
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(
                SecurityException.class,
                () -> service.create(1, new Create(3L, "New", null, null)));
        verify(em, never()).persist(any());
        verify(manager).rollback(any());
        when(actor.getResultList()).thenReturn(List.of());
        assertThrows(
                SecurityException.class,
                () -> service.create(1, new Create(3L, "New", null, null)));
    }

    @Test
    void updatePreservesSportOwnerStatusAndLocksInCanonicalOrder() {
        var result = service.update(1, 7, new Update("Edited", "Description", null));
        assertEquals("Edited", result.name());
        assertSame(sport, team.getSport());
        assertSame(owner, team.getOwnerUser());
        assertEquals("ACTIVE", team.getStatus());
        verifyNoInteractions(grant);
        var order = inOrder(sports, em);
        order.verify(sports).findLockedById(3L);
        order.verify(em).createNativeQuery(contains("users WHERE"));
        order.verify(em).find(Team.class, 7L, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void ownerWithoutManageGrantCanEditButUnrelatedUserNeedsPersistedAuthority() {
        when(grant.getResultList()).thenReturn(List.of());
        assertEquals(
                "Owner edit", service.update(1, 7, new Update("Owner edit", null, null)).name());
        verifyNoInteractions(grant);
        assertThrows(
                SecurityException.class,
                () -> service.update(99, 7, new Update("Hacked", null, null)));
        assertEquals("Owner edit", team.getName());
        verify(manager).rollback(any());
    }

    @Test
    void currentPersistedManageGrantAllowsAdministrativeMetadataEditWithoutOwnership() {
        assertEquals(
                "Manager edit",
                service.update(99, 7, new Update("Manager edit", null, null)).name());
        verify(grant).setParameter("code", "MANAGE_TEAMS");
        verify(actor, atLeastOnce()).setParameter("actor", 99L);
        assertSame(owner, team.getOwnerUser());
        assertSame(sport, team.getSport());
        assertEquals("ACTIVE", team.getStatus());
        when(actor.getResultList()).thenReturn(List.of());
        assertThrows(
                SecurityException.class,
                () -> service.update(99, 7, new Update("Inactive", null, null)));
        assertEquals("Manager edit", team.getName());
    }

    @Test
    void onlyCurrentPersistedAdminReceivesEffectiveManageAuthority() {
        when(grant.getResultList()).thenReturn(List.of());
        when(adminRole.getResultList()).thenReturn(List.of(4L));
        assertEquals(
                "Admin edit", service.update(99, 7, new Update("Admin edit", null, null)).name());
        verify(adminRole).setParameter("role", "ADMIN");
        verifyNoInteractions(grant);
        when(adminRole.getResultList()).thenReturn(List.of());
        var context = org.springframework.security.core.context.SecurityContextHolder.getContext();
        try {
            context.setAuthentication(
                    new org.springframework.security.authentication
                            .UsernamePasswordAuthenticationToken(
                            "forged-admin",
                            null,
                            List.of(
                                    new org.springframework.security.core.authority
                                            .SimpleGrantedAuthority("ROLE_ADMIN"))));
            assertThrows(
                    SecurityException.class,
                    () -> service.update(99, 7, new Update("Forged", null, null)));
            assertEquals("Admin edit", team.getName());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void routingDriftInactiveSportAndMissingRecordsFailWithoutSuccess() {
        team.setSport(new Sport());
        team.getSport().setId(99L);
        assertThrows(
                ConflictException.class,
                () -> service.update(1, 7, new Update("Edited", null, null)));
        sport.setStatus(SportStatus.INACTIVE);
        assertThrows(
                ConflictException.class,
                () -> service.create(1, new Create(3L, "New", null, null)));
        when(teams.findSportId(7L)).thenReturn(Optional.empty());
        assertThrows(
                ResourceNotFoundException.class,
                () -> service.update(1, 7, new Update("Edited", null, null)));
    }

    @Test
    void commitFailureCannotReturnSuccessfulDto() {
        doAnswer(
                        call -> {
                            ((Team) call.getArgument(0)).setId(8L);
                            return null;
                        })
                .when(em)
                .persist(any());
        doThrow(new TransactionSystemException("commit failure")).when(manager).commit(any());
        assertThrows(
                TransactionSystemException.class,
                () -> service.create(1, new Create(3L, "New", null, null)));
        verify(em).flush();
    }

    @Test
    void ownListIsBoundedStableAndDoesNotResolveMembersOrSensitiveUserFields() {
        when(teams.findOwned(eq(1L), any())).thenReturn(new PageImpl<>(List.of(team)));
        var page = service.mine(1, 0, 20);
        assertEquals(1, page.getContent().size());
        assertEquals(7, page.getContent().getFirst().id());
        verify(teams).findOwned(1, PageRequest.of(0, 20, Sort.by("id").ascending()));
        verifyNoInteractions(grant);
        assertThrows(IllegalArgumentException.class, () -> service.mine(1, 0, 51));
    }

    @Test
    void detailRequiresOwnershipOrExactPersistedViewGrant() {
        when(teams.findDetailed(7L)).thenReturn(Optional.of(team));
        assertEquals(7, service.detail(1, 7).id());
        verifyNoInteractions(grant);
        assertEquals(7, service.detail(2, 7).id());
        verify(grant).setParameter("code", "VIEW_TEAMS");
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> service.detail(2, 7));
    }

    @Test
    void ambientTransactionIsRejectedBeforeAnyRoutingOrWrite() {
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            assertThrows(
                    IllegalStateException.class,
                    () -> service.update(1, 7, new Update("Edited", null, null)));
            verifyNoInteractions(teams, sports);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
