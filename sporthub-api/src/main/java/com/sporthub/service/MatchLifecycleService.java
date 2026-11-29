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

@Service @RequiredArgsConstructor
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
        var paging = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by("id"));
        return (tournamentId == null ? matches.findAll(paging) : matches.findByTournament_Id(tournamentId, paging)).map(this::dto);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public List<Long> roster(Long teamId) {
        required(TournamentTeam.class, teamId); return rosters.rosterUserIds(teamId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;
    private volatile com.sporthubrank.persistence.JpaMatchSeasonCoordinator seasonCoordinator;
    private java.time.Clock legacyClock = java.time.Clock.systemDefaultZone();

    /** Explicit opt-in after schema approval; no coordinator bean is registered by this module. */
    public synchronized void configureSeasonCoordinator(com.sporthubrank.persistence.JpaMatchSeasonCoordinator coordinator) {
        if (seasonCoordinator != null && seasonCoordinator != coordinator)
            throw new IllegalStateException("Match coordinator cannot be replaced");
        coordinator.bindWriter(this);
        seasonCoordinator = Objects.requireNonNull(coordinator);
    }
    /** Explicit runtime wiring uses this exact shared proxy, preserving coordinator provenance.
     * Not an HTTP surface. Installation is owned by the disabled-by-default Season configuration,
     * rather than optional autowiring (which would create a Match/coordinator dependency cycle).
     */
    public EntityManager seasonPersistenceContext() { return em; }
    public org.springframework.transaction.PlatformTransactionManager seasonTransactionManager() { return transactionManager; }
    /** Checks the actual execution-path field, not a coordinator's registration claim. */
    public boolean usesSeasonCoordinator(com.sporthubrank.persistence.JpaMatchSeasonCoordinator candidate, EntityManager unit) {
        return seasonCoordinator == candidate && em == unit;
    }

    private <T> T matchTransaction(Long id, Collection<Long> players, boolean completion,
            java.util.function.BiFunction<Map<Long, UserSportRank>, java.time.Instant, java.util.function.Supplier<T>> action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Match writer requires its own clean transaction");
        if (seasonCoordinator == null && rosters.requiresSeasonCoordinator())
            throw new ConflictException("Coordinated Match evidence unavailable; workflow Match execution is not ready");
        if (seasonCoordinator != null) return seasonCoordinator.execute(id, players, completion, action);
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx.execute(status -> {
            Long sport = em.createQuery("select m.tournament.sport.id from Match m where m.id=:id", Long.class)
                .setParameter("id", id).getResultStream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Match not found"));
            em.find(Sport.class, sport, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            var current = new LinkedHashMap<Long, UserSportRank>();
            Boolean ranked = em.createQuery("select m.tournament.ranked from Match m where m.id=:id", Boolean.class)
                .setParameter("id", id).getSingleResult();
            if (completion && Boolean.TRUE.equals(ranked))
                for (Long user : new TreeSet<>(players)) current.put(user, ranks.lockOrCreate(user, sport));
            var result = action.apply(current, legacyClock.instant()); em.flush(); return result.get();
        });
    }

    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto start(Long id) {
        return matchTransaction(id, List.of(), false, (ignored, occurred) -> startLocked(id, occurred));
    }
    private java.util.function.Supplier<MatchDto> startLocked(Long id, java.time.Instant occurred) {
        Match m = locked(id);
        if (!"SCHEDULED".equals(m.getStatus())) throw new ConflictException("Match must be SCHEDULED");
        teams(m);
        requireTrustedRoster(m.getTeam1TournamentTeam());
        requireTrustedRoster(m.getTeam2TournamentTeam());
        if (m.getCourt() == null || m.getScheduledStartAt() == null || m.getScheduledEndAt() == null
            || !m.getScheduledEndAt().isAfter(m.getScheduledStartAt())) throw new ConflictException("Match is not scheduled completely");
        m.setStatus("IN_PROGRESS"); m.setActualStartAt(matchTime(occurred));
        return () -> dto(m);
    }

    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto complete(Long id, MatchResultRequest request, String username) {
        Objects.requireNonNull(request);
        if (request.team1PlayerIds() == null || request.team2PlayerIds() == null
                || request.team1PlayerIds().stream().anyMatch(Objects::isNull)
                || request.team2PlayerIds().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("Actual players required");
        var actual = new TreeSet<>(request.team1PlayerIds()); actual.addAll(request.team2PlayerIds());
        return matchTransaction(id, actual, true, (current, occurred) -> completeLocked(id, request, username, current, occurred));
    }
    private java.util.function.Supplier<MatchDto> completeLocked(Long id, MatchResultRequest request, String username,
            Map<Long, UserSportRank> current, java.time.Instant occurred) {
        Match m = locked(id);
        if (!"IN_PROGRESS".equals(m.getStatus()) || m.getRatingProcessedAt() != null || m.getResultEnteredAt() != null)
            throw new ConflictException("Match result has already been recorded or match is not IN_PROGRESS");
        teams(m);
        if (request.team1Score() == null || request.team2Score() == null || request.team1Score() < 0 || request.team2Score() < 0
            || request.team1Score().equals(request.team2Score())) throw new IllegalArgumentException("Non-negative, non-draw scores required");
        List<Long> a = players(request.team1PlayerIds(), m.getTeam1TournamentTeam(), m.getTournament());
        List<Long> b = players(request.team2PlayerIds(), m.getTeam2TournamentTeam(), m.getTournament());
        Set<Long> all = new TreeSet<>(a);
        for (Long player : b) if (!all.add(player)) throw new IllegalArgumentException("Player cannot play on both teams");
        boolean aWins = request.team1Score() > request.team2Score();
        TournamentTeam winner = aWins ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam();
        advance(m, winner);
        LocalDateTime now = matchTime(occurred);
        m.setTeam1Score(request.team1Score()); m.setTeam2Score(request.team2Score()); m.setWinnerTournamentTeam(winner);
        m.setStatus("COMPLETED"); m.setActualEndAt(now); m.setResultEnteredAt(now);
        m.setResultEnteredBy(users.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Recorder not found")));
        if (Boolean.TRUE.equals(m.getTournament().getRanked())) {
            if (!current.keySet().equals(all)) throw new ConflictException("Locked actual-player inventory changed");
            boolean seasonBound = seasonCoordinator != null && seasonCoordinator.isSeasonBound(id);
            double avgA = a.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            double avgB = b.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            int deltaA = elo.delta(avgA, avgB, aWins), deltaB = elo.delta(avgB, avgA, !aWins);
            for (Long player : all) {
                boolean sideA = a.contains(player), won = sideA == aWins;
                UserSportRank rank = current.get(player);
                int before = rank.getRatingPoints(), after = Math.addExact(before, sideA ? deltaA : deltaB);
                // Retain legacy non-Season behavior until that separate contract is migrated.
                if (!seasonBound) after = Math.max(0, after);
                String tierBefore = elo.tier(before), tierAfter = elo.tier(after);
                rank.setRatingPoints(after); rank.setRankTier(tierAfter); rank.setRankedMatches(Math.addExact(rank.getRankedMatches(), 1));
                if (won) rank.setWins(Math.addExact(rank.getWins(), 1)); else rank.setLosses(Math.addExact(rank.getLosses(), 1));
                history.recordParticipant(new RecordMatchParticipantRequest(m.getId(), player,
                    (sideA ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam()).getId(), won ? MatchResult.WIN : MatchResult.LOSS,
                    before, after - before, after, tierBefore, tierAfter));
            }
            m.setRatingProcessedAt(now);
        }
        return () -> dto(m);
    }

    private void requireTrustedRoster(TournamentTeam entry) {
        List<Long> approved=rosters.rosterUserIds(entry.getId());
        if(approved==null||approved.isEmpty()||new HashSet<>(approved).size()!=approved.size())
            throw new ConflictException("Complete trusted tournament roster required");
    }
    private List<Long> players(List<Long> ids, TournamentTeam team, Tournament tournament) {
        if (ids == null || ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(Objects::isNull)
            || new HashSet<>(ids).size() != ids.size()) throw new IllegalArgumentException("Unique actual players required");
        if (!new HashSet<>(rosters.rosterUserIds(team.getId())).containsAll(ids)) throw new IllegalArgumentException("Player is outside approved tournament roster");
        // maxPlayersPerTeam includes substitutes; require the documented minimum on court.
        if (tournament.getMinPlayersPerTeam() != null && ids.size() < tournament.getMinPlayersPerTeam()
            || tournament.getMaxPlayersPerTeam() != null && ids.size() > tournament.getMaxPlayersPerTeam())
            throw new IllegalArgumentException("Actual player count is outside tournament limits");
        return ids;
    }
    private LocalDateTime matchTime(java.time.Instant occurred) {
        return LocalDateTime.ofInstant(occurred, seasonCoordinator == null ? legacyClock.getZone() : java.time.ZoneOffset.UTC);
    }

    private void teams(Match m) {
        if (!"SINGLE_ELIMINATION".equals(m.getTournament().getBracketType())) throw new ConflictException("Unsupported bracket format");
        if (m.getTeam1TournamentTeam() == null || m.getTeam2TournamentTeam() == null
            || m.getTeam1TournamentTeam().getId().equals(m.getTeam2TournamentTeam().getId())) throw new ConflictException("Two distinct teams required");
        validateTeam(m.getTeam1TournamentTeam(), m.getTournament()); validateTeam(m.getTeam2TournamentTeam(), m.getTournament());
    }
    private void validateTeam(TournamentTeam team, Tournament tournament) {
        if (!team.getTournament().getId().equals(tournament.getId()) || !"APPROVED".equals(team.getRegistrationStatus()))
            throw new ConflictException("Match teams must be approved in the same tournament");
    }

    private void advance(Match m, TournamentTeam winner) {
        if (m.getNextMatch() == null) {
            if (m.getNextMatchSlot() != null) throw new ConflictException("Next match slot without next match");
            return;
        }
        // Validate forward-only before acquiring the target lock: no backwards/cyclic bracket locks.
        Match target = m.getNextMatch();
        validateNext(m, target, m.getNextMatchSlot());
        target = locked(target.getId());
        validateNext(m, target, m.getNextMatchSlot());
        if (!Set.of("CREATED", "SCHEDULED").contains(target.getStatus())) throw new ConflictException("Next match is already started");
        boolean first = "TEAM1".equals(m.getNextMatchSlot());
        if ((first ? target.getTeam1TournamentTeam() : target.getTeam2TournamentTeam()) != null)
            throw new ConflictException("Next match slot is occupied");
        TournamentTeam other = first ? target.getTeam2TournamentTeam() : target.getTeam1TournamentTeam();
        if (other != null && other.getId().equals(winner.getId())) throw new ConflictException("Winner already occupies opposite slot");
        if (first) target.setTeam1TournamentTeam(winner); else target.setTeam2TournamentTeam(winner);
    }

    private void validateNext(Match source, Match target, String slot) {
        if (!Set.of("TEAM1", "TEAM2").contains(slot == null ? "" : slot)
            || !source.getTournament().getId().equals(target.getTournament().getId())
            || target.getRound().getRoundNumber() <= source.getRound().getRoundNumber())
            throw new ConflictException("Invalid forward bracket relation");
    }

    // Called by Huy's authorized bracket service, never generates rounds or chooses seed pairings.
    @Transactional
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public MatchDto create(MatchCreationRequest r) {
        if (r.matchNumber() < 1) throw new IllegalArgumentException("Positive match number required");
        Match m = new Match(); m.setTournament(required(Tournament.class, r.tournamentId()));
        m.setRound(required(TournamentRound.class, r.roundId())); m.setMatchNumber(r.matchNumber()); m.setStatus("CREATED");
        if (!m.getRound().getTournament().getId().equals(m.getTournament().getId())) throw new IllegalArgumentException("Round belongs to another tournament");
        if (r.team1TournamentTeamId() != null) { m.setTeam1TournamentTeam(required(TournamentTeam.class, r.team1TournamentTeamId())); validateTeam(m.getTeam1TournamentTeam(), m.getTournament()); }
        if (r.team2TournamentTeamId() != null) { m.setTeam2TournamentTeam(required(TournamentTeam.class, r.team2TournamentTeamId())); validateTeam(m.getTeam2TournamentTeam(), m.getTournament()); }
        if (r.team1TournamentTeamId() != null && r.team1TournamentTeamId().equals(r.team2TournamentTeamId())) throw new IllegalArgumentException("Duplicate team");
        if (r.nextMatchId() != null) { m.setNextMatch(required(Match.class, r.nextMatchId())); m.setNextMatchSlot(r.nextMatchSlot()); validateNext(m, m.getNextMatch(), r.nextMatchSlot()); }
        else if (r.nextMatchSlot() != null) throw new IllegalArgumentException("Next slot requires next match");
        return dto(matches.saveAndFlush(m));
    }

    @Transactional
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public MatchDto schedule(Long id, MatchScheduleRequest r) {
        Match m = locked(id);
        if (!Set.of("CREATED", "SCHEDULED").contains(m.getStatus())) throw new ConflictException("Cannot reschedule started match");
        if (r.startAt() == null || r.endAt() == null || !r.endAt().isAfter(r.startAt())) throw new IllegalArgumentException("Invalid schedule range");
        MatchSchedulePolicy policy = scheduling.getIfAvailable();
        if (policy == null) throw new ConflictException("Match scheduling/booking occupancy integration is not available");
        Court court = required(Court.class, r.courtId());
        if (!court.getSport().getId().equals(m.getTournament().getSport().getId())) throw new IllegalArgumentException("Court sport mismatch");
        policy.validateAndLock(m, r);
        m.setCourt(court); m.setScheduledStartAt(r.startAt()); m.setScheduledEndAt(r.endAt()); m.setStatus("SCHEDULED"); return dto(m);
    }

    private Match locked(Long id) {
        Match match = matches.findLockedById(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        // A bracket target may already be initialized in this persistence context before waiting.
        em.refresh(match, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return match;
    }
    private <T> T required(Class<T> type, Long id) {
        if (id == null) throw new IllegalArgumentException("Missing " + type.getSimpleName() + " ID");
        T value = em.find(type, id); if (value == null) throw new ResourceNotFoundException(type.getSimpleName() + " not found"); return value;
    }
    private MatchDto dto(Match m) {
        var a = m.getTeam1TournamentTeam(); var b = m.getTeam2TournamentTeam();
        return new MatchDto(m.getId(), m.getTournament().getId(), m.getTournament().getName(), m.getRound().getId(), m.getRound().getName(),
            a == null ? null : a.getId(), a == null ? null : a.getTeam().getName(), b == null ? null : b.getId(), b == null ? null : b.getTeam().getName(),
            m.getTeam1Score(), m.getTeam2Score(), m.getWinnerTournamentTeam() == null ? null : m.getWinnerTournamentTeam().getId(),
            m.getNextMatch() == null ? null : m.getNextMatch().getId(), m.getNextMatchSlot(), m.getStatus(), m.getScheduledStartAt(), m.getScheduledEndAt(),
            m.getActualStartAt(), m.getActualEndAt(), m.getResultEnteredBy() == null ? null : m.getResultEnteredBy().getId(), m.getResultEnteredAt(), m.getRatingProcessedAt(),
            m.getMatchNumber(), m.getCourt() == null ? null : m.getCourt().getId());
    }
}
