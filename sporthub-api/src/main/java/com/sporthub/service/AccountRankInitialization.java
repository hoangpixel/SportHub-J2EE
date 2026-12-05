package com.sporthub.service;

import com.sporthub.domain.ranking.RankCreationCore;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.domain.ranking.RankInitializationParticipant;
import com.sporthub.entity.Sport;
import com.sporthub.entity.User;
import com.sporthub.entity.UserSportRank;
import com.sporthub.enums.SportStatus;
import jakarta.persistence.*;
import java.util.*;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AccountRankInitialization {
    @PersistenceContext private EntityManager em;
    private com.sporthubrank.persistence.AccountSeasonEnrollment seasonEnrollment;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void seasonEnrollment(com.sporthubrank.persistence.AccountSeasonEnrollment participant) {
        this.seasonEnrollment = participant;
    }

    public AccountRankInitialization() {}

    public static boolean eligibleForCatchUp(com.sporthub.enums.UserStatus status, List<String> roles) {
        return status == com.sporthub.enums.UserStatus.ACTIVE
                && !roles.isEmpty() && roles.stream().allMatch("USER"::equals);
    }

    public AccountRankInitialization(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    public Prepared prepare() {
        EntityManagerHolder holder = transaction();
        if (em.unwrap(Session.class).isDirty())
            throw new IllegalStateException("Prepare Rank initialization before account mutations");
        if (seasonEnrollment != null) seasonEnrollment.verifyLineage(em);
        else {
            requireBaseLineage();
            boolean seasonMapping =
                    em.getMetamodel().getEntities().stream()
                            .anyMatch(
                                    t ->
                                            Set.of("RankSeasonEntity", "UserSeasonEnrollmentEntity")
                                                    .contains(t.getJavaType().getSimpleName()));
            var seasonTables =
                    em.createNativeQuery(
                                    "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() "
                                            + "AND LOWER(TABLE_NAME) IN ('rank_seasons','user_season_enrollments')")
                            .getResultList();
            if (seasonMapping || !seasonTables.isEmpty())
                throw new IllegalStateException(
                        "Account Rank initialization requires approved Season-aware integration for this schema");
        }
        var locked =
                em.createQuery(
                                "select s from Sport s where s.status=:status order by s.id",
                                Sport.class)
                        .setParameter("status", SportStatus.ACTIVE)
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .getResultList();
        var sports = new LinkedHashMap<Long, Sport>();
        long last = 0;
        for (Sport sport : locked) {
            em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
            if (sport.getStatus() != SportStatus.ACTIVE) continue;
            if (sport.getId() == null || sport.getId() <= last)
                throw new IllegalStateException("Invalid ACTIVE Sport inventory");
            sports.put(sport.getId(), sport);
            last = sport.getId();
        }
        var activeSeasons =
                seasonEnrollment == null
                        ? Map.<Long, List<RankCreationPolicy.Season>>of()
                        : seasonEnrollment.lockAccountInventory(sports.keySet());
        var prepared = new Prepared(holder, sports, activeSeasons);
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        prepared.open = false;
                    }
                });
        return prepared;
    }

    private void requireBaseLineage() {
        var sources =
                com.sporthub.config.RuntimeMigrationManifest.all(
                        new org.springframework.core.env.AbstractEnvironment() {});
        if (sources.size() != 7)
            throw new IllegalStateException("Current base Rank lineage requires review");
        var applied =
                em.createNativeQuery(
                                "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                        .getResultList();
        if (applied.size() < 4 || applied.size() > 7)
            throw new IllegalStateException("Unverified account Rank migration history");
        var scripts = new ArrayList<>(sources.entrySet());
        for (int i = 0; i < applied.size(); i++) {
            if (!(applied.get(i) instanceof Object[] row) || row.length != 6)
                throw new IllegalStateException("Unverified account Rank history row");
            var source = scripts.get(i);
            boolean success =
                    Boolean.TRUE.equals(row[4]) || row[4] instanceof Number n && n.intValue() == 1;
            if (!(row[0] instanceof Number position)
                    || position.intValue() != i + 1
                    || !Integer.toString(i + 1).equals(row[1])
                    || !source.getKey().equals(row[2])
                    || !(row[3] instanceof Number checksum)
                    || checksum.intValue()
                            != com.sporthub.config.MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue())
                    || !success
                    || !"SQL".equals(row[5]))
                throw new IllegalStateException("Account Rank lineage/checksum mismatch");
        }
    }

    private EntityManagerHolder transaction() {
        Object resource =
                TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || !(resource instanceof EntityManagerHolder holder)
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("Account-owned JPA transaction required");
        return holder;
    }

    public final class Prepared implements RankInitializationParticipant {
        private final EntityManagerHolder holder;
        private final Map<Long, Sport> sports;
        private final Map<Long, List<RankCreationPolicy.Season>> activeSeasons;
        private Set<Long> admittedSports = Set.of();
        private List<Long> deferred = List.of();

        public List<Long> deferredSportIds() {
            requireAccountTransaction();
            return deferred;
        }

        private final Thread owner = Thread.currentThread();
        private boolean open = true;
        private long lastUser;

        private Prepared(
                EntityManagerHolder holder,
                Map<Long, Sport> sports,
                Map<Long, List<RankCreationPolicy.Season>> activeSeasons) {
            this.activeSeasons = activeSeasons;
            this.holder = holder;
            this.sports = Collections.unmodifiableMap(new LinkedHashMap<>(sports));
        }

        public void initialize(User user) {
            requireAccountTransaction();
            try {
                if (user == null
                        || user.getId() == null
                        || user.getId() <= 0
                        || !em.contains(user)
                        || user.getId() < lastUser)
                    throw new IllegalStateException(
                            "Managed accounts in ascending ID order required");
                em.lock(user, LockModeType.PESSIMISTIC_WRITE);
                lastUser = user.getId();
                var plan =
                        seasonEnrollment == null
                                ? null
                                : seasonEnrollment.accountPlan(activeSeasons);
                admittedSports =
                        new LinkedHashSet<>(
                                sports.keySet().stream()
                                        .filter(
                                                id ->
                                                        plan == null
                                                                || plan.admitted().containsKey(id))
                                        .toList());
                deferred = plan == null ? List.of() : plan.deferred();
                var results = RankCreationCore.initializeAccount(user.getId(), this);
                if (seasonEnrollment != null)
                    for (var result : results) {
                        var season = plan.admitted().get(result.rank().sportId());
                        if (season == null)
                            throw new IllegalStateException("UNLOCKED_SEASON_INVENTORY");
                        seasonEnrollment.completeAt(
                                result.rank(), result.createdByRequest(), season, plan.occurred());
                    }
                em.flush();
            } catch (RuntimeException | Error failure) {
                try {
                    holder.getEntityManager().getTransaction().setRollbackOnly();
                } catch (RuntimeException marking) {
                    failure.addSuppressed(marking);
                }
                throw failure;
            }
        }

        @Override
        public void requireAccountTransaction() {
            if (!open || owner != Thread.currentThread() || transaction() != holder)
                throw new IllegalStateException("Rank initialization transaction scope ended");
        }

        @Override
        public List<Long> lockedActiveSportIds() {
            requireAccountTransaction();
            return List.copyOf(admittedSports);
        }

        @Override
        public Optional<RankCreationPolicy.Rank> findRank(long userId, long sportId) {
            requireAccountTransaction();
            if (lastUser != userId || !admittedSports.contains(sportId))
                throw new IllegalStateException("Unowned initialization scope");
            var rows =
                    em.createQuery(
                                    "select r from UserSportRank r where r.user.id=:user and r.sport.id=:sport",
                                    UserSportRank.class)
                            .setParameter("user", userId)
                            .setParameter("sport", sportId)
                            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                            .getResultList();
            if (rows.size() > 1) throw new IllegalStateException("Duplicate User/Sport Rank");
            return rows.stream().findFirst().map(AccountRankInitialization::snapshot);
        }

        @Override
        public RankCreationPolicy.Rank insertInitialRank(RankCreationPolicy.Rank initial) {
            requireAccountTransaction();
            if (initial.userId() != lastUser
                    || !admittedSports.contains(initial.sportId())
                    || !initial.equals(RankCreationPolicy.initialRank(lastUser, initial.sportId())))
                throw new IllegalStateException("Initial Rank outside locked scope");
            var rank = new UserSportRank();
            rank.setUser(em.getReference(User.class, lastUser));
            rank.setSport(sports.get(initial.sportId()));
            rank.setRatingPoints(initial.ratingPoints());
            rank.setRankTier(initial.rankTier());
            rank.setRankedMatches(initial.rankedMatches());
            rank.setWins(initial.wins());
            rank.setLosses(initial.losses());
            rank.setDraws(initial.draws());
            em.persist(rank);
            em.flush();
            if (rank.getId() == null || rank.getId() <= 0)
                throw new IllegalStateException("Persisted Rank ID required");
            return snapshot(rank);
        }
    }

    private static RankCreationPolicy.Rank snapshot(UserSportRank r) {
        return new RankCreationPolicy.Rank(
                r.getId(),
                r.getUser().getId(),
                r.getSport().getId(),
                r.getRatingPoints(),
                r.getRankTier(),
                r.getRankedMatches(),
                r.getWins(),
                r.getLosses(),
                r.getDraws());
    }
}
