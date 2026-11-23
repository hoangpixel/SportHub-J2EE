package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import com.sporthub.domain.ranking.RankCreationStore;
import com.sporthub.entity.Sport;
import com.sporthub.entity.User;
import com.sporthub.entity.UserSportRank;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.UserSportRankRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.hibernate.Session;
import org.springframework.dao.DataAccessException;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Unwired adapter: no @Service/@Configuration or production API reference.
 * All supplied repositories, EntityManager and JpaTransactionManager must use the same opted-in unit.
 * J7 reuses the lock contract; this adapter does not create/activate/reset Seasons.
 */
public final class JpaRankCreationStore implements RankCreationStore {
    private final EntityManager em;
    private final SportRepository sports;
    private final UserRepository users;
    private final UserSportRankRepository ranks;
    private final RankSeasonJpaRepository seasons;
    private final UserSeasonEnrollmentJpaRepository enrollments;
    private final TransactionTemplate transaction;

    public JpaRankCreationStore(EntityManager em, PlatformTransactionManager manager, SportRepository sports,
                               UserRepository users, UserSportRankRepository ranks,
                               RankSeasonJpaRepository seasons, UserSeasonEnrollmentJpaRepository enrollments) {
        this.em = em; this.sports = sports; this.users = users; this.ranks = ranks;
        this.seasons = seasons; this.enrollments = enrollments;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Override public Optional<Rank> findRank(long userId, long sportId) {
        requireIdentity(userId, sportId);
        try { return ranks.findByUser_IdAndSport_Id(userId, sportId).map(JpaRankCreationStore::snapshot); }
        catch (RuntimeException failure) { throw translated(failure); }
    }

    @Override public <T> T inSportTransaction(long sportId, Function<LockedSport, T> work) {
        if (sportId <= 0) throw new IllegalArgumentException("Positive sport ID required");
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Rank creation requires its own clean transaction");
        }
        Object resource = TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder holder && holder.getEntityManager().unwrap(Session.class).isDirty()) {
            throw new IllegalStateException("Rank creation cannot discard a dirty persistence context");
        }
        try {
            // TransactionTemplate commits AFTER this callback returns and before execute returns to the core.
            return transaction.execute(status -> {
                if (!status.isNewTransaction()) throw new IllegalStateException("A new transaction is required");
                em.clear();
                Context context = null;
                Throwable primary = null;
                try {
                    Sport sport = sports.findLockedById(sportId)
                        .orElseThrow(() -> new ResourceNotFoundException("Sport not found"));
                    em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
                    for (var live : seasons.lockLive(sportId, List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING))) {
                        em.refresh(live, LockModeType.PESSIMISTIC_WRITE);
                    }
                    // Read all history, not just ACTIVE: a missing table must propagate as failure.
                    var history = seasons.findBySportIdOrderByIdAsc(sportId).stream()
                        .map(RankSeasonEntity::snapshot).toList();
                    context = new Context(sport, history);
                    T result = work.apply(context);
                    em.flush();
                    return result;
                } catch (RuntimeException | Error failure) {
                    primary = failure;
                    throw failure;
                } finally {
                    if (context != null) context.open = false;
                    try { em.clear(); }
                    catch (RuntimeException cleanup) {
                        if (primary != null) primary.addSuppressed(cleanup); else throw cleanup;
                    }
                }
            });
        } catch (RuntimeException failure) {
            throw translated(failure);
        }
    }

    private static RuntimeException translated(RuntimeException failure) {
        var kind = RankPersistenceException.classify(failure);
        if (kind != RankPersistenceException.Kind.OTHER || failure instanceof DataAccessException
            || failure instanceof PersistenceException || failure instanceof TransactionException) {
            return new RankPersistenceException(kind, failure);
        }
        return failure;
    }

    private static Rank snapshot(UserSportRank rank) {
        return new Rank(rank.getId(), rank.getUser().getId(), rank.getSport().getId(), rank.getRatingPoints(),
            rank.getRankTier(), rank.getRankedMatches(), rank.getWins(), rank.getLosses(), rank.getDraws());
    }

    private final class Context implements LockedSport {
        private final Sport sport;
        private final List<Season> history;
        private final Thread owner = Thread.currentThread();
        private final Map<Long, User> lockedUsers = new HashMap<>();
        private final Map<Long, Optional<UserSportRank>> readRanks = new HashMap<>();
        private final Map<Long, Rank> insertedRanks = new HashMap<>();
        private long lastUser;
        private boolean open = true;
        Context(Sport sport, List<Season> history) { this.sport = sport; this.history = List.copyOf(history); }
        private void requireOpen() {
            if (!open || Thread.currentThread() != owner) throw new IllegalStateException("Sport transaction scope ended");
        }
        @Override public List<Season> seasons() { requireOpen(); return history; }
        @Override public Optional<Rank> findRank(long userId) {
            requireOpen(); requireIdentity(userId, sport.getId());
            if (!lockedUsers.containsKey(userId)) {
                if (userId < lastUser) throw new IllegalStateException("User/Rank locks must be ascending");
                User user = users.findLockedById(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
                em.refresh(user, LockModeType.PESSIMISTIC_WRITE);
                lockedUsers.put(userId, user); lastUser = userId;
            }
            var rank = ranks.findLockedByUserAndSport(userId, sport.getId());
            rank.ifPresent(value -> em.refresh(value, LockModeType.PESSIMISTIC_WRITE));
            readRanks.put(userId, rank);
            return rank.map(JpaRankCreationStore::snapshot);
        }
        @Override public Optional<Enrollment> findEnrollment(long seasonId, long userId) {
            requireOpen();
            return enrollments.findBySeasonIdAndUserId(seasonId, userId).map(UserSeasonEnrollmentEntity::snapshot);
        }
        @Override public Rank insertRank(Rank candidate) {
            requireOpen();
            if (!initialRank(candidate.userId(), sport.getId()).equals(candidate)
                || !readRanks.containsKey(candidate.userId()) || readRanks.get(candidate.userId()).isPresent()
                || insertedRanks.containsKey(candidate.userId())) {
                throw new IllegalStateException("Insert requires a fresh, absent, locked initial rank");
            }
            var rank = new UserSportRank(); rank.setUser(lockedUsers.get(candidate.userId())); rank.setSport(sport);
            rank.setRatingPoints(0); rank.setRankTier("IRON"); rank.setRankedMatches(0);
            rank.setWins(0); rank.setLosses(0); rank.setDraws(0);
            var saved = ranks.saveAndFlush(rank);
            if (saved == null || saved.getId() == null || !isPersistedInitialRank(snapshot(saved), candidate.userId(), sport.getId())) {
                throw new IllegalStateException("Insert did not return an actual persisted initial Rank ID");
            }
            Rank result = snapshot(saved); insertedRanks.put(candidate.userId(), result); return result;
        }
        @Override public void insertEnrollment(Enrollment value) {
            requireOpen();
            Rank inserted = insertedRanks.get(value.userId());
            if (inserted == null) throw new IllegalStateException("No bootstrap: enrollment requires this transaction's new Rank");
            Season active = seasonBarrier(sport.getId(), history)
                .orElseThrow(() -> new IllegalStateException("No ACTIVE Season to enroll"));
            if (!newRankEnrollment(active, inserted, value.enrolledAt()).equals(value)) {
                throw new IllegalArgumentException("Enrollment differs from the approved NEW_RANK baseline");
            }
            var saved = enrollments.saveAndFlush(UserSeasonEnrollmentEntity.from(value));
            if (saved == null || saved.getId() == null || saved.getId() <= 0 || !value.equals(saved.snapshot())) {
                throw new IllegalStateException("Insert did not return the persisted enrollment");
            }
        }
    }
}
