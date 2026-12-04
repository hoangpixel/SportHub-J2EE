package com.sporthub.service;

import jakarta.persistence.*;
import org.springframework.orm.jpa.*;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

final class CompetitionReadSnapshot {
    static void require(EntityManager em, JpaTransactionManager manager) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Integer.valueOf(TransactionDefinition.ISOLATION_REPEATABLE_READ)
                        .equals(
                                TransactionSynchronizationManager
                                        .getCurrentTransactionIsolationLevel())
                || manager.getEntityManagerFactory() != em.getEntityManagerFactory()
                || manager.getDataSource() == null)
            throw new IllegalStateException("COMPETITION_READ_SNAPSHOT_REQUIRED");
        var target = em instanceof EntityManagerProxy proxy ? proxy.getTargetEntityManager() : em;
        if (!(TransactionSynchronizationManager.getResource(em.getEntityManagerFactory())
                        instanceof EntityManagerHolder h)
                || h.getEntityManager() != target
                || !target.isOpen()
                || !target.isJoinedToTransaction()
                || !(TransactionSynchronizationManager.getResource(manager.getDataSource())
                        instanceof ConnectionHolder jdbc)
                || jdbc.getConnectionHandle() == null)
            throw new IllegalStateException("COMPETITION_READ_UNIT_MISMATCH");
    }
}
