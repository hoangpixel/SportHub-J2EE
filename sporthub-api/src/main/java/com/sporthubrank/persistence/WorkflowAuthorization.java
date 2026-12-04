package com.sporthubrank.persistence;

import com.sporthub.constant.Permissions;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class WorkflowAuthorization {
    private final EntityManager em;

    public WorkflowAuthorization(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    public void review(long actor, long creator) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("OWNING_TRANSACTION_REQUIRED");
        boolean active =
                actor > 0
                        && !em.createNativeQuery(
                                        "SELECT id FROM users WHERE id=:actor AND BINARY status='ACTIVE' FOR SHARE")
                                .setParameter("actor", actor)
                                .getResultList()
                                .isEmpty();
        boolean granted =
                active
                        && !em.createNativeQuery(
                                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:code FOR SHARE")
                                .setParameter("actor", actor)
                                .setParameter("code", Permissions.MANAGE_TOURNAMENTS)
                                .getResultList()
                                .isEmpty();
        boolean admin =
                granted
                        && actor != creator
                        && !em.createNativeQuery(
                                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=:actor AND BINARY r.name='ADMIN' FOR SHARE")
                                .setParameter("actor", actor)
                                .getResultList()
                                .isEmpty();
        if (!allowed(active, granted, actor, creator, admin))
            throw new SecurityException("PERSISTED_REVIEW_PERMISSION_AND_SCOPE_REQUIRED");
    }

    public static boolean allowed(
            boolean active, boolean grant, long actor, long creator, boolean persistedAdmin) {
        return actor > 0 && creator > 0 && active && grant && (actor == creator || persistedAdmin);
    }
}
