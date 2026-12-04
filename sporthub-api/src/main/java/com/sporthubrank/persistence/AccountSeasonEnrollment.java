package com.sporthubrank.persistence;

import com.sporthub.config.SeasonRegistrationCandidate;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class AccountSeasonEnrollment {
    private final EntityManager em;
    private final Map<String, byte[]> sources;
    private final Clock clock;
    private final com.sporthub.config.TournamentStartSchemaVerifier.Ready extension;

    public AccountSeasonEnrollment(EntityManager em, Map<String, byte[]> sources, Clock clock) {
        this(em, sources, clock, null);
    }

    public AccountSeasonEnrollment(
            EntityManager em,
            Map<String, byte[]> sources,
            Clock clock,
            com.sporthub.config.TournamentStartSchemaVerifier.Ready extension) {
        this.extension = extension;
        this.em = Objects.requireNonNull(em);
        var copy = new TreeMap<String, byte[]>();
        sources.forEach((k, v) -> copy.put(k, v.clone()));
        SeasonRegistrationCandidate.inventory(copy);
        this.sources = Collections.unmodifiableMap(copy);
        this.clock = Objects.requireNonNull(clock);
    }

    private java.util.function.Consumer<List<SeasonRegistrationCandidate.Applied>> forwardHistory;

    public static AccountSeasonEnrollment verifiedForward(
            EntityManager em,
            Map<String, byte[]> nine,
            Clock clock,
            java.util.function.Consumer<List<SeasonRegistrationCandidate.Applied>> history) {
        var participant = new AccountSeasonEnrollment(em, nine, clock);
        participant.forwardHistory = Objects.requireNonNull(history);
        return participant;
    }

    public void verifyLineage(EntityManager candidate) {
        requireOwningContext(candidate);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        for (Object value :
                em.createNativeQuery(
                                "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                        .getResultList()) {
            if (!(value instanceof Object[] row) || row.length != 6)
                throw new IllegalStateException("INVALID_WORKFLOW_HISTORY");
            boolean success =
                    Boolean.TRUE.equals(row[4]) || row[4] instanceof Number n && n.intValue() == 1;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            ((Number) row[0]).intValue(),
                            (String) row[1],
                            (String) row[2],
                            ((Number) row[3]).intValue(),
                            success,
                            (String) row[5]));
        }
        if (forwardHistory != null) forwardHistory.accept(List.copyOf(facts));
        else if (extension != null) extension.verifyHistory(em, facts);
        else if (SeasonRegistrationCandidate.history(sources, facts) != 9)
            throw new IllegalStateException("COMPLETE_WORKFLOW_LINEAGE_REQUIRED");
        em.getMetamodel().entity(RankSeasonEntity.class);
        em.getMetamodel().entity(UserSeasonEnrollmentEntity.class);
    }

    private void requireOwningContext(EntityManager candidate) {
        if (candidate == null
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw identityFailure();
        var factory = em.getEntityManagerFactory();
        if (factory == null || candidate.getEntityManagerFactory() != factory)
            throw identityFailure();
        Object resource = TransactionSynchronizationManager.getResource(factory);
        if (!(resource instanceof org.springframework.orm.jpa.EntityManagerHolder holder))
            throw identityFailure();
        EntityManager bound = target(holder.getEntityManager());
        var nativeFactory =
                factory instanceof org.springframework.orm.jpa.EntityManagerFactoryInfo info
                        ? info.getNativeEntityManagerFactory()
                        : factory;
        if (bound.getEntityManagerFactory() != factory
                && bound.getEntityManagerFactory() != nativeFactory) throw identityFailure();
        if (target(em) != bound
                || target(candidate) != bound
                || !bound.isOpen()
                || !bound.isJoinedToTransaction()) throw identityFailure();
    }

    private static EntityManager target(EntityManager value) {
        return value instanceof org.springframework.orm.jpa.EntityManagerProxy proxy
                ? proxy.getTargetEntityManager()
                : value;
    }

    private static IllegalStateException identityFailure() {
        return new IllegalStateException("SAME_ACCOUNT_TRANSACTION_REQUIRED");
    }

    public Map<Long, Optional<Season>> lockSeasons(Collection<Long> orderedSports) {
        requireOwningContext(em);
        var result = new LinkedHashMap<Long, Optional<Season>>();
        long previous = 0;
        for (long sport : orderedSports) {
            if (sport <= previous) throw new IllegalStateException("ASCENDING_SPORTS_REQUIRED");
            previous = sport;
            var rows =
                    em.createQuery(
                                    "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                    RankSeasonEntity.class)
                            .setParameter("sport", sport)
                            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                            .getResultList();
            rows.forEach(s -> em.refresh(s, LockModeType.PESSIMISTIC_WRITE));
            result.put(
                    sport,
                    RankCreationPolicy.seasonBarrier(
                            sport, rows.stream().map(RankSeasonEntity::snapshot).toList()));
        }
        return Collections.unmodifiableMap(result);
    }

    public Map<Long, List<Season>> lockAccountInventory(Collection<Long> orderedSports) {
        requireOwningContext(em);
        var result = new LinkedHashMap<Long, List<Season>>();
        long previous = 0;
        for (long sport : orderedSports) {
            if (sport <= previous) throw new IllegalStateException("ASCENDING_SPORTS_REQUIRED");
            previous = sport;
            var rows =
                    em.createQuery(
                                    "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                    RankSeasonEntity.class)
                            .setParameter("sport", sport)
                            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                            .getResultList();
            rows.forEach(s -> em.refresh(s, LockModeType.PESSIMISTIC_WRITE));
            result.put(sport, rows.stream().map(RankSeasonEntity::snapshot).toList());
        }
        return Collections.unmodifiableMap(result);
    }

    public record AccountPlan(
            Instant occurred, Map<Long, Optional<Season>> admitted, List<Long> deferred) {}

    public AccountPlan accountPlan(Map<Long, List<Season>> locked) {
        requireOwningContext(em);
        Instant occurred = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var admitted = new LinkedHashMap<Long, Optional<Season>>();
        var deferred = new ArrayList<Long>();
        locked.forEach(
                (sport, seasons) -> {
                    if (RankCreationPolicy.admitsAccountRank(sport, seasons, occurred))
                        admitted.put(sport, RankCreationPolicy.seasonBarrier(sport, seasons));
                    else deferred.add(sport);
                });
        return new AccountPlan(
                occurred, Collections.unmodifiableMap(admitted), List.copyOf(deferred));
    }

    public void complete(Rank rank, boolean created, Optional<Season> active) {
        completeAt(
                rank,
                created,
                active,
                clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    public void completeAt(Rank rank, boolean created, Optional<Season> active, Instant occurred) {
        requireOwningContext(em);
        if (active.isEmpty()) return;
        Season season = active.get();
        var rows =
                em.createQuery(
                                "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                UserSeasonEnrollmentEntity.class)
                        .setParameter("season", season.id())
                        .setParameter("user", rank.userId())
                        .getResultList();
        if (!created) {
            if (rows.size() != 1)
                throw new com.sporthub.exception.ConflictException(
                        "EXISTING_RANK_ENROLLMENT_REQUIRED");
            RankCreationPolicy.requireMatchingEnrollment(season, rank, rows.getFirst().snapshot());
            return;
        }
        if (!rows.isEmpty())
            throw new com.sporthub.exception.ConflictException("NEW_RANK_ENROLLMENT_CONFLICT");
        var baseline = RankCreationPolicy.newRankEnrollment(season, rank, occurred);
        em.persist(UserSeasonEnrollmentEntity.from(baseline));
        em.flush();
    }
}
