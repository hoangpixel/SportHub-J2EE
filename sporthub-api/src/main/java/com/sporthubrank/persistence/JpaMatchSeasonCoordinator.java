package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Supplier;

public final class JpaMatchSeasonCoordinator {
    public static final String POLICY = "RANK_SEASON_MATCH_V1";
    public static final String UNRANKED_POLICY = "UNRANKED_SEASON_MATCH_V1";
    private com.sporthub.config.TournamentUnrankedSchemaVerifier.Ready unrankedSchema;

    public JpaMatchSeasonCoordinator(
            JpaSportTransactionRunner runner,
            EntityManager em,
            Clock clock,
            WorkflowRosterReader rosters,
            com.sporthub.config.TournamentUnrankedSchemaVerifier.Ready readiness) {
        this(runner, em, clock, rosters);
        this.unrankedSchema = Objects.requireNonNull(readiness);
    }

    private void requireUnranked() {
        if (unrankedSchema == null || installedWriter == null)
            throw new ConflictException("V12_VERIFIED_UNRANKED_SCHEMA_REQUIRED");
        unrankedSchema.require(
                em,
                (org.springframework.orm.jpa.JpaTransactionManager)
                        installedWriter.seasonTransactionManager());
    }

    public static String policy(boolean ranked) {
        return ranked ? POLICY : UNRANKED_POLICY;
    }

    private final JpaSportTransactionRunner runner;
    private final EntityManager em;
    private final Clock clock;
    private final WorkflowRosterReader workflowRosters;
    private com.sporthub.service.MatchLifecycleService installedWriter;
    private boolean evidenceOnly;

    public static JpaMatchSeasonCoordinator forSeasonEvidenceOnly(
            JpaSportTransactionRunner runner,
            EntityManager em,
            Clock clock,
            WorkflowRosterReader rosters) {
        var coordinator = new JpaMatchSeasonCoordinator(runner, em, clock, rosters);
        coordinator.evidenceOnly = true;
        return coordinator;
    }

    public JpaMatchSeasonCoordinator(
            JpaSportTransactionRunner runner, EntityManager em, Clock clock) {
        this(runner, em, clock, null);
    }

    public JpaMatchSeasonCoordinator(
            JpaSportTransactionRunner runner,
            EntityManager em,
            Clock clock,
            WorkflowRosterReader workflowRosters) {
        this.workflowRosters = workflowRosters;
        this.runner = Objects.requireNonNull(runner);
        this.em = Objects.requireNonNull(em);
        this.clock = Objects.requireNonNull(clock);
    }

    public synchronized void bindWriter(com.sporthub.service.MatchLifecycleService writer) {
        if (installedWriter != null && installedWriter != writer)
            throw new IllegalStateException("Coordinator already bound");
        if (workflowRosters != null
                && !runner.configuredMatchUnit(em, writer.seasonTransactionManager()))
            throw new IllegalStateException("MATCH_WRITER_MANAGER_OR_UNIT_MISMATCH");
        installedWriter = Objects.requireNonNull(writer);
    }

    synchronized boolean covers(EntityManager candidate) {
        return candidate == em
                && installedWriter != null
                && installedWriter.usesSeasonCoordinator(this, em)
                && (workflowRosters == null
                        || runner.configuredMatchUnit(
                                em, installedWriter.seasonTransactionManager()));
    }

    record Provenance(
            long sport,
            boolean ranked,
            Long season,
            Long sequence,
            Integer version,
            String policy,
            LocalDateTime startedAt) {}

