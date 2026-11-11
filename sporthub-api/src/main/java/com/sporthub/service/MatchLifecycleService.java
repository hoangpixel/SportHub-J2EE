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
import org.springframework.transaction.annotation.Isolation;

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
    private final RankSeasonRepository seasons;
    private final ObjectProvider<SeasonMatchIntegration> seasonIntegration;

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

    @Transactional(isolation=Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto start(Long id) {
        var access = coordinatedMatch(id);Match m=access.match();
        if (!"SCHEDULED".equals(m.getStatus())) throw new ConflictException("Match must be SCHEDULED");
        teams(m);
        if (m.getCourt() == null || m.getScheduledStartAt() == null || m.getScheduledEndAt() == null
            || !m.getScheduledEndAt().isAfter(m.getScheduledStartAt())) throw new ConflictException("Match is not scheduled completely");
        if(!m.getCourt().getSport().getId().equals(m.getTournament().getSport().getId()))throw new ConflictException("Tournament/court sport changed after scheduling");
        var integration=seasonIntegration.getIfAvailable();
        LocalDateTime admittedAt=integration==null?null:integration.start(m,access.managed());
        m.setStatus("IN_PROGRESS"); m.setActualStartAt(admittedAt==null?LocalDateTime.now():admittedAt);
        return dto(m);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto complete(Long id, MatchResultRequest request, String username) {
        var access=coordinatedMatch(id);Match m=access.match();
        if (!"IN_PROGRESS".equals(m.getStatus()) || m.getRatingProcessedAt() != null || m.getResultEnteredAt() != null)
            throw new ConflictException("Match result has already been recorded or match is not IN_PROGRESS");
        teams(m);
        if (request.team1Score() == null || request.team2Score() == null || request.team1Score() < 0 || request.team2Score() < 0
            || request.team1Score().equals(request.team2Score())) throw new IllegalArgumentException("Non-negative, non-draw scores required");
        List<Long> a = players(request.team1PlayerIds(), m.getTeam1TournamentTeam(), m.getTournament());
        List<Long> b = players(request.team2PlayerIds(), m.getTeam2TournamentTeam(), m.getTournament());
        Set<Long> all = new TreeSet<>(a);
        for (Long player : b) if (!all.add(player)) throw new IllegalArgumentException("Player cannot play on both teams");
        var integration=seasonIntegration.getIfAvailable();
        RankSeason season=integration==null?null:integration.prepareResult(m,access.managed());
        LocalDateTime now = season==null?LocalDateTime.now():integration.now();
        if(season!=null&&now.isBefore(m.getActualStartAt()))throw new ConflictException("Result clock is before START");
        boolean aWins = request.team1Score() > request.team2Score();
        TournamentTeam winner = aWins ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam();
        advance(m, winner);
        m.setTeam1Score(request.team1Score()); m.setTeam2Score(request.team2Score()); m.setWinnerTournamentTeam(winner);
        m.setStatus("COMPLETED"); m.setActualEndAt(now); m.setResultEnteredAt(now);
        m.setResultEnteredBy(users.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Recorder not found")));
        if (Boolean.TRUE.equals(m.getTournament().getRanked())) {
            Map<Long, UserSportRank> current = new LinkedHashMap<>();
            // All matches acquire user locks in the same order, including first-ever rank rows.
            for (Long player : all) current.put(player, ranks.lockOrCreate(player, m.getTournament().getSport().getId()));
            double avgA = a.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            double avgB = b.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            int deltaA = elo.delta(avgA, avgB, aWins), deltaB = elo.delta(avgB, avgA, !aWins);
            for (Long player : all) {
                boolean sideA = a.contains(player), won = sideA == aWins;
                UserSportRank rank = current.get(player);
                int before = rank.getRatingPoints(), after = Math.max(0, Math.addExact(before, sideA ? deltaA : deltaB));
                String tierBefore = elo.tier(before), tierAfter = elo.tier(after);
                rank.setRatingPoints(after); rank.setRankTier(tierAfter); rank.setRankedMatches(rank.getRankedMatches() + 1);
                if (won) rank.setWins(rank.getWins() + 1); else rank.setLosses(rank.getLosses() + 1);
                history.recordParticipant(new RecordMatchParticipantRequest(m.getId(), player,
                    (sideA ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam()).getId(), won ? MatchResult.WIN : MatchResult.LOSS,
                    before, after - before, after, tierBefore, tierAfter));
            }
            m.setRatingProcessedAt(now);
            if(season!=null)integration.receipt(m,season,a,b,now);
        }
        return dto(m);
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

    private void teams(Match m) {
        if (!"SINGLE_ELIMINATION".equals(m.getTournament().getBracketType())) throw new ConflictException("Unsupported bracket format");
        if (m.getTeam1TournamentTeam() == null || m.getTeam2TournamentTeam() == null
            || m.getTeam1TournamentTeam().getId().equals(m.getTeam2TournamentTeam().getId())) throw new ConflictException("Two distinct teams required");
        validateTeam(m.getTeam1TournamentTeam(), m.getTournament()); validateTeam(m.getTeam2TournamentTeam(), m.getTournament());
    }
    private void validateTeam(TournamentTeam team, Tournament tournament) {
        if (!team.getTournament().getId().equals(tournament.getId()) || !team.getTeam().getSport().getId().equals(tournament.getSport().getId()) || !"APPROVED".equals(team.getRegistrationStatus()))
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
    // Result/start acquire Sport before Season/Match/User/Rank, never after a Match lock.
    // Until Phase 3B binds results, a sport that has entered Seasons cannot accept legacy rated writes.
    private record MatchAccess(Match match,List<RankSeason> managed) {}
    private MatchAccess coordinatedMatch(Long id) {
        Long sportId = matches.findSportId(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        Long tournamentId=matches.findTournamentId(id).orElseThrow(()->new ResourceNotFoundException("Match not found"));
        ranks.lockSport(sportId);
        var managed=seasons.findManagedForUpdate(sportId);for(var s:managed)em.refresh(s,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        // Parent read lock BEFORE Match: block tournament sport/ranked mutation during admission/result.
        var tournament=em.find(Tournament.class,tournamentId,jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        if(tournament==null)throw new ResourceNotFoundException("Tournament not found");em.refresh(tournament,jakarta.persistence.LockModeType.PESSIMISTIC_READ);
        if(!sportId.equals(tournament.getSport().getId()))throw new ConflictException("Tournament sport changed; retry");
        Match m = locked(id);
        if (!tournamentId.equals(m.getTournament().getId())||!sportId.equals(m.getTournament().getSport().getId())) throw new ConflictException("Match sport changed; retry");
        if (seasonIntegration.getIfAvailable()==null&&(m.getRankSeason()!=null||!managed.isEmpty()&&Boolean.TRUE.equals(m.getTournament().getRanked())))
            throw new ConflictException("Season-aware Match start/result binding is not enabled (Phase 3B)");
        return new MatchAccess(m,managed);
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
