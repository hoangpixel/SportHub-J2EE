package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthubrank.persistence.AccountSeasonEnrollment;
import java.util.*;
import org.junit.jupiter.api.*;

class AccountSeasonEnrollmentIntegrationTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void actualAccountPreparationUsesExplicitV15HistoryCallback() throws Exception {
        var env =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("DB_AUTO_MIGRATE_V13", "true")
                        .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                        .withProperty("sporthub.batch.enabled", "true");
        var sourcesMethod =
                com.sporthub.config.DevelopmentV13Bootstrap.class.getDeclaredMethod(
                        "sources", org.springframework.core.env.Environment.class);
        sourcesMethod.setAccessible(true);
        var sources = (Map<String, byte[]>) sourcesMethod.invoke(null, env);
        var rows = new ArrayList<Object[]>();
        int index = 0;
        for (var entry : sources.entrySet())
            rows.add(
                    new Object[] {
                        ++index,
                        Integer.toString(index),
                        entry.getKey(),
                        com.sporthub.config.MembershipMigrationManifest.checksum(
                                entry.getKey(),
                                new String(
                                        entry.getValue(), java.nio.charset.StandardCharsets.UTF_8)),
                        true,
                        "SQL"
                    });
        var history =
                fixture.em.createNativeQuery(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        when(history.getResultList()).thenReturn((List) rows);
        var eleven = com.sporthub.config.RuntimeMigrationSelection.sources();
        var twelve = sources.get("V12__unranked_match_workflow.sql");
        var nine = new LinkedHashMap<>(eleven);
        nine.remove("V10__tournament_start.sql");
        nine.remove("V11__tournament_match_results.sql");
        var dispatch =
                com.sporthub.config.LocalV11WorkflowConfiguration.class.getDeclaredMethod(
                        "verifyAccountHistory",
                        org.springframework.core.env.Environment.class,
                        Map.class,
                        byte[].class,
                        List.class);
        dispatch.setAccessible(true);
        var participant =
                AccountSeasonEnrollment.verifiedForward(
                        fixture.em,
                        nine,
                        java.time.Clock.systemUTC(),
                        facts -> {
                            try {
                                dispatch.invoke(null, env, eleven, twelve, facts);
                            } catch (java.lang.reflect.InvocationTargetException e) {
                                throw (RuntimeException) e.getCause();
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(e);
                            }
                        });
        when(fixture.em.isOpen()).thenReturn(true);
        var seasons = mock(jakarta.persistence.TypedQuery.class, RETURNS_SELF);
        when(fixture.em.createQuery(
                        startsWith("select s from RankSeasonEntity"),
                        eq(com.sporthubrank.persistence.RankSeasonEntity.class)))
                .thenReturn(seasons);
        when(seasons.getResultList()).thenReturn(List.of());
        fixture.initializer.seasonEnrollment(participant);
        assertDoesNotThrow(fixture.initializer::prepare);
        rows.getLast()[3] = ((Number) rows.getLast()[3]).intValue() + 1;
        assertThrows(IllegalStateException.class, fixture.initializer::prepare);
        verify(fixture.em, never()).persist(any());
    }

    AccountRankInitializationTest fixture;

    @BeforeEach
    void setup() {
        fixture = new AccountRankInitializationTest();
        fixture.setup();
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @Test
    void optionalSeasonParticipantLocksBeforeUserAndCompletesBothSports() {
        var participant = mock(AccountSeasonEnrollment.class);
        fixture.initializer.seasonEnrollment(participant);
        when(participant.lockAccountInventory(any()))
                .thenReturn(Map.of(2L, List.of(), 4L, List.of()));
        when(participant.accountPlan(any()))
                .thenReturn(
                        new AccountSeasonEnrollment.AccountPlan(
                                java.time.Instant.EPOCH,
                                Map.of(2L, Optional.empty(), 4L, Optional.empty()),
                                List.of()));
        var scope = fixture.initializer.prepare();
        scope.initialize(fixture.user);
        var order = inOrder(participant, fixture.em);
        order.verify(participant).verifyLineage(fixture.em);
        order.verify(participant)
                .lockAccountInventory(argThat(ids -> new ArrayList<>(ids).equals(List.of(2L, 4L))));
        order.verify(fixture.em)
                .lock(fixture.user, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        verify(participant, times(2))
                .completeAt(any(), eq(true), eq(Optional.empty()), eq(java.time.Instant.EPOCH));
        assertEquals(2, fixture.stored.size());
        verify(fixture.em, never()).clear();
    }

    @Test
    void enrollmentFailureMarksTheOwningAccountTransactionRollbackOnly() {
        var participant = mock(AccountSeasonEnrollment.class);
        fixture.initializer.seasonEnrollment(participant);
        when(participant.lockAccountInventory(any()))
                .thenReturn(Map.of(2L, List.of(), 4L, List.of()));
        when(participant.accountPlan(any()))
                .thenReturn(
                        new AccountSeasonEnrollment.AccountPlan(
                                java.time.Instant.EPOCH,
                                Map.of(2L, Optional.empty(), 4L, Optional.empty()),
                                List.of()));
        doThrow(new IllegalStateException("injected enrollment failure"))
                .when(participant)
                .completeAt(any(), anyBoolean(), any(), any());
        var scope = fixture.initializer.prepare();
        assertThrows(IllegalStateException.class, () -> scope.initialize(fixture.user));
        verify(fixture.em.getTransaction()).setRollbackOnly();
        verify(fixture.em, never()).clear();
    }

    @Test
    void rejectedWorkflowLineagePreventsAnyRankOrAccountLock() {
        var participant = mock(AccountSeasonEnrollment.class);
        fixture.initializer.seasonEnrollment(participant);
        doThrow(new IllegalStateException("unverified lineage"))
                .when(participant)
                .verifyLineage(fixture.em);
        assertThrows(IllegalStateException.class, fixture.initializer::prepare);
        verify(fixture.em, never()).lock(any(), any());
        verify(fixture.em, never()).persist(any());
    }

    @Test
    void deferredSportNeverChangesTerminalInventoryAndLaterExplicitCatchupIsIdempotent() {
        var p = mock(AccountSeasonEnrollment.class);
        fixture.initializer.seasonEnrollment(p);
        when(p.lockAccountInventory(any())).thenReturn(Map.of(2L, List.of(), 4L, List.of()));
        when(p.accountPlan(any()))
                .thenReturn(
                        new AccountSeasonEnrollment.AccountPlan(
                                java.time.Instant.EPOCH,
                                Map.of(4L, Optional.empty()),
                                List.of(2L)));
        var scope = fixture.initializer.prepare();
        scope.initialize(fixture.user);
        assertEquals(List.of(2L), scope.deferredSportIds());
        assertEquals(Set.of("7:4"), fixture.stored.keySet());
        when(p.accountPlan(any()))
                .thenReturn(
                        new AccountSeasonEnrollment.AccountPlan(
                                java.time.Instant.EPOCH,
                                Map.of(2L, Optional.empty(), 4L, Optional.empty()),
                                List.of()));
        scope.initialize(fixture.user);
        scope.initialize(fixture.user);
        assertEquals(2, fixture.stored.size());
        assertTrue(scope.deferredSportIds().isEmpty());
        verify(fixture.em, times(2)).persist(any(com.sporthub.entity.UserSportRank.class));
    }
}