    private Provenance read(long id) {
        var rows =
                em.createNativeQuery(
                                "SELECT t.sport_id,t.is_ranked,m.rank_season_id,m.result_sequence,m.start_version,m.policy_id,"
                                        + "DATE_FORMAT(m.actual_start_at,'%Y-%m-%d %H:%i:%s.%f') "
                                        + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE m.id=:id")
                        .setParameter("id", id)
                        .getResultList();
        if (rows.size() != 1) throw new ResourceNotFoundException("Match not found");
        Object[] r = (Object[]) rows.getFirst();
        boolean ranked = r[1] instanceof Boolean b ? b : ((Number) r[1]).intValue() != 0;
        return new Provenance(
                ((Number) r[0]).longValue(),
                ranked,
                number(r[2]),
                number(r[3]),
                r[4] == null ? null : ((Number) r[4]).intValue(),
                (String) r[5],
                r[6] == null ? null : LocalDateTime.parse(((String) r[6]).replace(' ', 'T')));
    }

    private static Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    public boolean isSeasonBound(long id) {
        return read(id).season() != null;
    }

    public <T> T execute(
            long id,
            Collection<Long> actualPlayers,
            boolean completion,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        return executeInternal(id, actualPlayers, completion, null, action);
    }

    public <T> T executeAuthorizedCompletion(
            long id,
            Collection<Long> actualPlayers,
            long actor,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        if (actor <= 0 || workflowRosters == null || !covers(em))
            throw new IllegalStateException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        return executeInternal(id, actualPlayers, true, actor, action);
    }

    public <T> T executeAuthorizedResult(
            long id,
            Collection<Long> players,
            long actor,
            java.util.function.Function<Runnable, Optional<T>> reconcile,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        if (actor <= 0 || workflowRosters == null || !covers(em))
            throw new IllegalStateException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        return executeInternal(id, players, true, actor, action, Objects.requireNonNull(reconcile));
    }

    public <T> T executeAuthorizedLifecycle(
            long id,
            long actor,
            boolean schedule,
            java.util.function.Function<Runnable, Optional<T>> reconcile,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        if (actor <= 0 || workflowRosters == null || !covers(em))
            throw new IllegalStateException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        return executeInternal(
                id, List.of(), false, actor, action, Objects.requireNonNull(reconcile), schedule);
    }

    public <T> T executeAuthorizedAttestation(
            long id,
            long actor,
            java.util.function.Function<Runnable, Optional<T>> reconcile,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        if (actor <= 0 || workflowRosters == null || !covers(em))
            throw new IllegalStateException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");

        return executeInternal(
                id, List.of(), true, actor, action, Objects.requireNonNull(reconcile), true);
    }

    public void requireCompletionContext() {
        if (evidenceOnly)
            throw new ConflictException("LOCAL_SEASON_REGISTRATION_ONLY_MATCH_WRITES_DISABLED");
        if (!covers(em) || !ownsWorkflowTransaction())
            throw new IllegalStateException("ACTUAL_MATCH_TRANSACTION_REQUIRED");
    }

    public WorkflowActualPlayerEvidence actualPlayerEvidence() {
        requireCompletionContext();
        return new WorkflowActualPlayerEvidence(
                em,
                workflowRosters,
                new MatchCompletionParticipant(
                        em,
                        (org.springframework.orm.jpa.JpaTransactionManager)
                                installedWriter.seasonTransactionManager()));
    }

    private <T> T executeInternal(
            long id,
            Collection<Long> actualPlayers,
            boolean completion,
            Long actor,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action) {
        return executeInternal(id, actualPlayers, completion, actor, action, null);
    }

    private <T> T executeInternal(
            long id,
            Collection<Long> actualPlayers,
            boolean completion,
            Long actor,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action,
            java.util.function.Function<Runnable, Optional<T>> reconcile) {
        return executeInternal(id, actualPlayers, completion, actor, action, reconcile, false);
    }

    private <T> T executeInternal(
            long id,
            Collection<Long> actualPlayers,
            boolean completion,
            Long actor,
            BiFunction<Map<Long, UserSportRank>, Instant, Supplier<T>> action,
            java.util.function.Function<Runnable, Optional<T>> reconcile,
            boolean scheduleOnly) {
        if (evidenceOnly)
            throw new ConflictException("LOCAL_SEASON_REGISTRATION_ONLY_MATCH_WRITES_DISABLED");
        Provenance preliminary = read(id);
        return runner.execute(
                preliminary.sport(),
                (completion || reconcile != null) ? preliminary.season() : null,
                scope -> {
                    Provenance current = read(id);
                    if (!current.equals(preliminary))
                        throw new ConflictException("Match routing changed; retry required");

                    Instant occurred =
                            clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
                    if (reconcile != null) {
                        boolean[] locked = {false};
                        Optional<T> original =
                                Objects.requireNonNull(
                                        reconcile.apply(
                                                () -> {
                                                    scope.lockUser(actor);
                                                    locked[0] = true;
                                                    if (scope.lockedUser(actor).getStatus()
                                                            != com.sporthub.enums.UserStatus.ACTIVE)
                                                        throw new SecurityException(
                                                                "ACTIVE_MATCH_ACTOR_REQUIRED");
                                                }));
                        if (original.isPresent()) {
                            if (!locked[0])
                                throw new SecurityException("RETRY_ACTOR_LOCK_REQUIRED");
                            return original.get();
                        }
                        if (locked[0])
                            throw new IllegalStateException(
                                    "ABSENT_RETRY_MUST_NOT_ACQUIRE_USER_LOCKS");
                    }
                    WorkflowProof proof =
                            workflowRosters == null ? null : workflowProof(id, current);
                    if (proof != null && !current.ranked()) requireUnranked();
                    RankSeasonEntity season = null;
                    if (proof != null && !current.ranked())
                        season =
                                scope.seasons().stream()
                                        .filter(s -> s.getId() == proof.season())
                                        .findFirst()
                                        .orElseThrow(
                                                () ->
                                                        new ConflictException(
                                                                "BOUND_ACTIVE_SEASON_REQUIRED"));
                    if (current.ranked()) {
                        if (completion && current.season() != null)
                            season =
                                    scope.seasons().stream()
                                            .filter(s -> s.getId().equals(current.season()))
                                            .findFirst()
                                            .orElseThrow();
                        else if (!completion) {
                            var active =
                                    scope.seasons().stream()
                                            .filter(s -> s.getStatus() == SeasonStatus.ACTIVE)
                                            .toList();
                            if (active.size() > 1)
                                throw new ConflictException("Multiple ACTIVE Seasons");
                            season = active.isEmpty() ? null : active.getFirst();
                        }
                        if (season == null
                                && !scope.seasons().isEmpty()
                                && (!completion
                                        || scope.seasons().stream()
                                                .anyMatch(
                                                        s ->
                                                                s.getStatus() == SeasonStatus.ACTIVE
                                                                        || s.getStatus()
                                                                                == SeasonStatus
                                                                                        .CLOSING)))
                            throw new ConflictException("No ACTIVE Season for ranked Match");
                    }
                    if (workflowRosters != null && current.ranked() && season == null)
                        throw new ConflictException(
                                "Workflow Match requires a bound ACTIVE Season");
                    if (season != null) {
                        requireActive(season, occurred, completion);
                        Number audit =
                                (Number)
                                        em.createNativeQuery(
                                                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=:season "
                                                                + "AND sport_id=:sport AND previous_status='UPCOMING' AND new_status='ACTIVE' AND previous_version=:previous "
                                                                + "AND new_version=:version AND occurred_at=:proof")
                                                .setParameter("season", season.getId())
                                                .setParameter("sport", current.sport())
                                                .setParameter("previous", season.getVersion() - 1)
                                                .setParameter("version", season.getVersion())
                                                .setParameter(
                                                        "proof",
                                                        java.sql.Timestamp.from(
                                                                season.getEnrollmentActivatedAt()))
                                                .getSingleResult();
                        if (audit.longValue() != 1)
                            throw new ConflictException("Genuine activation audit required");
                    }
                    if (completion
                            && season != null
                            && (!policy(current.ranked()).equals(current.policy())
                                    || current.sequence() != null
                                    || current.version() == null
                                    || current.version() != season.getVersion()))
                        throw new ConflictException("Invalid or stale Match provenance");
                    if (completion
                            && season != null
                            && (current.startedAt() == null
                                    || current.startedAt()
                                            .toInstant(ZoneOffset.UTC)
                                            .isBefore(season.getEnrollmentActivatedAt())
                                    || !current.startedAt()
                                            .toInstant(ZoneOffset.UTC)
                                            .isBefore(season.getEndAt())
                                    || current.startedAt()
                                            .toInstant(ZoneOffset.UTC)
                                            .isAfter(occurred)))
                        throw new ConflictException("Invalid persisted Match start timestamp");
                    if ((!completion || season == null)
                            && (current.season() != null
                                    || current.sequence() != null
                                    || current.version() != null
                                    || current.policy() != null))
                        throw new ConflictException("Unexpected existing Match provenance");
                    if (proof != null) {
                        if (!runner.ownsMatchTransaction() || !covers(em))
                            throw new IllegalStateException("ACTUAL_MATCH_TRANSACTION_REQUIRED");
                        if (season == null || proof.season() != season.getId())
                            throw new ConflictException(
                                    "Tournament bound Season differs from Match Season");
                        if ((!completion && current.startedAt() != null)
                                || (completion && current.startedAt() == null))
                            throw new ConflictException(
                                    "Workflow Match start evidence missing or unexpected");
                        Instant start =
                                completion
                                        ? current.startedAt().toInstant(ZoneOffset.UTC)
                                        : occurred;
                        if (completion)
                            com.sporthub.domain.tournament.SeasonRegistrationPolicy.matchWindow(
                                    season.getStartAt(), season.getEndAt(), start, occurred);
                        if (start.isBefore(proof.approvedAt()))
                            throw new ConflictException(
                                    "Match cannot precede approved frozen roster");
                        Set<Long> roster = new HashSet<>(proof.firstPlayers());
                        roster.addAll(proof.secondPlayers());
                        if (actualPlayers.stream()
                                .anyMatch(u -> u == null || u <= 0 || !roster.contains(u)))
                            throw new ConflictException("Actual player is outside frozen rosters");
                    }
                    var ranks = new LinkedHashMap<Long, UserSportRank>();
                    var eligibility = new TreeSet<>(actualPlayers);
                    if (actor != null && !completion && !scheduleOnly && proof != null) {
                        eligibility.addAll(proof.firstPlayers());
                        eligibility.addAll(proof.secondPlayers());
                    }
                    var orderedPlayers = new TreeSet<>(eligibility);
                    if (actor != null) orderedPlayers.add(actor);
                    if ((completion || (actor != null && !scheduleOnly)) && current.ranked())
                        for (long user : orderedPlayers) {
                            if (!eligibility.contains(user)) {
                                scope.lockUser(user);
                                continue;
                            }
                            var rank = scope.lockRank(user).orElse(null);
                            if (actor != null
                                    && !completion
                                    && scope.lockedUser(user).getStatus()
                                            != com.sporthub.enums.UserStatus.ACTIVE)
                                throw new ConflictException("ACTIVE_FROZEN_ROSTER_REQUIRED");
                            if (season != null) {
                                if (rank == null)
                                    throw new ConflictException("Explicit enrolled Rank required");
                                var enrolled =
                                        em.createQuery(
                                                        "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                                        UserSeasonEnrollmentEntity.class)
                                                .setParameter("season", season.getId())
                                                .setParameter("user", user)
                                                .getResultList();
                                if (enrolled.size() != 1)
                                    throw new ConflictException(
                                            "Missing or invalid enrollment; no repair");
                                com.sporthub.domain.ranking.RankCreationPolicy
                                        .requireMatchingEnrollment(
                                                season.snapshot(),
                                                new com.sporthub.domain.ranking.RankCreationPolicy
                                                        .Rank(
                                                        rank.getId(),
                                                        user,
                                                        current.sport(),
                                                        rank.getRatingPoints(),
                                                        rank.getRankTier(),
                                                        rank.getRankedMatches(),
                                                        rank.getWins(),
                                                        rank.getLosses(),
                                                        rank.getDraws()),
                                                enrolled.getFirst().snapshot());
                            } else if (rank == null) {
                                rank = new UserSportRank();
                                rank.setUser(scope.lockedUser(user));
                                rank.setSport(scope.sport());
                                em.persist(rank);
                            }
                            ranks.put(user, rank);
                        }
                    if (proof != null && !current.ranked())
                        for (long user : orderedPlayers) {
                            scope.lockUser(user);
                            if (scope.lockedUser(user).getStatus()
                                    != com.sporthub.enums.UserStatus.ACTIVE)
                                throw new ConflictException("ACTIVE_FROZEN_ROSTER_REQUIRED");
                        }
                    if (actor != null && scheduleOnly && !completion && current.ranked())
                        scope.lockUser(actor);
                    if (actor != null) {
                        if (!current.ranked() && proof == null)
                            throw new ConflictException("UNRANKED_WORKFLOW_PROOF_REQUIRED");
                        if (scope.lockedUser(actor).getStatus()
                                != com.sporthub.enums.UserStatus.ACTIVE)
                            throw new SecurityException("ACTIVE_MATCH_ACTOR_REQUIRED");
                    }
                    if (proof != null) lockWorkflowTeams(proof);
                    Match match = em.find(Match.class, id, LockModeType.PESSIMISTIC_WRITE);
                    if (match == null) throw new ResourceNotFoundException("Match not found");
                    em.refresh(match, LockModeType.PESSIMISTIC_WRITE);
                    if (!read(id).equals(current)
                            || match.getTournament().getSport().getId() != current.sport()
                            || Boolean.TRUE.equals(match.getTournament().getRanked())
                                    != current.ranked())
                        throw new ConflictException("Match changed after routing");
                    if (proof != null
                            && (!proof.equals(workflowProof(id, current))
                                    || match.getTournament().getId() != proof.tournament()
                                    || match.getTeam1TournamentTeam() == null
                                    || match.getTeam2TournamentTeam() == null
                                    || match.getTeam1TournamentTeam().getId() != proof.first()
                                    || match.getTeam2TournamentTeam().getId() != proof.second()))
                        throw new ConflictException("Workflow Match route changed");
                    Supplier<T> result = Objects.requireNonNull(action.apply(ranks, occurred));

                    LocalDateTime utc = LocalDateTime.ofInstant(occurred, ZoneOffset.UTC);
                    if (season != null && !scheduleOnly) {
                        if (!completion) match.setActualStartAt(utc);
                        else {
                            if (!"COMPLETED".equals(match.getStatus())
                                    || match.getResultEnteredAt() == null
                                    || (current.ranked()
                                            ? match.getRatingProcessedAt() == null
                                            : match.getRatingProcessedAt() != null))
                                throw new ConflictException("Incomplete ranked result");

                            match.setActualStartAt(current.startedAt());
                            match.setActualEndAt(utc);
                            match.setResultEnteredAt(utc);
                            if (current.ranked()) match.setRatingProcessedAt(utc);
                        }
                    }
                    em.flush();
                    if (season != null && !scheduleOnly) {
                        if (!completion) {
                            requireActive(season, occurred, false);
                            if (!"IN_PROGRESS".equals(match.getStatus()))
                                throw new ConflictException("START did not persist IN_PROGRESS");
                            int changed =
                                    em.createNativeQuery(
                                                    "UPDATE matches SET rank_season_id=:season,start_version=:version,policy_id=:policy,actual_start_at=:occurred WHERE id=:id")
                                            .setParameter("season", season.getId())
                                            .setParameter("version", season.getVersion())
                                            .setParameter("policy", policy(current.ranked()))
                                            .setParameter("id", id)
                                            .setParameter(
                                                    "occurred", java.sql.Timestamp.from(occurred))
                                            .executeUpdate();
                            if (changed != 1)
                                throw new ConflictException(
                                        "Match provenance write did not affect one row");
                        } else if (current.ranked()) {
                            if (!"COMPLETED".equals(match.getStatus())
                                    || match.getResultEnteredAt() == null
                                    || (current.ranked()
                                            ? match.getRatingProcessedAt() == null
                                            : match.getRatingProcessedAt() != null))
                                throw new ConflictException("Incomplete ranked result");
                            long sequence = season.recordMatchResult(current.version());
                            int changed =
                                    em.createNativeQuery(
                                                    "UPDATE matches SET result_sequence=:sequence,actual_start_at=:started,actual_end_at=:occurred,"
                                                            + "result_recorded_at=:occurred,rating_processed_at=:occurred WHERE id=:id")
                                            .setParameter("sequence", sequence)
                                            .setParameter("id", id)
                                            .setParameter(
                                                    "started",
                                                    java.sql.Timestamp.from(
                                                            current.startedAt()
                                                                    .toInstant(ZoneOffset.UTC)))
                                            .setParameter(
                                                    "occurred", java.sql.Timestamp.from(occurred))
                                            .executeUpdate();
                            if (changed != 1)
                                throw new ConflictException(
                                        "Match sequence write did not affect one row");
                        }
                    }
                    if (proof != null && completion && !scheduleOnly && current.ranked()) {
                        em.flush();
                        verifyWorkflowMatchEvidence(id, current.sport(), season.getId());
                    }
                    return result.get();
                });
    }

    boolean requiresWorkflowRosters() {
        return workflowRosters != null;
    }

    boolean ownsWorkflowTransaction() {
        return workflowRosters != null && runner.ownsMatchTransaction();
    }

    private record WorkflowProof(
            long tournament,
            long first,
            long second,
            long firstTeam,
            long secondTeam,
            long season,
            List<Long> firstPlayers,
            List<Long> secondPlayers,
            Instant approvedAt) {}

    private WorkflowProof workflowProof(long match, Provenance provenance) {
        var rows =
                em.createNativeQuery(
                                "SELECT tournament_id,tournament_team1_id,tournament_team2_id FROM matches WHERE id=:id")
                        .setParameter("id", match)
                        .getResultList();
        if (rows.size() != 1) throw new ConflictException("Exact canonical Match route required");
        Object[] row = (Object[]) rows.getFirst();
        if (row.length != 3
                || !(row[0] instanceof Number t)
                || !(row[1] instanceof Number a)
                || !(row[2] instanceof Number b)
                || t.longValue() <= 0
                || a.longValue() <= 0
                || b.longValue() <= 0
                || a.longValue() == b.longValue())
            throw new ConflictException("Two canonical official entries required");
        var first = workflowRosters.entry(a.longValue());
        var second = workflowRosters.entry(b.longValue());
        var x = first.receipt();
        var y = second.receipt();
        if (!x.tournamentId().equals(Long.toString(t.longValue()))
                || !y.tournamentId().equals(x.tournamentId())
                || !x.sportId().equals(Long.toString(provenance.sport()))
                || !y.sportId().equals(x.sportId())
                || !x.seasonId().equals(y.seasonId())
                || x.teamId().equals(y.teamId())
                || !x.tournamentTeamId().equals(Long.toString(a.longValue()))
                || !y.tournamentTeamId().equals(Long.toString(b.longValue()))
                || first.players().isEmpty()
                || second.players().isEmpty()
                || first.players().stream().anyMatch(p -> p.ranked() != provenance.ranked())
                || second.players().stream().anyMatch(p -> p.ranked() != provenance.ranked()))
            throw new ConflictException("Frozen Match scope mismatch");
        List<Long> left =
                first.players().stream()
                        .map(
                                com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer
                                        ::userId)
                        .toList();
        List<Long> right =
                second.players().stream()
                        .map(
                                com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer
                                        ::userId)
                        .toList();
        if (left.size() != new HashSet<>(left).size()
                || right.size() != new HashSet<>(right).size()
                || !Collections.disjoint(left, right))
            throw new ConflictException("Frozen Match player identity mismatch");
        return new WorkflowProof(
                t.longValue(),
                a.longValue(),
                b.longValue(),
                Long.parseLong(x.teamId()),
                Long.parseLong(y.teamId()),
                Long.parseLong(x.seasonId()),
                left,
                right,
                x.occurredAt().isAfter(y.occurredAt()) ? x.occurredAt() : y.occurredAt());
    }

    private void lockWorkflowTeams(WorkflowProof proof) {
        var tournament =
                em.find(Tournament.class, proof.tournament(), LockModeType.PESSIMISTIC_WRITE);
        if (tournament == null) throw new ConflictException("Tournament missing");
        em.refresh(tournament, LockModeType.PESSIMISTIC_WRITE);
        for (long id : new TreeSet<>(List.of(proof.firstTeam(), proof.secondTeam()))) {
            var team = em.find(Team.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (team == null) throw new ConflictException("Team missing");
            em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
        }
        for (long id : new TreeSet<>(List.of(proof.first(), proof.second()))) {
            var entry = em.find(TournamentTeam.class, id, LockModeType.PESSIMISTIC_WRITE);
            if (entry == null) throw new ConflictException("Official entry missing");
            em.refresh(entry, LockModeType.PESSIMISTIC_WRITE);
        }
    }

    void verifyWorkflowMatchEvidence(long match, long sport, long season) {
        if (!requiresWorkflowRosters() || !covers(em) || !ownsWorkflowTransaction())
            throw new IllegalStateException("ACTUAL_WORKFLOW_EVIDENCE_CONTEXT_REQUIRED");
        Provenance current = read(match);
        WorkflowProof proof = workflowProof(match, current);
        if (current.sport() != sport
                || current.season() == null
                || current.season() != season
                || proof.season() != season
                || current.startedAt() == null
                || current.startedAt().toInstant(ZoneOffset.UTC).isBefore(proof.approvedAt()))
            throw new ConflictException("Match/roster Season provenance mismatch");
        if (!current.ranked()) {
            verifiedUnrankedFingerprint(match, sport, season);
            return;
        }
        var rows =
                em.createNativeQuery(
                                "SELECT user_id,tournament_team_id FROM match_participants WHERE match_id=:id ORDER BY user_id")
                        .setParameter("id", match)
                        .getResultList();
        Set<Long> unique = new HashSet<>();
        int left = 0, right = 0;
        for (Object value : rows) {
            Object[] row = (Object[]) value;
            if (row.length != 2
                    || !(row[0] instanceof Number u)
                    || !(row[1] instanceof Number entry)
                    || !unique.add(u.longValue()))
                throw new ConflictException("Invalid actual participant identity");
            if (entry.longValue() == proof.first() && proof.firstPlayers().contains(u.longValue()))
                left++;
            else if (entry.longValue() == proof.second()
                    && proof.secondPlayers().contains(u.longValue())) right++;
            else
                throw new ConflictException("Actual participant is outside original frozen roster");
        }
        if (left == 0 || right == 0)
            throw new ConflictException("Complete actual participant evidence required");
    }

    String verifiedUnrankedFingerprint(long match, long sport, long season) {
        if (!requiresWorkflowRosters() || !covers(em) || !ownsWorkflowTransaction())
            throw new IllegalStateException("ACTUAL_WORKFLOW_EVIDENCE_CONTEXT_REQUIRED");
        requireUnranked();
        var fair =
                new com.sporthub.service.JpaTournamentFairPlaySource(
                        em, installedWriter, workflowRosters, unrankedSchema);
        return new com.sporthub.service.JpaTournamentResultStore(
                        em, installedWriter, workflowRosters, unrankedSchema, fair)
                .verifyUnrankedSeasonEvidence(match, sport, season);
    }

    static void requireActive(RankSeasonEntity season, Instant now, boolean completion) {
        if (season.getStatus() != SeasonStatus.ACTIVE
                || season.getEnrollmentActivatedAt() == null
                || season.getVersion() <= 1
                || season.getEnrollmentActivatedAt().getNano() % 1000 != 0
                || season.getEnrollmentActivatedAt().isBefore(season.getStartAt())
                || !season.getEnrollmentActivatedAt().isBefore(season.getEndAt())
                || now.isBefore(season.getEnrollmentActivatedAt())
                || (!completion && !now.isBefore(season.getEndAt())))
            throw new ConflictException(
                    "Match requires genuine ACTIVE Season within start interval");
    }
}
