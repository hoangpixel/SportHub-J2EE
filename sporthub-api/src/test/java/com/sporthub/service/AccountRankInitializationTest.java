package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import jakarta.persistence.*;
import jakarta.persistence.metamodel.Metamodel;
import java.time.LocalDateTime;
import java.util.*;
import org.hibernate.Session;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.*;

class AccountRankInitializationTest {
    EntityManager em;
    EntityManagerFactory emf;
    Session session;
    Metamodel model;
    Query tables;
    TypedQuery<Sport> sports;
    TypedQuery<UserSportRank> ranks;
    AccountRankInitialization initializer;
    User user;
    long selectedUser, selectedSport, nextId = 10;
    final Map<String, UserSportRank> stored = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        session = mock(Session.class);
        model = mock(Metamodel.class);
        when(em.getTransaction()).thenReturn(mock(EntityTransaction.class));
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.unwrap(Session.class)).thenReturn(session);
        when(em.getMetamodel()).thenReturn(model);
        when(model.getEntities()).thenReturn(Set.of());
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.bindResource(emf, new EntityManagerHolder(em));
        var history = mock(Query.class);
        when(em.createNativeQuery(startsWith("SELECT installed_rank"))).thenReturn(history);
        var source =
                com.sporthub.config.RuntimeMigrationManifest.all(
                        new org.springframework.core.env.AbstractEnvironment() {});
        var applied = new ArrayList<Object[]>();
        int version = 0;
        for (var entry : source.entrySet()) {
            version++;
            applied.add(
                    new Object[] {
                        version,
                        "" + version,
                        entry.getKey(),
                        com.sporthub.config.MembershipMigrationManifest.checksum(
                                entry.getKey(), entry.getValue()),
                        true,
                        "SQL"
                    });
        }
        when(history.getResultList()).thenReturn((List) applied);
        tables = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(startsWith("SELECT TABLE_NAME"))).thenReturn(tables);
        when(tables.getResultList()).thenReturn(List.of());
        sports = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(startsWith("select s from Sport"), eq(Sport.class))).thenReturn(sports);
        when(sports.getResultList())
                .thenReturn(List.of(sport(2, true), sport(3, false), sport(4, true)));
        ranks = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(startsWith("select r from UserSportRank"), eq(UserSportRank.class)))
                .thenReturn(ranks);
        when(ranks.setParameter(eq("user"), any()))
                .thenAnswer(
                        call -> {
                            selectedUser = ((Number) call.getArgument(1)).longValue();
                            return ranks;
                        });
        when(ranks.setParameter(eq("sport"), any()))
                .thenAnswer(
                        call -> {
                            selectedSport = ((Number) call.getArgument(1)).longValue();
                            return ranks;
                        });
        when(ranks.getResultList())
                .thenAnswer(
                        call -> {
                            var r = stored.get(selectedUser + ":" + selectedSport);
                            return r == null ? List.of() : List.of(r);
                        });
        user = new User();
        user.setId(7L);
        when(em.contains(user)).thenReturn(true);
        when(em.getReference(User.class, 7L)).thenReturn(user);
        doAnswer(
                        call -> {
                            UserSportRank r = call.getArgument(0);
                            r.setId(nextId++);
                            stored.put(r.getUser().getId() + ":" + r.getSport().getId(), r);
                            return null;
                        })
                .when(em)
                .persist(any(UserSportRank.class));
        initializer = new AccountRankInitialization(em);
    }

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    static Sport sport(long id, boolean active) {
        var s = new Sport();
        s.setId(id);
        s.setStatus(active ? SportStatus.ACTIVE : SportStatus.INACTIVE);
        return s;
    }

    @Test
    void allActiveSportsOrderedDefaultsAndNoSeasonQueries() {
        var scope = initializer.prepare();
        scope.initialize(user);
        assertEquals(List.of(2L, 4L), scope.lockedActiveSportIds());
        assertEquals(2, stored.size());
        assertFalse(stored.containsKey("7:3"));
        for (var r : stored.values()) {
            assertEquals(0, r.getRatingPoints());
            assertEquals("IRON", r.getRankTier());
            assertEquals(0, r.getRankedMatches());
            assertEquals(0, r.getWins());
            assertEquals(0, r.getLosses());
            assertEquals(0, r.getDraws());
            assertSame(user, r.getUser());
        }
        verify(sports).setParameter("status", SportStatus.ACTIVE);
        verify(sports).setLockMode(LockModeType.PESSIMISTIC_WRITE);
        var order = inOrder(em);
        order.verify(em, times(3)).refresh(any(Sport.class), eq(LockModeType.PESSIMISTIC_WRITE));
        order.verify(em).lock(user, LockModeType.PESSIMISTIC_WRITE);
        verify(em, never()).clear();
        verify(em, never()).createQuery(contains("RankSeasonEntity"), any());
    }

    @Test
    void zeroActiveSportsIsEmptyNotInventedRank() {
        when(sports.getResultList()).thenReturn(List.of());
        initializer.prepare().initialize(user);
        assertTrue(stored.isEmpty());
        verify(em, never()).persist(any());
    }

    @Test
    void repeatedInitializationPreservesActualEntityAndEveryField() {
        var existing = new UserSportRank();
        existing.setId(19L);
        existing.setUser(user);
        existing.setSport(sport(2, true));
        existing.setRatingPoints(-351);
        existing.setRankTier("IRON");
        existing.setRankedMatches(10);
        existing.setWins(2);
        existing.setLosses(7);
        existing.setDraws(1);
        var created = LocalDateTime.of(2025, 1, 2, 3, 4);
        var updated = created.plusDays(1);
        existing.setCreatedAt(created);
        existing.setUpdatedAt(updated);
        stored.put("7:2", existing);
        var scope = initializer.prepare();
        scope.initialize(user);
        scope.initialize(user);
        assertSame(existing, stored.get("7:2"));
        assertEquals(19L, existing.getId());
        assertEquals(-351, existing.getRatingPoints());
        assertEquals("IRON", existing.getRankTier());
        assertEquals(10, existing.getRankedMatches());
        assertEquals(2, existing.getWins());
        assertEquals(7, existing.getLosses());
        assertEquals(1, existing.getDraws());
        assertEquals(created, existing.getCreatedAt());
        assertEquals(updated, existing.getUpdatedAt());
        verify(em, times(1)).persist(any(UserSportRank.class));
        verify(em, never()).merge(any());
        verify(em, never()).clear();
    }

    @Test
    void unavailableOrMappedSeasonSchemaBlocksRatherThanFakeHistory() {
        when(tables.getResultList()).thenReturn(List.of("rank_seasons"));
        assertThrows(IllegalStateException.class, initializer::prepare);
        verifyNoInteractions(sports);
        verify(em, never()).persist(any());
    }

    @Test
    void unknownOrDriftedHistoryIsNotBaseOnlyCapability() {
        var history =
                em.createNativeQuery(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        var valid = new ArrayList<Object[]>();
        for (Object value : history.getResultList()) valid.add(((Object[]) value).clone());
        valid.getLast()[3] = ((Number) valid.getLast()[3]).intValue() + 1;
        when(history.getResultList()).thenReturn(valid);
        assertThrows(IllegalStateException.class, initializer::prepare);
        when(history.getResultList()).thenReturn(List.of());
        assertThrows(IllegalStateException.class, initializer::prepare);
        when(history.getResultList())
                .thenReturn(
                        Collections.singletonList(
                                new Object[] {1, "1", "unexpected.sql", 123, true, "SQL"}));
        assertThrows(IllegalStateException.class, initializer::prepare);
        verifyNoInteractions(sports);
    }

    @Test
    void transactionAndPreparationGuardsRemainStrict() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThrows(IllegalStateException.class, initializer::prepare);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(session.isDirty()).thenReturn(true);
        assertThrows(IllegalStateException.class, initializer::prepare);
        verify(em, never()).clear();
    }

    @Test
    void scopeCannotEscapeOwningTransactionOrChangeThread() throws Exception {
        var scope = initializer.prepare();
        var rejected = new java.util.concurrent.atomic.AtomicBoolean();
        var thread =
                new Thread(
                        () -> {
                            try {
                                scope.initialize(user);
                            } catch (IllegalStateException expected) {
                                rejected.set(true);
                            }
                        });
        thread.start();
        thread.join(5000);
        assertFalse(thread.isAlive());
        assertTrue(rejected.get());
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        assertThrows(IllegalStateException.class, () -> scope.initialize(user));
    }

    @Test
    void partialFailurePropagatesToOwnerWithoutSuccessOrRetry() {
        var scope = initializer.prepare();
        doThrow(new IllegalStateException("injected flush")).when(em).flush();
        assertThrows(IllegalStateException.class, () -> scope.initialize(user));
        verify(em, times(1)).persist(any());
        verify(em.getTransaction()).setRollbackOnly();
    }
}
