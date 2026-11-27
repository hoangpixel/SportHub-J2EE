package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/** Explicit opt-in, same persistence unit as the runner. No bean, fallback or nested transaction.
 * Native provenance columns deliberately avoid adding draft columns to the legacy Match mapping.
 */
public final class JpaMatchSeasonCoordinator {
    public static final String POLICY = "RANK_SEASON_MATCH_V1";
    private final JpaSportTransactionRunner runner;
    private final EntityManager em;
    private final Clock clock;
    private com.sporthub.service.MatchLifecycleService installedWriter;

    public JpaMatchSeasonCoordinator(JpaSportTransactionRunner runner, EntityManager em, Clock clock) {
        this.runner = Objects.requireNonNull(runner); this.em = Objects.requireNonNull(em); this.clock = Objects.requireNonNull(clock);
    }
    public synchronized void bindWriter(com.sporthub.service.MatchLifecycleService writer) {
        if (installedWriter != null && installedWriter != writer) throw new IllegalStateException("Coordinator already bound");
        installedWriter = Objects.requireNonNull(writer);
    }
    synchronized boolean covers(EntityManager candidate) {
        return candidate == em && installedWriter != null && installedWriter.usesSeasonCoordinator(this, em);
    }

    record Provenance(long sport, boolean ranked, Long season, Long sequence, Integer version, String policy, LocalDateTime startedAt) {}
    private Provenance read(long id) {
        var rows = em.createNativeQuery("SELECT t.sport_id,t.is_ranked,m.rank_season_id,m.result_sequence,m.start_version,m.policy_id,"
            + "DATE_FORMAT(m.actual_start_at,'%Y-%m-%d %H:%i:%s.%f') "
            + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE m.id=:id")
            .setParameter("id", id).getResultList();
        if (rows.size() != 1) throw new ResourceNotFoundException("Match not found");
        Object[] r = (Object[]) rows.getFirst();
        boolean ranked = r[1] instanceof Boolean b ? b : ((Number) r[1]).intValue() != 0;
        return new Provenance(((Number) r[0]).longValue(), ranked, number(r[2]), number(r[3]),
            r[4] == null ? null : ((Number) r[4]).intValue(), (String) r[5],
            r[6] == null ? null : LocalDateTime.parse(((String) r[6]).replace(' ', 'T')));
    }
    private static Long number(Object value) { return value == null ? null : ((Number) value).longValue(); }
    public boolean isSeasonBound(long id) { return read(id).season() != null; }

    public <T> T execute(long id, Collection<Long> actualPlayers, boolean completion,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        Provenance preliminary = read(id); // Routing only; reread after canonical locks.
        return runner.execute(preliminary.sport(), completion ? preliminary.season() : null, scope -> {
            Provenance current = read(id);
            if (!current.equals(preliminary)) throw new ConflictException("Match routing changed; retry required");
            // One UTC microsecond timestamp, captured after locks, for validation, writes and DTO.
            Instant occurred = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            RankSeasonEntity season = null;
            if (current.ranked()) {
                if (completion && current.season() != null)
                    season = scope.seasons().stream().filter(s -> s.getId().equals(current.season())).findFirst().orElseThrow();
                else if (!completion) {
                    var active = scope.seasons().stream().filter(s -> s.getStatus() == SeasonStatus.ACTIVE).toList();
                    if (active.size() > 1) throw new ConflictException("Multiple ACTIVE Seasons");
                    season = active.isEmpty() ? null : active.getFirst();
                }
                if (season == null && !scope.seasons().isEmpty() && (!completion || scope.seasons().stream()
                        .anyMatch(s -> s.getStatus() == SeasonStatus.ACTIVE || s.getStatus() == SeasonStatus.CLOSING)))
                    throw new ConflictException("No ACTIVE Season for ranked Match");
            }
            if (season != null) {
                requireActive(season, occurred, completion);
                Number audit = (Number) em.createNativeQuery("SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=:season "
                    + "AND sport_id=:sport AND previous_status='UPCOMING' AND new_status='ACTIVE' AND previous_version=:previous "
                    + "AND new_version=:version AND occurred_at=:proof")
                    .setParameter("season", season.getId()).setParameter("sport", current.sport())
                    .setParameter("previous", season.getVersion() - 1).setParameter("version", season.getVersion())
                    .setParameter("proof", java.sql.Timestamp.from(season.getEnrollmentActivatedAt())).getSingleResult();
                if (audit.longValue() != 1) throw new ConflictException("Genuine activation audit required");
            }
            if (completion && season != null && (!POLICY.equals(current.policy()) || current.sequence() != null
                    || current.version() == null || current.version() != season.getVersion()))
                throw new ConflictException("Invalid or stale Match provenance");
            if (completion && season != null && (current.startedAt() == null
                    || current.startedAt().toInstant(ZoneOffset.UTC).isBefore(season.getEnrollmentActivatedAt())
                    || !current.startedAt().toInstant(ZoneOffset.UTC).isBefore(season.getEndAt())
                    || current.startedAt().toInstant(ZoneOffset.UTC).isAfter(occurred)))
                throw new ConflictException("Invalid persisted Match start timestamp");
            if ((!completion || season == null) && (current.season() != null || current.sequence() != null
                    || current.version() != null || current.policy() != null))
                throw new ConflictException("Unexpected existing Match provenance");
            var ranks = new LinkedHashMap<Long, UserSportRank>();
            if (completion && current.ranked()) for (long user : new TreeSet<>(actualPlayers)) {
                var rank = scope.lockRank(user).orElse(null);
                if (season != null) {
                    if (rank == null) throw new ConflictException("Explicit enrolled Rank required");
                    var enrolled = em.createQuery("select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                        UserSeasonEnrollmentEntity.class).setParameter("season", season.getId()).setParameter("user", user).getResultList();
                    if (enrolled.size() != 1) throw new ConflictException("Missing or invalid enrollment; no repair");
                    com.sporthub.domain.ranking.RankCreationPolicy.requireMatchingEnrollment(season.snapshot(),
                        new com.sporthub.domain.ranking.RankCreationPolicy.Rank(rank.getId(), user, current.sport(), rank.getRatingPoints(),
                            rank.getRankTier(), rank.getRankedMatches(), rank.getWins(), rank.getLosses(), rank.getDraws()), enrolled.getFirst().snapshot());
                } else if (rank == null) {
                    rank = new UserSportRank(); rank.setUser(scope.lockedUser(user)); rank.setSport(scope.sport()); em.persist(rank);
                }
                ranks.put(user, rank);
            }
            Match match = em.find(Match.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (match == null) throw new ResourceNotFoundException("Match not found");
            em.refresh(match, LockModeType.PESSIMISTIC_WRITE);
            if (!read(id).equals(current) || match.getTournament().getSport().getId() != current.sport()
                    || Boolean.TRUE.equals(match.getTournament().getRanked()) != current.ranked())
                throw new ConflictException("Match changed after routing");
            Supplier<T> result = Objects.requireNonNull(action.apply(ranks, occurred));
            // Synchronize managed timestamps before flush; native Timestamp binding below preserves
            // UTC DATETIME(6) despite legacy LocalDateTime JDBC/JVM timezone conversion.
            LocalDateTime utc = LocalDateTime.ofInstant(occurred, ZoneOffset.UTC);
            if (season != null) {
                if (!completion) match.setActualStartAt(utc);
                else {
                    if (!"COMPLETED".equals(match.getStatus()) || match.getResultEnteredAt() == null || match.getRatingProcessedAt() == null)
                        throw new ConflictException("Incomplete ranked result");
                    // The existing service refreshes Match again while acquiring its lock.
                    // Normalize after that refresh, using the raw persisted UTC start value.
                    match.setActualStartAt(current.startedAt());
                    match.setActualEndAt(utc); match.setResultEnteredAt(utc); match.setRatingProcessedAt(utc);
                }
            }
            em.flush();
            if (season != null) {
                if (!completion) {
                    requireActive(season, occurred, false);
                    if (!"IN_PROGRESS".equals(match.getStatus())) throw new ConflictException("START did not persist IN_PROGRESS");
                    int changed = em.createNativeQuery("UPDATE matches SET rank_season_id=:season,start_version=:version,policy_id=:policy,actual_start_at=:occurred WHERE id=:id")
                        .setParameter("season", season.getId()).setParameter("version", season.getVersion())
                        .setParameter("policy", POLICY).setParameter("id", id)
                        .setParameter("occurred", java.sql.Timestamp.from(occurred)).executeUpdate();
                    if (changed != 1) throw new ConflictException("Match provenance write did not affect one row");
                } else {
                    if (!"COMPLETED".equals(match.getStatus()) || match.getResultEnteredAt() == null || match.getRatingProcessedAt() == null)
                        throw new ConflictException("Incomplete ranked result");
                    long sequence = season.recordMatchResult(current.version());
                    int changed = em.createNativeQuery("UPDATE matches SET result_sequence=:sequence,actual_start_at=:started,actual_end_at=:occurred,"
                        + "result_recorded_at=:occurred,rating_processed_at=:occurred WHERE id=:id")
                        .setParameter("sequence", sequence).setParameter("id", id)
                        .setParameter("started", java.sql.Timestamp.from(current.startedAt().toInstant(ZoneOffset.UTC)))
                        .setParameter("occurred", java.sql.Timestamp.from(occurred)).executeUpdate();
                    if (changed != 1) throw new ConflictException("Match sequence write did not affect one row");
                }
            }
            return result.get(); // Construct immutable DTO after all persistence steps, still before owning commit.
        });
    }
    static void requireActive(RankSeasonEntity season, Instant now, boolean completion) {
        if (season.getStatus() != SeasonStatus.ACTIVE || season.getEnrollmentActivatedAt() == null
                || season.getVersion() <= 1 || season.getEnrollmentActivatedAt().getNano() % 1000 != 0
                || season.getEnrollmentActivatedAt().isBefore(season.getStartAt())
                || !season.getEnrollmentActivatedAt().isBefore(season.getEndAt())
                || now.isBefore(season.getEnrollmentActivatedAt()) || (!completion && !now.isBefore(season.getEndAt())))
            throw new ConflictException("Match requires genuine ACTIVE Season within start interval");
    }
}
