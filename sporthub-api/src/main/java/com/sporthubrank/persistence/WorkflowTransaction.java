package com.sporthubrank.persistence;

import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.util.*;
import java.util.function.Function;
import org.hibernate.Session;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

public final class WorkflowTransaction {
    private final EntityManager em;
    private final TransactionTemplate tx;
    private final Runnable readiness;

    public WorkflowTransaction(EntityManager em, JpaTransactionManager manager) {
        this(em, manager, () -> {});
    }

    public WorkflowTransaction(
            EntityManager em, JpaTransactionManager manager, Runnable readiness) {
        this.em = Objects.requireNonNull(em);
        this.readiness = Objects.requireNonNull(readiness);
        if (manager.getEntityManagerFactory() != em.getEntityManagerFactory()
                || manager.getDataSource() == null
                || !"UTC"
                        .equals(
                                String.valueOf(
                                        em.getEntityManagerFactory()
                                                .getProperties()
                                                .get("hibernate.jdbc.time_zone"))))
            throw new IllegalStateException("EXISTING_UTC_JPA_UNIT_REQUIRED");
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public <T> T write(long sport, Function<Locked, T> action) {
        if (sport <= 0) throw new IllegalArgumentException("INVALID_SPORT_ID");
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("OWNING_WORKFLOW_TRANSACTION_REQUIRED");
        var resource = TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder h
                && h.getEntityManager().unwrap(Session.class).isDirty())
            throw new IllegalStateException("DIRTY_CONTEXT_FORBIDDEN");
        return tx.execute(
                status -> {
                    if (!status.isNewTransaction())
                        throw new IllegalStateException("OWNING_WORKFLOW_TRANSACTION_REQUIRED");
                    readiness.run();
                    var s = em.find(Sport.class, sport, LockModeType.PESSIMISTIC_WRITE);
                    if (s == null) throw new ResourceNotFoundException("Sport not found");
                    em.refresh(s, LockModeType.PESSIMISTIC_WRITE);
                    var seasons =
                            em.createQuery(
                                            "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                            RankSeasonEntity.class)
                                    .setParameter("sport", sport)
                                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                    .getResultList();
                    seasons.forEach(v -> em.refresh(v, LockModeType.PESSIMISTIC_WRITE));
                    var locked = new Locked(s, List.copyOf(seasons));
                    try {
                        T result = action.apply(locked);
                        em.flush();
                        return result;
                    } finally {
                        locked.open = false;
                    }
                });
    }

    public final class Locked {
        private final Sport sport;
        private final List<RankSeasonEntity> seasons;
        private final Map<Long, User> users = new HashMap<>();
        private final Map<Long, UserSportRank> ranks = new HashMap<>();
        private final Thread owner = Thread.currentThread();
        private boolean open = true, lowerLocksFinished;

        private Locked(Sport sport, List<RankSeasonEntity> seasons) {
            this.sport = sport;
            this.seasons = seasons;
        }

        private void require() {
            if (!open
                    || Thread.currentThread() != owner
                    || !TransactionSynchronizationManager.isActualTransactionActive())
                throw new IllegalStateException("ENDED_WORKFLOW_SCOPE");
        }

        public Sport sport() {
            require();
            return sport;
        }

        public List<RankSeasonEntity> seasons() {
            require();
            return seasons;
        }

        public void lockUsers(Collection<Long> ids) {
            require();
            if (lowerLocksFinished || !users.isEmpty())
                throw new IllegalStateException("LOCK_USERS_ONCE_BEFORE_TOURNAMENT");
            for (long id : new TreeSet<>(ids)) {
                if (id <= 0) throw new IllegalArgumentException("INVALID_USER");
                var u = em.find(User.class, id, LockModeType.PESSIMISTIC_WRITE);
                if (u == null) throw new ResourceNotFoundException("Account not found");
                em.refresh(u, LockModeType.PESSIMISTIC_WRITE);
                users.put(id, u);
                var rows =
                        em.createQuery(
                                        "select r from UserSportRank r where r.user.id=:user and r.sport.id=:sport",
                                        UserSportRank.class)
                                .setParameter("user", id)
                                .setParameter("sport", sport.getId())
                                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                .getResultList();
                if (rows.size() > 1) throw new ConflictException("DUPLICATE_RANK");
                for (var rank : rows) {
                    em.refresh(rank, LockModeType.PESSIMISTIC_WRITE);
                    ranks.put(id, rank);
                }
            }
        }

        public User user(long id) {
            require();
            var value = users.get(id);
            if (value == null) throw new IllegalStateException("USER_NOT_LOCKED");
            return value;
        }

        public Optional<UserSportRank> rank(long id) {
            user(id);
            return Optional.ofNullable(ranks.get(id));
        }

        public Tournament tournament(long id) {
            require();
            lowerLocksFinished = true;
            var t = em.find(Tournament.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (t == null) throw new ResourceNotFoundException("Tournament not found");
            em.refresh(t, LockModeType.PESSIMISTIC_WRITE);
            if (!Objects.equals(t.getSport().getId(), sport.getId()))
                throw new ConflictException("ROUTING_CHANGED");
            return t;
        }

        public Team team(long id) {
            require();
            lowerLocksFinished = true;
            var t = em.find(Team.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (t == null) throw new ResourceNotFoundException("Team not found");
            em.refresh(t, LockModeType.PESSIMISTIC_WRITE);
            if (!Objects.equals(t.getSport().getId(), sport.getId()))
                throw new ConflictException("TEAM_SPORT_MISMATCH");
            return t;
        }

        public EntityManager entityManager() {
            require();
            return em;
        }
    }
}
