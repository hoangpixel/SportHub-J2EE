package com.sporthub.service;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.MatchDto;
import com.sporthub.entity.*;
import com.sporthub.enums.MatchResult;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MatchLifecycleService {
    private final MatchRepository matches;
    private final UserRepository users;
    private final RankService ranks;
    private final EloService elo;
    private final MatchHistoryService history;
    private final TournamentRosterGateway rosters;
    private final EntityManager em;
    private final ObjectProvider<MatchSchedulePolicy> scheduling;

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('VIEW_MATCHES') or hasAuthority('MANAGE_MATCHES')")
    public Page<MatchDto> list(Long tournamentId, int page, int size) {
        var paging =
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by("id"));
        return (tournamentId == null
                        ? matches.findAll(paging)
                        : matches.findByTournament_Id(tournamentId, paging))
                .map(this::dto);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('VIEW_MATCHES') or hasAuthority('MANAGE_MATCHES')")
    public Page<MatchDto> filteredList(
            Long tournamentId,
            String status,
            java.time.LocalDate day,
            String keyword,
            int page,
            int size) {
        String state =
                status == null || status.isBlank() ? null : status.strip().toUpperCase(Locale.ROOT);
        if (state != null
                && !Set.of("CREATED", "SCHEDULED", "IN_PROGRESS", "COMPLETED", "CANCELLED")
                        .contains(state))
            throw new IllegalArgumentException("Trạng thái trận đấu không hợp lệ.");
        if (keyword != null && keyword.length() > 150)
            throw new IllegalArgumentException("Tên đội tìm kiếm quá dài.");
        String term =
                keyword == null || keyword.isBlank()
                        ? null
                        : "%"
                                + keyword.strip()
                                        .toLowerCase(Locale.ROOT)
                                        .replace("!", "!!")
                                        .replace("%", "!%")
                                        .replace("_", "!_")
                                + "%";
        var paging = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        var today = java.time.LocalDate.now(zone);
        var todayStart =
                java.time.LocalDateTime.ofInstant(
                        today.atStartOfDay(zone).toInstant(), java.time.ZoneOffset.UTC);
        var todayEnd =
                java.time.LocalDateTime.ofInstant(
                        today.plusDays(1).atStartOfDay(zone).toInstant(), java.time.ZoneOffset.UTC);
        return matches.searchManagement(
                        tournamentId,
                        state,
                        day == null ? null : day.atStartOfDay(),
                        day == null ? null : day.plusDays(1).atStartOfDay(),
                        term,
                        todayStart,
                        todayEnd,
                        paging)
                .map(this::dto);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('VIEW_MATCHES') or hasAuthority('MANAGE_MATCHES')")
    public List<MatchTournamentOption> tournamentOptions() {
        return matches.tournamentOptions().stream()
                .map(
                        row ->
                                new MatchTournamentOption(
                                        ((Number) row[0]).longValue(), (String) row[1]))
                .toList();
    }

    public record MatchTournamentOption(long id, String name) {}

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public List<Long> roster(Long teamId) {
        required(TournamentTeam.class, teamId);
        return rosters.rosterUserIds(teamId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public List<RosterPlayer> rosterPlayers(Long teamId) {

        return roster(teamId).stream()
                .map(
                        id -> {
                            User user = required(User.class, id);
                            String full =
                                    user.getProfile() == null
                                            ? null
                                            : user.getProfile().getFullName();
                            return new RosterPlayer(
                                    id.toString(),
                                    full == null || full.isBlank()
                                            ? user.getUsername()
                                            : full.strip());
                        })
                .toList();
    }

    public record RosterPlayer(String userId, String fullName) {}

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private volatile com.sporthubrank.persistence.JpaMatchSeasonCoordinator seasonCoordinator;
    private java.time.Clock legacyClock = java.time.Clock.systemDefaultZone();

    public synchronized void configureSeasonCoordinator(
            com.sporthubrank.persistence.JpaMatchSeasonCoordinator coordinator) {
        if (seasonCoordinator != null && seasonCoordinator != coordinator)
            throw new IllegalStateException("Match coordinator cannot be replaced");
        coordinator.bindWriter(this);
        seasonCoordinator = Objects.requireNonNull(coordinator);
    }

    public EntityManager seasonPersistenceContext() {
        return em;
    }

    public org.springframework.transaction.PlatformTransactionManager seasonTransactionManager() {
        return transactionManager;
    }

    public boolean usesSeasonCoordinator(
            com.sporthubrank.persistence.JpaMatchSeasonCoordinator candidate, EntityManager unit) {
        return seasonCoordinator == candidate && em == unit;
    }

    private <T> T matchTransaction(
            Long id,
            Collection<Long> players,
            boolean completion,
            java.util.function.BiFunction<
                            Map<Long, UserSportRank>,
                            java.time.Instant,
                            java.util.function.Supplier<T>>
                    action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException("Match writer requires its own clean transaction");
        if (seasonCoordinator == null && rosters.requiresSeasonCoordinator())
            throw new ConflictException(
                    "Coordinated Match evidence unavailable; workflow Match execution is not ready");
        if (seasonCoordinator != null)
            return seasonCoordinator.execute(id, players, completion, action);
        var tx =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx.execute(
                status -> {
                    Long sport =
                            em.createQuery(
                                            "select m.tournament.sport.id from Match m where m.id=:id",
                                            Long.class)
                                    .setParameter("id", id)
                                    .getResultStream()
                                    .findFirst()
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Match not found"));
                    em.find(Sport.class, sport, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
                    var current = new LinkedHashMap<Long, UserSportRank>();
                    Boolean ranked =
                            em.createQuery(
                                            "select m.tournament.ranked from Match m where m.id=:id",
                                            Boolean.class)
                                    .setParameter("id", id)
                                    .getSingleResult();
                    if (completion && Boolean.TRUE.equals(ranked))
                        for (Long user : new TreeSet<>(players))
                            current.put(user, ranks.lockOrCreate(user, sport));
                    var result = action.apply(current, legacyClock.instant());
                    em.flush();
                    return result.get();
                });
    }

    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto start(Long id) {
        return matchTransaction(
                id, List.of(), false, (ignored, occurred) -> startLocked(id, occurred));
    }

    private java.util.function.Supplier<MatchDto> startLocked(Long id, java.time.Instant occurred) {
        Match m = locked(id);
        if ("CANCELLED".equals(m.getTournament().getStatus())
                || "COMPLETED".equals(m.getTournament().getStatus()))
            throw new ConflictException("TOURNAMENT_NOT_ONGOING");
        if (!"SCHEDULED".equals(m.getStatus()))
            throw new ConflictException("Match must be SCHEDULED");
        teams(m);
        requireTrustedRoster(m.getTeam1TournamentTeam());
        requireTrustedRoster(m.getTeam2TournamentTeam());
        if (m.getCourt() == null
                || m.getScheduledStartAt() == null
                || m.getScheduledEndAt() == null
                || !m.getScheduledEndAt().isAfter(m.getScheduledStartAt()))
            throw new ConflictException("Match is not scheduled completely");
        m.setStatus("IN_PROGRESS");
        m.setActualStartAt(matchTime(occurred));
        return () -> dto(m);
    }

    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto complete(Long id, MatchResultRequest request, String username) {
        Objects.requireNonNull(request);
        if (request.team1PlayerIds() == null
                || request.team2PlayerIds() == null
                || request.team1PlayerIds().stream().anyMatch(Objects::isNull)
                || request.team2PlayerIds().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("Actual players required");
        var actual = new TreeSet<>(request.team1PlayerIds());
        actual.addAll(request.team2PlayerIds());
        return matchTransaction(
                id,
                actual,
                true,
                (current, occurred) -> completeLocked(id, request, username, current, occurred));
    }

    interface CompletionHooks<T> {
        void beforeSettlement(
                com.sporthubrank.persistence.WorkflowActualPlayerEvidence.Evidence actual);

        T afterSettlement(MatchDto settled);
    }

    <T> T completeCoordinated(
            Long id, MatchResultRequest request, String username, CompletionHooks<T> hooks) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(hooks);
        if (seasonCoordinator == null)
            throw new ConflictException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        if (request.team1PlayerIds() == null
                || request.team2PlayerIds() == null
                || request.team1PlayerIds().stream().anyMatch(Objects::isNull)
                || request.team2PlayerIds().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("Actual players required");
        long actor =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Actor missing"))
                        .getId();
        var actual = new TreeSet<>(request.team1PlayerIds());
        actual.addAll(request.team2PlayerIds());
        return seasonCoordinator.executeAuthorizedCompletion(
                id,
                actual,
                actor,
                (current, occurred) -> {
                    seasonCoordinator.requireCompletionContext();
                    var participation =
                            new com.sporthubrank.persistence.MatchCompletionParticipant(
                                    em,
                                    (org.springframework.orm.jpa.JpaTransactionManager)
                                            transactionManager);
                    var validation = seasonCoordinator.actualPlayerEvidence();
                    var selected =
                            participation.run(
                                    () -> {
                                        requirePersistedMatchActor(actor, username);
                                        var proof =
                                                validation.validate(
                                                        id,
                                                        request.team1PlayerIds(),
                                                        request.team2PlayerIds(),
                                                        current,
                                                        occurred);
                                        hooks.beforeSettlement(proof);
                                        return proof;
                                    });
                    var group =
                            request.team1Score() != null
                                            && request.team1Score().equals(request.team2Score())
                                    ? new com.sporthubrank.persistence.GroupMatchEvidence(em)
                                            .verify(id, selected.sport(), selected.season())
                                    : null;
                    var settled =
                            participation.run(
                                    () ->
                                            completeLocked(
                                                    id, request, username, current, occurred,
                                                    group));
                    return () ->
                            participation.run(
                                    () -> {
                                        validation.verifyRecorded(selected, current, group);
                                        T result = hooks.afterSettlement(settled.get());
                                        em.flush();
                                        validation.verifyRecorded(selected, current, group);
                                        requirePersistedMatchActor(actor, username);
                                        return result;
                                    });
                });
    }

    interface ResultHooks<T> {
        Optional<T> reconcile(Runnable authenticateLockedActor);

        void beforeSettlement(
                com.sporthubrank.persistence.WorkflowActualPlayerEvidence.Evidence evidence,
                java.time.Instant occurred);

        T afterSettlement(MatchDto settled);
    }

    <T> T completeResultCoordinated(
            Long id, MatchResultRequest request, String username, ResultHooks<T> hooks) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(hooks);
        if (seasonCoordinator == null)
            throw new ConflictException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        var selected =
                com.sporthub.domain.tournament.ActualMatchPlayers.select(
                        request.team1PlayerIds(),
                        request.team2PlayerIds(),
                        request.team1PlayerIds(),
                        request.team2PlayerIds(),
                        1,
                        100);
        long actor =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Actor missing"))
                        .getId();
        return seasonCoordinator.executeAuthorizedResult(
                id,
                selected.all(),
                actor,
                lockActor -> {
                    boolean[] authenticated = {false};
                    Optional<T> original =
                            hooks.reconcile(
                                    () -> {
                                        lockActor.run();
                                        requirePersistedMatchActor(actor, username);
                                        authenticated[0] = true;
                                    });
                    if (original.isPresent() && !authenticated[0])
                        throw new SecurityException("PERSISTED_RETRY_AUTHORIZATION_REQUIRED");
                    return original;
                },
                (current, occurred) -> {
                    seasonCoordinator.requireCompletionContext();
                    var participant =
                            new com.sporthubrank.persistence.MatchCompletionParticipant(
                                    em,
                                    (org.springframework.orm.jpa.JpaTransactionManager)
                                            transactionManager);
                    var validation = seasonCoordinator.actualPlayerEvidence();
                    var evidence =
                            participant.run(
                                    () -> {
                                        requirePersistedMatchActor(actor, username);
                                        var proof =
                                                validation.validate(
                                                        id,
                                                        selected.first(),
                                                        selected.second(),
                                                        current,
                                                        occurred);
                                        hooks.beforeSettlement(proof, occurred);
                                        return proof;
                                    });
                    var group =
                            request.team1Score() != null
                                            && request.team1Score().equals(request.team2Score())
                                    ? new com.sporthubrank.persistence.GroupMatchEvidence(em)
                                            .verify(id, evidence.sport(), evidence.season())
                                    : null;
                    var settled =
                            participant.run(
                                    () ->
                                            completeLocked(
                                                    id, request, username, current, occurred, group,
                                                    true));
                    return () ->
                            participant.run(
                                    () -> {
                                        validation.verifyRecorded(evidence, current, group);
                                        T result = hooks.afterSettlement(settled.get());
                                        em.flush();
                                        validation.verifyRecorded(evidence, current, group);
                                        requirePersistedMatchActor(actor, username);
                                        return result;
                                    });
                });
    }

    <T> T readResultEvidence(Long id, String username, java.util.function.Supplier<T> read) {
        if (seasonCoordinator == null)
            throw new ConflictException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        long actor =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Actor missing"))
                        .getId();
        return seasonCoordinator.executeAuthorizedAttestation(
                id,
                actor,
                lock -> {
                    lock.run();
                    requirePersistedMatchActor(actor, username);
                    seasonCoordinator.requireCompletionContext();
                    var participant =
                            new com.sporthubrank.persistence.MatchCompletionParticipant(
                                    em,
                                    (org.springframework.orm.jpa.JpaTransactionManager)
                                            transactionManager);
                    T value =
                            participant.run(
                                    () -> {
                                        T result = read.get();
                                        requirePersistedMatchActor(actor, username);
                                        return result;
                                    });
                    return Optional.of(value);
                },
                (ranks, occurred) -> {
                    throw new IllegalStateException("READ_MUST_NOT_ENTER_LIFECYCLE");
                });
    }

    interface AttestationHooks<T> {
        Optional<T> reconcile(Runnable authenticate);

        T write(Match match, java.time.Instant occurred);
    }

    <T> T attestationCommand(Long id, String authenticatedUsername, AttestationHooks<T> hooks) {
        Objects.requireNonNull(hooks);
        if (seasonCoordinator == null)
            throw new ConflictException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        long actor =
                users.findByUsername(authenticatedUsername)
                        .orElseThrow(() -> new ResourceNotFoundException("Actor missing"))
                        .getId();
        return seasonCoordinator.executeAuthorizedAttestation(
                id,
                actor,
                lock -> {
                    boolean[] checked = {false};
                    var original =
                            hooks.reconcile(
                                    () -> {
                                        lock.run();
                                        requirePersistedMatchActor(actor, authenticatedUsername);
                                        checked[0] = true;
                                    });
                    if (original.isPresent() && !checked[0])
                        throw new SecurityException("PERSISTED_RETRY_AUTHORIZATION_REQUIRED");
                    return original;
                },
                (ranks, occurred) -> {
                    seasonCoordinator.requireCompletionContext();
                    var participant =
                            new com.sporthubrank.persistence.MatchCompletionParticipant(
                                    em,
                                    (org.springframework.orm.jpa.JpaTransactionManager)
                                            transactionManager);
                    return () ->
                            participant.run(
                                    () -> {
                                        requirePersistedMatchActor(actor, authenticatedUsername);
                                        Match match = locked(id);
                                        T receipt = hooks.write(match, occurred);
                                        em.flush();
                                        requirePersistedMatchActor(actor, authenticatedUsername);
                                        return receipt;
                                    });
                });
    }

    interface LifecycleHooks<T> {
        Optional<T> reconcile(Runnable authenticate);

        void prepare(Match match, java.time.Instant occurred);

        T readback(Match match);
    }

    <T> T lifecycleCommand(
            Long id,
            String username,
            boolean schedule,
            MatchScheduleRequest request,
            LifecycleHooks<T> hooks) {
        Objects.requireNonNull(hooks);
        if (seasonCoordinator == null)
            throw new ConflictException("ACTUAL_WORKFLOW_COORDINATOR_REQUIRED");
        long actor =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Actor missing"))
                        .getId();
        String permission = schedule ? "MANAGE_TOURNAMENTS" : "MANAGE_MATCHES";
        return seasonCoordinator.executeAuthorizedLifecycle(
                id,
                actor,
                schedule,
                lock -> {
                    boolean[] authenticated = {false};
                    var original =
                            hooks.reconcile(
                                    () -> {
                                        lock.run();
                                        requirePersistedActor(actor, username, permission);
                                        authenticated[0] = true;
                                    });
                    if (original.isPresent() && !authenticated[0])
                        throw new SecurityException("PERSISTED_RETRY_AUTHORIZATION_REQUIRED");
                    return original;
                },
                (ranks, occurred) -> {
                    seasonCoordinator.requireCompletionContext();
                    var participant =
                            new com.sporthubrank.persistence.MatchCompletionParticipant(
                                    em,
                                    (org.springframework.orm.jpa.JpaTransactionManager)
                                            transactionManager);
                    participant.run(
                            () -> {
                                requirePersistedActor(actor, username, permission);
                                Match match = locked(id);
                                if (schedule)
                                    validateSchedule(match, Objects.requireNonNull(request));
                                else
                                    validateSchedule(
                                            match,
                                            new MatchScheduleRequest(
                                                    match.getCourt() == null
                                                            ? null
                                                            : match.getCourt().getId(),
                                                    match.getScheduledStartAt(),
                                                    match.getScheduledEndAt()));
                                hooks.prepare(match, occurred);
                                if (schedule) {
                                    match.setCourt(required(Court.class, request.courtId()));
                                    match.setScheduledStartAt(request.startAt());
                                    match.setScheduledEndAt(request.endAt());
                                    match.setStatus("SCHEDULED");
                                } else startLocked(id, occurred);
                                return null;
                            });
                    return () ->
                            participant.run(
                                    () -> {
                                        T receipt = hooks.readback(locked(id));
                                        em.flush();
                                        requirePersistedActor(actor, username, permission);
                                        return receipt;
                                    });
                });
    }

    private void requirePersistedActor(long actor, String username, String permission) {
        boolean active =
                !em.createNativeQuery(
                                "SELECT id FROM users WHERE id=:actor AND username=:name AND BINARY status='ACTIVE'")
                        .setParameter("actor", actor)
                        .setParameter("name", username)
                        .getResultList()
                        .isEmpty();
        boolean grant =
                active
                        && !em.createNativeQuery(
                                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:permission FOR SHARE")
                                .setParameter("actor", actor)
                                .setParameter("permission", permission)
                                .getResultList()
                                .isEmpty();
        if (!grant) throw new SecurityException("PERSISTED_LIFECYCLE_PERMISSION_REQUIRED");
    }

    void requirePersistedMatchActor(long actor, String username) {
        boolean active =
                !em.createNativeQuery(
                                "SELECT id FROM users WHERE id=:actor AND username=:name AND BINARY status='ACTIVE'")
                        .setParameter("actor", actor)
                        .setParameter("name", username)
                        .getResultList()
                        .isEmpty();
        boolean grant =
                active
                        && !em.createNativeQuery(
                                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='MANAGE_MATCHES' FOR SHARE")
                                .setParameter("actor", actor)
                                .getResultList()
                                .isEmpty();
        if (!grant) throw new SecurityException("PERSISTED_MATCH_PERMISSION_REQUIRED");
    }

    private java.util.function.Supplier<MatchDto> completeLocked(
            Long id,
            MatchResultRequest request,
            String username,
            Map<Long, UserSportRank> current,
            java.time.Instant occurred) {
        return completeLocked(id, request, username, current, occurred, null);
    }

    private java.util.function.Supplier<MatchDto> completeLocked(
            Long id,
            MatchResultRequest request,
            String username,
            Map<Long, UserSportRank> current,
            java.time.Instant occurred,
            com.sporthubrank.persistence.GroupMatchEvidence.Proof group) {
        return completeLocked(id, request, username, current, occurred, group, false);
    }

    private java.util.function.Supplier<MatchDto> completeLocked(
            Long id,
            MatchResultRequest request,
            String username,
            Map<Long, UserSportRank> current,
            java.time.Instant occurred,
            com.sporthubrank.persistence.GroupMatchEvidence.Proof group,
            boolean deferredProgression) {
        Match m = locked(id);
        if (!"IN_PROGRESS".equals(m.getStatus())
                || m.getRatingProcessedAt() != null
                || m.getResultEnteredAt() != null)
            throw new ConflictException(
                    "Match result has already been recorded or match is not IN_PROGRESS");
        teams(m);
        if (request.team1Score() == null
                || request.team2Score() == null
                || request.team1Score() < 0
                || request.team2Score() < 0
                || (request.team1Score().equals(request.team2Score()) && group == null))
            throw new IllegalArgumentException(
                    "Non-negative scores; tied result requires immutable GROUP proof");
        boolean draw = request.team1Score().equals(request.team2Score());
        if (draw)
            group.recheck(
                    id,
                    m.getTournament().getSport().getId(),
                    m.getTeam1TournamentTeam().getId(),
                    m.getTeam2TournamentTeam().getId());
        List<Long> a =
                players(request.team1PlayerIds(), m.getTeam1TournamentTeam(), m.getTournament());
        List<Long> b =
                players(request.team2PlayerIds(), m.getTeam2TournamentTeam(), m.getTournament());
        Set<Long> all = new TreeSet<>(a);
        for (Long player : b)
            if (!all.add(player))
                throw new IllegalArgumentException("Player cannot play on both teams");
        boolean aWins = request.team1Score() > request.team2Score();
        TournamentTeam winner =
                draw ? null : aWins ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam();
        if (!draw && !deferredProgression) advance(m, winner);

        boolean rankedResult = Boolean.TRUE.equals(m.getTournament().getRanked());
        boolean seasonBound =
                rankedResult && seasonCoordinator != null && seasonCoordinator.isSeasonBound(id);
        User recorder =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("Recorder not found"));
        LocalDateTime now = matchTime(occurred);
        m.setTeam1Score(request.team1Score());
        m.setTeam2Score(request.team2Score());
        m.setWinnerTournamentTeam(winner);
        m.setStatus("COMPLETED");
        m.setActualEndAt(now);
        m.setResultEnteredAt(now);
        m.setResultEnteredBy(recorder);
        if (rankedResult) {
            if (!current.keySet().equals(all))
                throw new ConflictException("Locked actual-player inventory changed");
            double avgA =
                    a.stream()
                            .mapToInt(p -> current.get(p).getRatingPoints())
                            .average()
                            .orElseThrow();
            double avgB =
                    b.stream()
                            .mapToInt(p -> current.get(p).getRatingPoints())
                            .average()
                            .orElseThrow();
            int
                    deltaA =
                            draw
                                    ? EloPolicy.calculate(avgA, avgB, EloPolicy.Outcome.DRAW)
                                            .deltaA()
                                    : elo.delta(avgA, avgB, aWins),
                    deltaB =
                            draw
                                    ? EloPolicy.calculate(avgB, avgA, EloPolicy.Outcome.DRAW)
                                            .deltaA()
                                    : elo.delta(avgB, avgA, !aWins);

            m.setRatingProcessedAt(now);
            for (Long player : all) {
                boolean sideA = a.contains(player), won = sideA == aWins;
                UserSportRank rank = current.get(player);
                int before = rank.getRatingPoints(),
                        after = Math.addExact(before, sideA ? deltaA : deltaB);

                if (!seasonBound) after = Math.max(0, after);
                String tierBefore = elo.tier(before), tierAfter = elo.tier(after);
                rank.setRatingPoints(after);
                rank.setRankTier(tierAfter);
                rank.setRankedMatches(Math.addExact(rank.getRankedMatches(), 1));
                if (draw) rank.setDraws(Math.addExact(rank.getDraws(), 1));
                else if (won) rank.setWins(Math.addExact(rank.getWins(), 1));
                else rank.setLosses(Math.addExact(rank.getLosses(), 1));
                history.recordParticipant(
                        new RecordMatchParticipantRequest(
                                m.getId(),
                                player,
                                (sideA ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam())
                                        .getId(),
                                draw ? MatchResult.DRAW : won ? MatchResult.WIN : MatchResult.LOSS,
                                before,
                                after - before,
                                after,
                                tierBefore,
                                tierAfter));
            }
        }
        return () -> dto(m);
    }

    private void requireTrustedRoster(TournamentTeam entry) {
        List<Long> approved = rosters.rosterUserIds(entry.getId());
        if (approved == null
                || approved.isEmpty()
                || new HashSet<>(approved).size() != approved.size())
            throw new ConflictException("Complete trusted tournament roster required");
    }

    private List<Long> players(List<Long> ids, TournamentTeam team, Tournament tournament) {
        if (ids == null
                || ids.isEmpty()
                || ids.size() > 100
                || ids.stream().anyMatch(Objects::isNull)
                || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("Unique actual players required");
        if (!new HashSet<>(rosters.rosterUserIds(team.getId())).containsAll(ids))
            throw new IllegalArgumentException("Player is outside approved tournament roster");

        if (tournament.getMinPlayersPerTeam() != null
                        && ids.size() < tournament.getMinPlayersPerTeam()
                || tournament.getMaxPlayersPerTeam() != null
                        && ids.size() > tournament.getMaxPlayersPerTeam())
            throw new IllegalArgumentException("Actual player count is outside tournament limits");
        return ids;
    }

    private LocalDateTime matchTime(java.time.Instant occurred) {
        return LocalDateTime.ofInstant(
                occurred,
                seasonCoordinator == null ? legacyClock.getZone() : java.time.ZoneOffset.UTC);
    }

    private void teams(Match m) {
        if (!"SINGLE_ELIMINATION".equals(m.getTournament().getBracketType()))
            throw new ConflictException("Unsupported bracket format");
        if (m.getTeam1TournamentTeam() == null
                || m.getTeam2TournamentTeam() == null
                || m.getTeam1TournamentTeam().getId().equals(m.getTeam2TournamentTeam().getId()))
            throw new ConflictException("Two distinct teams required");
        validateTeam(m.getTeam1TournamentTeam(), m.getTournament());
        validateTeam(m.getTeam2TournamentTeam(), m.getTournament());
    }

    private void validateTeam(TournamentTeam team, Tournament tournament) {
        if (!team.getTournament().getId().equals(tournament.getId())
                || !"APPROVED".equals(team.getRegistrationStatus()))
            throw new ConflictException("Match teams must be approved in the same tournament");
    }

    private void advance(Match m, TournamentTeam winner) {
        if (m.getNextMatch() == null) {
            if (m.getNextMatchSlot() != null)
                throw new ConflictException("Next match slot without next match");
            return;
        }

        Match target = m.getNextMatch();
        validateNext(m, target, m.getNextMatchSlot());
        target = locked(target.getId());
        validateNext(m, target, m.getNextMatchSlot());
        if (!Set.of("CREATED", "SCHEDULED").contains(target.getStatus()))
            throw new ConflictException("Next match is already started");
        boolean first = "TEAM1".equals(m.getNextMatchSlot());
        if ((first ? target.getTeam1TournamentTeam() : target.getTeam2TournamentTeam()) != null)
            throw new ConflictException("Next match slot is occupied");
        TournamentTeam other =
                first ? target.getTeam2TournamentTeam() : target.getTeam1TournamentTeam();
        if (other != null && other.getId().equals(winner.getId()))
            throw new ConflictException("Winner already occupies opposite slot");
        if (first) target.setTeam1TournamentTeam(winner);
        else target.setTeam2TournamentTeam(winner);
    }

    private void validateNext(Match source, Match target, String slot) {
        if (!Set.of("TEAM1", "TEAM2").contains(slot == null ? "" : slot)
                || !source.getTournament().getId().equals(target.getTournament().getId())
                || target.getRound().getRoundNumber() <= source.getRound().getRoundNumber())
            throw new ConflictException("Invalid forward bracket relation");
    }

    @Transactional
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public MatchDto create(MatchCreationRequest r) {
        if (r.matchNumber() < 1)
            throw new IllegalArgumentException("Positive match number required");
        Match m = new Match();
        m.setTournament(required(Tournament.class, r.tournamentId()));
        m.setRound(required(TournamentRound.class, r.roundId()));
        m.setMatchNumber(r.matchNumber());
        m.setStatus("CREATED");
        if (!m.getRound().getTournament().getId().equals(m.getTournament().getId()))
            throw new IllegalArgumentException("Round belongs to another tournament");
        if (r.team1TournamentTeamId() != null) {
            m.setTeam1TournamentTeam(required(TournamentTeam.class, r.team1TournamentTeamId()));
            validateTeam(m.getTeam1TournamentTeam(), m.getTournament());
        }
        if (r.team2TournamentTeamId() != null) {
            m.setTeam2TournamentTeam(required(TournamentTeam.class, r.team2TournamentTeamId()));
            validateTeam(m.getTeam2TournamentTeam(), m.getTournament());
        }
        if (r.team1TournamentTeamId() != null
                && r.team1TournamentTeamId().equals(r.team2TournamentTeamId()))
            throw new IllegalArgumentException("Duplicate team");
        if (r.nextMatchId() != null) {
            m.setNextMatch(required(Match.class, r.nextMatchId()));
            m.setNextMatchSlot(r.nextMatchSlot());
            validateNext(m, m.getNextMatch(), r.nextMatchSlot());
        } else if (r.nextMatchSlot() != null)
            throw new IllegalArgumentException("Next slot requires next match");
        return dto(matches.saveAndFlush(m));
    }

    @Transactional
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public MatchDto schedule(Long id, MatchScheduleRequest r) {
        Match m = locked(id);
        validateSchedule(m, r);
        m.setCourt(required(Court.class, r.courtId()));
        m.setScheduledStartAt(r.startAt());
        m.setScheduledEndAt(r.endAt());
        m.setStatus("SCHEDULED");
        return dto(m);
    }

    private void validateSchedule(Match m, MatchScheduleRequest r) {
        if (m.getTournament() != null
                && ("CANCELLED".equals(m.getTournament().getStatus())
                        || "COMPLETED".equals(m.getTournament().getStatus())))
            throw new ConflictException("TOURNAMENT_NOT_ONGOING");
        if (!Set.of("CREATED", "SCHEDULED").contains(m.getStatus()))
            throw new ConflictException("Cannot reschedule started match");
        if (r.startAt() == null || r.endAt() == null || !r.endAt().isAfter(r.startAt()))
            throw new IllegalArgumentException("Invalid schedule range");
        MatchSchedulePolicy policy = scheduling.getIfAvailable();
        if (policy == null)
            throw new ConflictException(
                    "Match scheduling/booking occupancy integration is not available");
        Court court = required(Court.class, r.courtId());
        if (!court.getSport().getId().equals(m.getTournament().getSport().getId()))
            throw new IllegalArgumentException("Court sport mismatch");
        policy.validateAndLock(m, r);
    }

    private Match locked(Long id) {
        Match match =
                matches.findLockedById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        em.refresh(match, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return match;
    }

    private <T> T required(Class<T> type, Long id) {
        if (id == null)
            throw new IllegalArgumentException("Missing " + type.getSimpleName() + " ID");
        T value = em.find(type, id);
        if (value == null) throw new ResourceNotFoundException(type.getSimpleName() + " not found");
        return value;
    }

    MatchDto dto(Match m) {
        var a = m.getTeam1TournamentTeam();
        var b = m.getTeam2TournamentTeam();
        return new MatchDto(
                m.getId(),
                m.getTournament().getId(),
                m.getTournament().getName(),
                m.getRound().getId(),
                m.getRound().getName(),
                a == null ? null : a.getId(),
                a == null ? null : a.getTeam().getName(),
                b == null ? null : b.getId(),
                b == null ? null : b.getTeam().getName(),
                m.getTeam1Score(),
                m.getTeam2Score(),
                m.getWinnerTournamentTeam() == null ? null : m.getWinnerTournamentTeam().getId(),
                m.getNextMatch() == null ? null : m.getNextMatch().getId(),
                m.getNextMatchSlot(),
                TournamentOperationsService.effectiveMatchStatus(
                        m.getTournament().getStatus(), m.getStatus()),
                m.getScheduledStartAt(),
                m.getScheduledEndAt(),
                m.getActualStartAt(),
                m.getActualEndAt(),
                m.getResultEnteredBy() == null ? null : m.getResultEnteredBy().getId(),
                m.getResultEnteredAt(),
                m.getRatingProcessedAt(),
                m.getMatchNumber(),
                m.getCourt() == null ? null : m.getCourt().getId());
    }
}
