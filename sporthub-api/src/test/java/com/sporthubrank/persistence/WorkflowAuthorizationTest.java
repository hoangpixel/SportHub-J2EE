package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class WorkflowAuthorizationTest {
    EntityManager em;
    Query active, grant, roles;
    WorkflowAuthorization authorization;

    @BeforeEach
    void setup() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        em = mock(EntityManager.class);
        when(em.isJoinedToTransaction()).thenReturn(true);
        active = mock(Query.class, RETURNS_SELF);
        grant = mock(Query.class, RETURNS_SELF);
        roles = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(contains("FROM users"))).thenReturn(active);
        when(em.createNativeQuery(contains("FROM permissions"))).thenReturn(grant);
        when(em.createNativeQuery(contains("FROM roles"))).thenReturn(roles);
        when(active.getResultList()).thenReturn(List.of(7L));
        when(grant.getResultList()).thenReturn(List.of(3L));
        authorization = new WorkflowAuthorization(em);
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void creatorWithPersistedGrantCanReview() {
        assertDoesNotThrow(() -> authorization.review(7, 7));
        verify(grant).setParameter("code", "MANAGE_TOURNAMENTS");
        verifyNoInteractions(roles);
    }

    @Test
    void crossOrganizerAdminNeedsActualGrant() {
        when(roles.getResultList()).thenReturn(List.of(1L));
        assertDoesNotThrow(() -> authorization.review(7, 9));
        verify(grant).getResultList();
        verify(roles).getResultList();
    }

    @Test
    void adminRoleWithoutGrantRejected() {
        when(grant.getResultList()).thenReturn(List.of());
        when(roles.getResultList()).thenReturn(List.of(1L));
        assertThrows(SecurityException.class, () -> authorization.review(7, 9));
        verifyNoInteractions(roles);
    }

    @Test
    void ordinaryActorCannotReviewAnotherOrganizer() {
        assertThrows(SecurityException.class, () -> authorization.review(7, 9));
    }

    @Test
    void inactiveAccountAndRevokedCreatorCannotReview() {
        when(active.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> authorization.review(7, 7));
        when(active.getResultList()).thenReturn(List.of(7L));
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> authorization.review(7, 7));
    }
}
