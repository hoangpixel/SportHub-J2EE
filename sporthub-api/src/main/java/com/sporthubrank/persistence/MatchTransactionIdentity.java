package com.sporthubrank.persistence;

import jakarta.persistence.*;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

final class MatchTransactionIdentity {
    private final EntityManager em;
    private final EntityManagerFactory factory;
    private final JpaTransactionManager manager;
    private final DataSource datasource;

    MatchTransactionIdentity(EntityManager em, JpaTransactionManager manager) {
        this.em = em;
        this.manager = manager;
        this.factory = em.getEntityManagerFactory();
        this.datasource = manager.getDataSource();
        if (factory == null
                || datasource == null
                || manager.getEntityManagerFactory() != factory
                || !"UTC"
                        .equals(
                                String.valueOf(
                                        factory.getProperties().get("hibernate.jdbc.time_zone"))))
            throw new IllegalStateException("MATCH_EXISTING_UTC_UNIT_REQUIRED");
    }

    boolean configured(
            EntityManager candidate,
            org.springframework.transaction.PlatformTransactionManager candidateManager) {
        return candidate == em && candidateManager == manager;
    }

    Snapshot capture() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new IllegalStateException("MATCH_OWNING_WRITABLE_TRANSACTION_REQUIRED");
        Object resource = TransactionSynchronizationManager.getResource(factory),
                connection = TransactionSynchronizationManager.getResource(datasource);
        EntityManager target =
                em instanceof EntityManagerProxy proxy ? proxy.getTargetEntityManager() : em;
        EntityManagerFactory nativeFactory =
                factory instanceof EntityManagerFactoryInfo info
                        ? info.getNativeEntityManagerFactory()
                        : factory;
        if (!(resource instanceof EntityManagerHolder holder)
                || holder.getEntityManager() != target
                || !holder.isSynchronizedWithTransaction()
                || !(connection instanceof ConnectionHolder jdbc)
                || jdbc.getConnectionHandle() == null
                || !target.isOpen()
                || !target.isJoinedToTransaction()
                || (target.getEntityManagerFactory() != factory
                        && target.getEntityManagerFactory() != nativeFactory))
            throw new IllegalStateException("MATCH_TRANSACTION_RESOURCE_MISMATCH");
        return new Snapshot(target, holder, jdbc);
    }

    boolean owns() {
        try {
            capture();
            return true;
        } catch (IllegalStateException unavailable) {
            return false;
        }
    }

    final class Snapshot {
        private final EntityManager target;
        private final EntityManagerHolder entityResource;
        private final ConnectionHolder connectionResource;
        private final org.springframework.jdbc.datasource.ConnectionHandle connectionHandle;

        private Snapshot(
                EntityManager target,
                EntityManagerHolder entityResource,
                ConnectionHolder connectionResource) {
            this.target = target;
            this.entityResource = entityResource;
            this.connectionResource = connectionResource;
            this.connectionHandle = connectionResource.getConnectionHandle();
        }

        void requireUnchanged() {
            var current = capture();
            if (current.target != target
                    || current.entityResource != entityResource
                    || current.connectionResource != connectionResource
                    || current.connectionHandle != connectionHandle)
                throw new IllegalStateException("MATCH_TRANSACTION_RESOURCE_CHANGED");
        }
    }
}
