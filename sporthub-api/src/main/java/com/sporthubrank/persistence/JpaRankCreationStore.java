package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import com.sporthub.domain.ranking.RankCreationStore;
import com.sporthub.entity.Sport;
import com.sporthub.entity.UserSportRank;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.UserSportRankRepository;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;

public final class JpaRankCreationStore implements RankCreationStore {
    private final EntityManager em;
    private final UserSportRankRepository ranks;
    private final UserSeasonEnrollmentJpaRepository enrollments;
    private final JpaSportTransactionRunner runner;

    public JpaRankCreationStore(
            EntityManager em,
            PlatformTransactionManager manager,
            SportRepository sports,
            UserRepository users,
            UserSportRankRepository ranks,
            RankSeasonJpaRepository seasons,
            UserSeasonEnrollmentJpaRepository enrollments) {
        this.em = em;
        this.ranks = ranks;
        this.enrollments = enrollments;
        runner = new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks);
    }

    @Override
    public Optional<Rank> findRank(long userId, long sportId) {
        requireIdentity(userId, sportId);
        try {
            return ranks.findByUser_IdAndSport_Id(userId, sportId)
                    .map(JpaRankCreationStore::snapshot);
        } catch (RuntimeException failure) {
            throw JpaSportTransactionRunner.translated(failure);
        }
    }

    @Override
    public <T> T inSportTransaction(long sportId, Function<LockedSport, T> work) {
        return runner.execute(sportId, null, scope -> work.apply(new Context(scope)));
    }

    Context context(JpaSportTransactionRunner.Scope scope) {
        return new Context(scope);
    }

    static Rank snapshot(UserSportRank rank) {
        return new Rank(
                rank.getId(),
                rank.getUser().getId(),
                rank.getSport().getId(),
                rank.getRatingPoints(),
                rank.getRankTier(),
                rank.getRankedMatches(),
                rank.getWins(),
                rank.getLosses(),
                rank.getDraws());
    }

    final class Context implements LockedSport {
        private final JpaSportTransactionRunner.Scope scope;
        private final Sport sport;
        private final List<Season> history;
        private final Map<Long, Optional<UserSportRank>> readRanks = new HashMap<>();
        private final Map<Long, Rank> insertedRanks = new HashMap<>();

        Context(JpaSportTransactionRunner.Scope scope) {
            this.scope = scope;
            this.sport = scope.sport();
            this.history = scope.seasons().stream().map(RankSeasonEntity::snapshot).toList();
        }

        private void requireOpen() {
            scope.sport();
        }

        @Override
        public List<Season> seasons() {
            requireOpen();
            return history;
        }

        @Override
        public Optional<Rank> findRank(long userId) {
            requireOpen();
            requireIdentity(userId, sport.getId());
            var rank = scope.lockRank(userId);
            readRanks.put(userId, rank);
            return rank.map(JpaRankCreationStore::snapshot);
        }

        Optional<Rank> findRankOfLockedUser(long userId) {
            var rank = scope.lockRankOfLockedUser(userId);
            readRanks.put(userId, rank);
            return rank.map(JpaRankCreationStore::snapshot);
        }

        @Override
        public Optional<Enrollment> findEnrollment(long seasonId, long userId) {
            requireOpen();
            return enrollments
                    .findBySeasonIdAndUserId(seasonId, userId)
                    .map(UserSeasonEnrollmentEntity::snapshot);
        }

        @Override
        public Rank insertRank(Rank candidate) {
            requireOpen();
            if (!initialRank(candidate.userId(), sport.getId()).equals(candidate)
                    || !readRanks.containsKey(candidate.userId())
                    || readRanks.get(candidate.userId()).isPresent()
                    || insertedRanks.containsKey(candidate.userId())) {
                throw new IllegalStateException(
                        "Insert requires a fresh, absent, locked initial rank");
            }
            var rank = new UserSportRank();
            rank.setUser(scope.lockedUser(candidate.userId()));
            rank.setSport(sport);
            rank.setRatingPoints(0);
            rank.setRankTier("IRON");
            rank.setRankedMatches(0);
            rank.setWins(0);
            rank.setLosses(0);
            rank.setDraws(0);
            var saved = ranks.saveAndFlush(rank);
            if (saved == null
                    || saved.getId() == null
                    || !isPersistedInitialRank(
                            snapshot(saved), candidate.userId(), sport.getId())) {
                throw new IllegalStateException(
                        "Insert did not return an actual persisted initial Rank ID");
            }
            Rank result = snapshot(saved);
            insertedRanks.put(candidate.userId(), result);
            return result;
        }

        @Override
        public void insertEnrollment(Enrollment value) {
            requireOpen();
            Rank inserted = insertedRanks.get(value.userId());
            if (inserted == null)
                throw new IllegalStateException(
                        "No bootstrap: enrollment requires this transaction's new Rank");
            Season active =
                    seasonBarrier(sport.getId(), history)
                            .orElseThrow(
                                    () -> new IllegalStateException("No ACTIVE Season to enroll"));
            if (!newRankEnrollment(active, inserted, value.enrolledAt()).equals(value)) {
                throw new IllegalArgumentException(
                        "Enrollment differs from the approved NEW_RANK baseline");
            }
            var saved = enrollments.saveAndFlush(UserSeasonEnrollmentEntity.from(value));
            if (saved == null
                    || saved.getId() == null
                    || saved.getId() <= 0
                    || !value.equals(saved.snapshot())) {
                throw new IllegalStateException("Insert did not return the persisted enrollment");
            }
        }
    }
}
