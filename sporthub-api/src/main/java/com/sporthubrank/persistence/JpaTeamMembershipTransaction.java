package com.sporthubrank.persistence;

import com.sporthub.entity.*;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import jakarta.persistence.*;
import java.util.*;
import java.util.function.Function;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

public final class JpaTeamMembershipTransaction {
    private final EntityManager em;
    private final SportRepository sports;
    private final TransactionTemplate tx;

    public JpaTeamMembershipTransaction(
            EntityManager em, PlatformTransactionManager manager, SportRepository sports) {
        this.em = Objects.requireNonNull(em);
        this.sports = Objects.requireNonNull(sports);
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public void requireCleanEntry() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Sport writer requires its own clean transaction");
        var resource = TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder holder
                && holder.getEntityManager().unwrap(Session.class).isDirty())
            throw new IllegalStateException("Membership cannot discard a dirty context");
    }

    public <T> T execute(long sportId, Function<Scope, T> work) {
        if (sportId <= 0) throw new IllegalArgumentException("Positive Sport required");
        Objects.requireNonNull(work);
        requireCleanEntry();
        try {
            return tx.execute(
                    status -> {
                        if (!status.isNewTransaction())
                            throw new IllegalStateException("New Membership transaction required");
                        Scope scope = null;
                        Throwable primary = null;
                        try {
                            em.clear();
                            var sport =
                                    sports.findLockedById(sportId)
                                            .orElseThrow(
                                                    () ->
                                                            new ResourceNotFoundException(
                                                                    "Sport not found"));
                            em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
                            scope = new Scope();
                            T result = work.apply(scope);
                            em.flush();
                            return result;
                        } catch (RuntimeException | Error failure) {
                            primary = failure;
                            throw failure;
                        } finally {
                            if (scope != null) scope.open = false;
                            try {
                                em.clear();
                            } catch (RuntimeException cleanup) {
                                if (primary != null) primary.addSuppressed(cleanup);
                                else throw cleanup;
                            }
                        }
                    });
        } catch (RuntimeException failure) {
            var kind = RankPersistenceException.classify(failure);
            if (kind != RankPersistenceException.Kind.OTHER
                    || failure instanceof org.springframework.dao.DataAccessException
                    || failure instanceof PersistenceException
                    || failure instanceof TransactionException)
                throw new RankPersistenceException(kind, failure);
            throw failure;
        }
    }

    public final class Scope {
        private final Thread thread = Thread.currentThread();
        private final Map<Long, User> users = new HashMap<>();
        private long last;
        private boolean open = true;

        private void valid() {
            if (!open || thread != Thread.currentThread())
                throw new IllegalStateException("Membership scope ended");
        }

        public void lockUser(long id) {
            valid();
            if (id <= 0 || id < last)
                throw new IllegalStateException("Users must be locked in ascending order");
            if (!users.containsKey(id)) {
                var user = em.find(User.class, id, LockModeType.PESSIMISTIC_WRITE);
                if (user == null) throw new ResourceNotFoundException("User not found");
                em.refresh(user, LockModeType.PESSIMISTIC_WRITE);
                users.put(id, user);
                last = id;
            }
        }

        public User lockedUser(long id) {
            valid();
            var user = users.get(id);
            if (user == null) throw new IllegalStateException("User not locked");
            return user;
        }
    }
}
