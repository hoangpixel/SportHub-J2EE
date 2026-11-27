package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Exact persisted grant, ACTIVE user; no Permissions.ALL or role-name fallback. Unwired. */
public final class JpaSeasonAuthorization implements SeasonAuthorizationPort {
    private final EntityManager em;
    public JpaSeasonAuthorization(EntityManager em) { this.em = em; }
    @Override public boolean hasCurrentGrant(SeasonLifecycleStore.Context context, long actor, Grant grant) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Owning transaction required");
        if (actor <= 0) return false;
        if (em.createNativeQuery("SELECT id FROM users WHERE id=:actor AND status='ACTIVE' FOR SHARE")
                .setParameter("actor", actor).getResultList().isEmpty()) return false;
        return !em.createNativeQuery("SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id "
            + "JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:grant FOR SHARE")
            .setParameter("actor", actor).setParameter("grant", grant.name()).getResultList().isEmpty();
    }
}
