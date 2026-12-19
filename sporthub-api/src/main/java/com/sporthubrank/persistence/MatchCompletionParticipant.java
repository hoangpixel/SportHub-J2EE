package com.sporthubrank.persistence;

import jakarta.persistence.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.function.Supplier;

public final class MatchCompletionParticipant {
    private final MatchTransactionIdentity.Snapshot snapshot;
    private final EntityManager target;

    public MatchCompletionParticipant(EntityManager em, JpaTransactionManager manager) {
        if (!Integer.valueOf(TransactionDefinition.ISOLATION_READ_COMMITTED)
                .equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()))
            throw new IllegalStateException("MATCH_READ_COMMITTED_REQUIRED");
        snapshot = new MatchTransactionIdentity(em, manager).capture();
        target =
                ((EntityManagerHolder)
                                TransactionSynchronizationManager.getResource(
                                        em.getEntityManagerFactory()))
                        .getEntityManager();
    }

    public <T> T run(Supplier<T> action) {
        snapshot.requireUnchanged();
        try {
            T result = action.get();
            snapshot.requireUnchanged();
            return result;
        } catch (RuntimeException | Error failure) {
            try {
                var tx = target.getTransaction();
                if (!tx.isActive()) throw new IllegalStateException("OWNER_TRANSACTION_ENDED");
                tx.setRollbackOnly();
            } catch (RuntimeException mark) {
                failure.addSuppressed(mark);
            }
            throw failure;
        }
    }
}
