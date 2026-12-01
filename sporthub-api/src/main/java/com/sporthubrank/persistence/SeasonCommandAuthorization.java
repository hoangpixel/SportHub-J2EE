package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import jakarta.persistence.EntityManager;
import java.util.Objects;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

/** HTTP precheck only: reuses the persisted grant queries, with no Season/Rank inventory or locks.
 * Its short transaction ends before routing/the owning writer starts. Writer grant rechecks remain
 * authoritative for revocation races. No client role-name/JWT fallback and no unconditional Spring bean.
 */
public final class SeasonCommandAuthorization {
    private final JpaSeasonAuthorization grants;
    private final TransactionTemplate transaction;
    public SeasonCommandAuthorization(EntityManager em,PlatformTransactionManager manager) {
        grants=new JpaSeasonAuthorization(Objects.requireNonNull(em));
        transaction=new TransactionTemplate(Objects.requireNonNull(manager));
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }
    public void require(long actor,Grant grant) {
        Objects.requireNonNull(grant);
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Season HTTP authorization requires its own short transaction");
        try {
            transaction.execute(status->{
                if(!status.isNewTransaction()) throw new IllegalStateException("New authorization transaction required");
                // The existing adapter uses only actor/grant; no lifecycle Context is needed.
                if(!grants.hasCurrentGrant(null,actor,grant)) throw new SecurityException("Current persisted Season grant required");
                return null;
            });
        } catch(RuntimeException failure) { throw JpaSportTransactionRunner.translated(failure); }
    }
}
