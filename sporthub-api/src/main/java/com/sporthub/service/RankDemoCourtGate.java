package com.sporthub.service;

import com.sporthub.entity.*;
import jakarta.persistence.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class RankDemoCourtGate {
    public static final java.time.ZoneId ZONE = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    @PersistenceContext private EntityManager em;

    public void metadata() {
        transaction();

        em.createQuery("select s from Sport s order by s.id", Sport.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();
    }

    public void match(Match match, long court) {
        transaction();
        if (!em.contains(match) || em.getLockMode(match) != LockModeType.PESSIMISTIC_WRITE)
            throw new IllegalStateException("LOCKED_MATCH_REQUIRED");
        Sport sport = match.getTournament().getSport();
        if (!em.contains(sport) || em.getLockMode(sport) != LockModeType.PESSIMISTIC_WRITE)
            throw new IllegalStateException("OWNING_SPORT_GATE_REQUIRED");
        Court c = em.find(Court.class, court, LockModeType.PESSIMISTIC_WRITE);
        if (c == null)
            throw new com.sporthub.exception.ResourceNotFoundException("Court not found");
        em.refresh(c, LockModeType.PESSIMISTIC_WRITE);
        if (!c.getSport().getId().equals(sport.getId()))
            throw new com.sporthub.exception.ConflictException("COURT_SPORT_MISMATCH");
        em.lock(c.getVenue(), LockModeType.PESSIMISTIC_READ);
        em.refresh(c.getVenue(), LockModeType.PESSIMISTIC_READ);
    }

    private void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Integer.valueOf(
                                org.springframework.transaction.TransactionDefinition
                                        .ISOLATION_READ_COMMITTED)
                        .equals(
                                TransactionSynchronizationManager
                                        .getCurrentTransactionIsolationLevel())
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("COURT_GATE_REQUIRES_EXISTING_READ_COMMITTED_OWNER");
    }
}
