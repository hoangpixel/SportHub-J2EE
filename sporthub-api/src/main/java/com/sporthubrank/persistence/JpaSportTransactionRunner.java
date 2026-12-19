package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.entity.*;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.*;
import jakarta.persistence.*;
import java.util.*;
import java.util.function.Function;
import org.hibernate.Session;
import org.springframework.dao.DataAccessException;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

public final class JpaSportTransactionRunner {
    private final EntityManager em;
    private final SportRepository sports;
    private final RankSeasonJpaRepository seasons;
    private final UserRepository users;
    private final UserSportRankRepository ranks;
    private final TransactionTemplate transaction;
    private final MatchTransactionIdentity matchIdentity;

    public JpaSportTransactionRunner(
            EntityManager em,
            PlatformTransactionManager manager,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks) {
        this(em, manager, sports, seasons, users, ranks, false);
    }

    public static JpaSportTransactionRunner forWorkflowMatches(
            EntityManager em,
            org.springframework.orm.jpa.JpaTransactionManager manager,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks) {
        return new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks, true);
    }

    private JpaSportTransactionRunner(
            EntityManager em,
            PlatformTransactionManager manager,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks,
            boolean workflow) {
        this.matchIdentity =
                workflow
                        ? new MatchTransactionIdentity(
                                em, (org.springframework.orm.jpa.JpaTransactionManager) manager)
                        : null;
        this.em = em;
        this.sports = sports;
        this.seasons = seasons;
        this.users = users;
        this.ranks = ranks;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    public <T> T execute(long sportId, Long requestedSeasonId, Function<Scope, T> work) {
        if (sportId <= 0 || requestedSeasonId != null && requestedSeasonId <= 0)
            throw new IllegalArgumentException("Positive Sport/Season IDs required");
        Objects.requireNonNull(work);
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Sport writer requires its own clean transaction");
        Object resource =
                TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder holder
                && holder.getEntityManager().unwrap(Session.class).isDirty())
            throw new IllegalStateException(
                    "Sport writer cannot discard a dirty persistence context");
        try {
            return transaction.execute(
                    status -> {
                        if (!status.isNewTransaction())
                            throw new IllegalStateException("A new transaction is required");
                        Scope scope = null;
                        Throwable primary = null;
                        try {
                            if (matchIdentity == null) em.clear();
                            var owned = matchIdentity == null ? null : matchIdentity.capture();
                            Sport sport =
                                    sports.findLockedById(sportId)
                                            .orElseThrow(
                                                    () ->
                                                            new ResourceNotFoundException(
                                                                    "Sport not found"));
                            em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
                            var states = List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING);
                            var locked =
                                    requestedSeasonId == null
                                            ? seasons.lockLive(sportId, states)
                                            : seasons.lockRequestedAndLive(
                                                    sportId, requestedSeasonId, states);
                            for (var season : locked) {
                                em.refresh(season, LockModeType.PESSIMISTIC_WRITE);
                                if (season.getSportId() != sportId)
                                    throw new IllegalStateException("Locked Season Sport changed");
                            }
                            if (requestedSeasonId != null
                                    && locked.stream()
                                            .noneMatch(s -> requestedSeasonId.equals(s.getId())))
                                throw new ResourceNotFoundException("Season not found for Sport");
                            scope = new Scope(sport, seasons.findBySportIdOrderByIdAsc(sportId));
                            T result = work.apply(scope);
                            if (owned != null) owned.requireUnchanged();
                            em.flush();
                            if (owned != null) owned.requireUnchanged();
                            return result;
                        } catch (RuntimeException | Error failure) {
                            primary = failure;
                            throw failure;
                        } finally {
                            if (scope != null) scope.open = false;
                            try {
                                if (matchIdentity == null) em.clear();
                            } catch (RuntimeException cleanup) {
                                if (primary != null) primary.addSuppressed(cleanup);
                                else throw cleanup;
                            }
                        }
                    });
        } catch (RuntimeException failure) {
            throw translated(failure);
        }
    }

    boolean configuredMatchUnit(EntityManager candidate, PlatformTransactionManager manager) {
        return matchIdentity != null && matchIdentity.configured(candidate, manager);
    }

    boolean ownsMatchTransaction() {
        return matchIdentity != null && matchIdentity.owns();
    }

    static RuntimeException translated(RuntimeException failure) {
        var kind = RankPersistenceException.classify(failure);
        if (kind != RankPersistenceException.Kind.OTHER
                || failure instanceof DataAccessException
                || failure instanceof PersistenceException
                || failure instanceof TransactionException)
            return new RankPersistenceException(kind, failure);
        return failure;
    }

    public final class Scope {
        private final Sport sport;
        private final List<RankSeasonEntity> history;
        private final Thread owner = Thread.currentThread();
        private final Map<Long, User> lockedUsers = new HashMap<>();
        private long lastUser;
        private boolean open = true;

        private Scope(Sport sport, List<RankSeasonEntity> history) {
            this.sport = sport;
            this.history = List.copyOf(history);
        }

        private void requireOpen() {
            if (!open || Thread.currentThread() != owner)
                throw new IllegalStateException("Sport transaction scope ended");
        }

        public Sport sport() {
            requireOpen();
            return sport;
        }

        public List<RankSeasonEntity> seasons() {
            requireOpen();
            return history;
        }

        public User lockUser(long userId) {
            requireOpen();
            if (userId <= 0) throw new IllegalArgumentException("Positive user ID required");

            if (userId < lastUser)
                throw new IllegalStateException("User/Rank locks must be ascending");
            if (!lockedUsers.containsKey(userId)) {
                User user =
                        users.findLockedById(userId)
                                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
                em.refresh(user, LockModeType.PESSIMISTIC_WRITE);
                lockedUsers.put(userId, user);
                lastUser = userId;
            }
            return lockedUsers.get(userId);
        }

        public Optional<UserSportRank> lockRank(long userId) {
            lockUser(userId);
            return lockRankOfLockedUser(userId);
        }

        Optional<UserSportRank> lockRankOfLockedUser(long userId) {
            lockedUser(userId);
            var rank = ranks.findLockedByUserAndSport(userId, sport.getId());
            rank.ifPresent(value -> em.refresh(value, LockModeType.PESSIMISTIC_WRITE));
            return rank;
        }

        public User lockedUser(long userId) {
            requireOpen();
            var user = lockedUsers.get(userId);
            if (user == null)
                throw new IllegalStateException("User must be locked before insertion");
            return user;
        }
    }
}
