package com.sporthub.service;

import com.sporthub.entity.UserSeasonRankResult;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

/** Insert-only archive boundary. Must join the lifecycle transaction; never upsert/merge. */
@Component @RequiredArgsConstructor
public class SeasonSnapshotWriter {
    private final EntityManager em;

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(UserSeasonRankResult snapshot) {
        if (snapshot.getId() != null) throw new IllegalArgumentException("Snapshot must be new");
        em.persist(snapshot);
        em.flush(); // Constraint failures must occur before any rank is reset.
    }
}
