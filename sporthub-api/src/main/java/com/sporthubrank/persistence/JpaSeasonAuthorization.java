package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import com.sporthub.constant.Roles;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class JpaSeasonAuthorization implements SeasonAuthorizationPort {
    private final EntityManager em;

    public JpaSeasonAuthorization(EntityManager em) {
        this.em = em;
    }

    @Override
    public boolean hasCurrentGrant(SeasonLifecycleStore.Context context, long actor, Grant grant) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Owning transaction required");
        java.util.Objects.requireNonNull(grant);
        if (actor <= 0) return false;
        if (em.createNativeQuery(
                        "SELECT id FROM users WHERE id=:actor AND status='ACTIVE' FOR SHARE")
                .setParameter("actor", actor)
                .getResultList()
                .isEmpty()) return false;
        if (!em.createNativeQuery(
                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id "
                                + "WHERE ur.user_id=:actor AND BINARY r.name=:role FOR SHARE")
                .setParameter("actor", actor)
                .setParameter("role", Roles.ADMIN)
                .getResultList()
                .isEmpty()) return true;
        return !em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id "
                                + "JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:grant FOR SHARE")
                .setParameter("actor", actor)
                .setParameter("grant", grant.name())
                .getResultList()
                .isEmpty();
    }
}
