package com.sporthub.service;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.MatchDto;
import com.sporthub.dto.response.CompetitiveMatchScore;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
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
    private final TournamentRepository tournaments;
    private final TournamentKnockoutService knockout;
    private final CompetitiveScoreCodec competitiveScores;
    private final RankSeasonLifecycleService seasons;
    private final JdbcTemplate jdbc;
    private final ContractScope contracts;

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

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto start(Long id) {
        return startInternal(id, null);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto startWithRoster(Long id, List<Long> userIds) {
        if (userIds == null || userIds.size() < 2 || userIds.size() > 200
            || new HashSet<>(userIds).size() != userIds.size() || userIds.stream().anyMatch(user -> user == null || user <= 0)) {
            throw new IllegalArgumentException("Chọn thành viên thi đấu khác nhau cho cả hai đội.");
        }
        return startInternal(id, userIds);
    }

    private MatchDto startInternal(Long id, List<Long> selected) {
        long sportId = lockMatchSport(id);
        Match m = locked(id);
        requireMatchScope(id);
        if (!"SCHEDULED".equals(m.getStatus())) throw new ConflictException("Match must be SCHEDULED");
        teams(m);
        if (m.getCourt() == null || m.getScheduledStartAt() == null || m.getScheduledEndAt() == null
            || !m.getScheduledEndAt().isAfter(m.getScheduledStartAt())) throw new ConflictException("Match is not scheduled completely");
        if (Boolean.TRUE.equals(m.getTournament().getRanked())) {
            m.setRankSeasonId(seasons.admission(sportId));
            if (selected != null && m.getRankSeasonId() == null) {
                throw new ConflictException("Trận xếp hạng cần một mùa đang hoạt động.");
            }
            if (m.getRankSeasonId() != null) {
                if (selected == null) throw new ConflictException("Chọn đội hình trước khi bắt đầu trận xếp hạng theo mùa.");
                m.setRankSeasonVersion(seasons.get(m.getRankSeasonId()).version());
            }
        }
        if (selected != null) {
            var tournament = m.getTournament();
            if (!"ONGOING".equals(tournament.getStatus())) {
                throw new ConflictException("Chỉ bắt đầu trận khi giải đang thi đấu.");
            }
            var home = m.getTeam1TournamentTeam();
            var away = m.getTeam2TournamentTeam();
            var homeRoster = new HashSet<>(rosters.rosterUserIds(home.getId()));
            var awayRoster = new HashSet<>(rosters.rosterUserIds(away.getId()));
            var left = selected.stream().filter(homeRoster::contains).toList();
            var right = selected.stream().filter(awayRoster::contains).toList();
            if (left.size() + right.size() != selected.size() || left.stream().anyMatch(awayRoster::contains)) {
                throw new IllegalArgumentException("Thành viên không thuộc đội hình đã duyệt của trận.");
            }
            players(left, home, tournament);
            players(right, away, tournament);
            for (Long userId : selected.stream().sorted().toList()) {
                users.findLockedById(userId).filter(user -> user.getStatus() == com.sporthub.enums.UserStatus.ACTIVE)
                    .orElseThrow(() -> new ConflictException("Thành viên không hoạt động."));
                jdbc.update("INSERT INTO match_start_roster(match_id,user_id,tournament_team_id) VALUES (?,?,?)",
                    id, userId, homeRoster.contains(userId) ? home.getId() : away.getId());
            }
            m.setStartRosterLocked(true);
            if (m.getRankSeasonId() != null) {
                for (Long userId : selected.stream().sorted().toList()) ranks.lockOrCreate(userId, sportId);
            }
        }
        m.setStatus("IN_PROGRESS"); m.setActualStartAt(LocalDateTime.now());
        return dto(m);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public StartRoster startRoster(Long id) {
        var m = matches.findById(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        requireMatchScope(id);
        List<RosterPlayer> players = new ArrayList<>();
        for (var team : new TournamentTeam[] {m.getTeam1TournamentTeam(), m.getTeam2TournamentTeam()}) {
            if (team == null) continue;
            for (Long userId : rosters.rosterUserIds(team.getId())) {
                boolean active = users.findById(userId).filter(user -> user.getStatus() == com.sporthub.enums.UserStatus.ACTIVE).isPresent();
                players.add(new RosterPlayer(userId, team.getId(), active));
            }
        }
        var selected = jdbc.queryForList("SELECT user_id FROM match_start_roster WHERE match_id=? ORDER BY user_id",
            Long.class, id);
        return new StartRoster(id, m.getTournament().getId(), m.getStatus(), m.getTournament().getStatus(),
            m.getTeam1TournamentTeam() == null ? null : m.getTeam1TournamentTeam().getId(),
            m.getTeam2TournamentTeam() == null ? null : m.getTeam2TournamentTeam().getId(), selected, players);
    }

    public record RosterPlayer(long userId, long tournamentTeamId, boolean eligible) {}
    public record StartRoster(long matchId, long tournamentId, String status, String tournamentStatus,
                              Long team1Id, Long team2Id, List<Long> selectedUserIds, List<RosterPlayer> players) {}

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto completeWithStartRoster(Long id, Integer home, Integer away,
        Integer penaltiesHome, Integer penaltiesAway, CompetitiveMatchScore.Cards homeCards,
        CompetitiveMatchScore.Cards awayCards, Long claimedWinner, String username) {
        var match = matches.findById(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        if (!match.isStartRosterLocked()) {
            throw new ConflictException("Trận chưa chốt đội hình lúc bắt đầu.");
        }
        return completeInternal(id, new MatchResultRequest(home, away,
            selectedPlayers(id, match.getTeam1TournamentTeam().getId()), selectedPlayers(id, match.getTeam2TournamentTeam().getId()),
            penaltiesHome, penaltiesAway, homeCards, awayCards), claimedWinner, username);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public void recordAdministrativeResult(long id, String kind, long forfeitingId, String reason,
                                           Long claimedWinner, String username) {
        if (!Set.of("WALKOVER", "FORFEIT").contains(kind) || reason == null
            || reason.isBlank() || reason.length() > 500) {
            throw new IllegalArgumentException("Kết quả bỏ cuộc cần đội và lý do hợp lệ.");
        }
        long sportId = lockMatchSport(id);
        lockMatchTournament(id);
        Match match = locked(id);
        requireMatchScope(id);
        teams(match);
        var home = match.getTeam1TournamentTeam();
        var away = match.getTeam2TournamentTeam();
        if (!home.getId().equals(forfeitingId) && !away.getId().equals(forfeitingId)) {
            throw new IllegalArgumentException("Đội bỏ cuộc phải là một trong hai đội của trận.");
        }
        var loser = home.getId().equals(forfeitingId) ? home : away;
        var winner = loser == home ? away : home;
        if (claimedWinner != null && !winner.getId().equals(claimedWinner)) {
            throw new ConflictException("Đội thắng không đúng với đội đã bỏ cuộc.");
        }
        if ("COMPLETED".equals(match.getStatus())) {
            if (kind.equals(match.getResultKind()) && reason.strip().equals(match.getResultReason())
                && Objects.equals(match.getForfeitingTeamId(), forfeitingId)) return;
            throw new ConflictException("Trận đã có kết quả.");
        }
        boolean walkover = "WALKOVER".equals(kind);
        String tournamentStatus = match.getTournament().getStatus();
        if (!"ONGOING".equals(tournamentStatus) && (walkover || !"PAUSED".equals(tournamentStatus))) {
            throw new ConflictException("Giải chưa ở trạng thái cho phép ghi kết quả.");
        }
        if (walkover) {
            if (!"SCHEDULED".equals(match.getStatus()) || match.getActualStartAt() != null || match.isStartRosterLocked()
                || match.getRankSeasonId() != null || rosters.rosterUserIds(home.getId()).isEmpty()
                || rosters.rosterUserIds(away.getId()).isEmpty()) {
                throw new ConflictException("Chỉ xử lý bỏ cuộc trước trận khi hai đội có đội hình đã duyệt và trận chưa bắt đầu.");
            }
        } else {
            if (!"IN_PROGRESS".equals(match.getStatus()) || match.getActualStartAt() == null || !match.isStartRosterLocked()) {
                throw new ConflictException("Chỉ xử lý bỏ cuộc trong trận sau khi chốt đội hình và bắt đầu.");
            }
            boolean ranked = Boolean.TRUE.equals(match.getTournament().getRanked());
            if (ranked) {
                seasons.validateResult(sportId, match.getRankSeasonId());
                if (match.getRankSeasonId() != null) {
                    match.setResultSequence(seasons.allocateResultSequence(sportId, match.getRankSeasonId(), match.getRankSeasonVersion()));
                }
            }
            for (var team : List.of(home, away)) {
                for (Long userId : players(selectedPlayers(id, team.getId()), team, match.getTournament())) {
                    var rank = ranked ? ranks.getRank(userId, sportId) : null;
                    history.recordParticipant(new RecordMatchParticipantRequest(id, userId, team.getId(), MatchResult.FORFEIT,
                        rank == null ? null : rank.ratingPoints(), 0, rank == null ? null : rank.ratingPoints(),
                        rank == null ? null : rank.rankTier(), rank == null ? null : rank.rankTier()));
                }
            }
        }
        advance(match, match.getNextMatch(), match.getNextMatchSlot(), winner);
        advance(match, match.getLoserNextMatch(), match.getLoserNextMatchSlot(), loser);
        match.setWinnerTournamentTeam(winner);
        match.setTeam1Score(null);
        match.setTeam2Score(null);
        match.setResultKind(kind);
        match.setForfeitingTeamId(forfeitingId);
        match.setResultReason(reason.strip());
        match.setRatingPolicy("ADMIN_NO_RATING_V1");
        match.setStatus("COMPLETED");
        match.setActualEndAt(LocalDateTime.now());
        match.setResultEnteredAt(match.getActualEndAt());
        match.setResultEnteredBy(users.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Recorder not found")));
        updateGroups(match);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto complete(Long id, MatchResultRequest request, String username) {
        return completeInternal(id, request, null, username);
    }

    private MatchDto completeInternal(Long id, MatchResultRequest request, Long claimedWinner, String username) {
        long sportId = lockMatchSport(id);
        lockMatchTournament(id);
        Match m = locked(id);
        requireMatchScope(id);
        if (!"IN_PROGRESS".equals(m.getStatus()) || m.getRatingProcessedAt() != null || m.getResultEnteredAt() != null)
            throw new ConflictException("Match result has already been recorded or match is not IN_PROGRESS");
        if (Boolean.TRUE.equals(m.getTournament().getRanked())) {
            seasons.validateResult(sportId, m.getRankSeasonId());
        }
        teams(m);
        if (request.team1Score() == null || request.team2Score() == null || request.team1Score() < 0 || request.team2Score() < 0)
            throw new IllegalArgumentException("Non-negative scores required");
        boolean draw = request.team1Score().equals(request.team2Score());
        boolean group = m.getRound().getGroupName() != null;
        Integer penaltiesHome = request.penaltiesHome();
        Integer penaltiesAway = request.penaltiesAway();
        boolean penaltiesProvided = penaltiesHome != null || penaltiesAway != null;
        boolean cardsProvided = request.homeCards() != null || request.awayCards() != null;
        if (cardsProvided && !group) {
            throw new IllegalArgumentException("Thẻ phạt chỉ dùng để xếp hạng vòng bảng.");
        }
        if (penaltiesProvided && (group || !draw)) {
            throw new IllegalArgumentException("Chỉ nhập luân lưu khi trận loại trực tiếp hòa.");
        }
        if (!group && draw && (penaltiesHome == null || penaltiesAway == null || penaltiesHome < 0
            || penaltiesAway < 0 || penaltiesHome.equals(penaltiesAway))) {
            throw new IllegalArgumentException("Trận loại trực tiếp hòa cần kết quả luân lưu phân thắng bại.");
        }
        List<Long> a = players(request.team1PlayerIds(), m.getTeam1TournamentTeam(), m.getTournament());
        List<Long> b = players(request.team2PlayerIds(), m.getTeam2TournamentTeam(), m.getTournament());
        if (m.isStartRosterLocked() && (!new HashSet<>(a).equals(new HashSet<>(selectedPlayers(id, m.getTeam1TournamentTeam().getId())))
            || !new HashSet<>(b).equals(new HashSet<>(selectedPlayers(id, m.getTeam2TournamentTeam().getId()))))) {
            throw new ConflictException("Kết quả phải dùng đúng đội hình đã chọn khi bắt đầu trận.");
        }
        Set<Long> all = new TreeSet<>(a);
        for (Long player : b) if (!all.add(player)) throw new IllegalArgumentException("Player cannot play on both teams");
        boolean aWins = draw ? !group && penaltiesHome > penaltiesAway : request.team1Score() > request.team2Score();
        TournamentTeam winner = draw && group ? null : aWins ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam();
        if (claimedWinner != null && (winner == null || !winner.getId().equals(claimedWinner))) {
            throw new ConflictException("Đội thắng không khớp với kết quả trận.");
        }
        if (winner != null) {
            advance(m, m.getNextMatch(), m.getNextMatchSlot(), winner);
            TournamentTeam loser = aWins ? m.getTeam2TournamentTeam() : m.getTeam1TournamentTeam();
            advance(m, m.getLoserNextMatch(), m.getLoserNextMatchSlot(), loser);
        }
        LocalDateTime now = LocalDateTime.now();
        m.setTeam1Score(request.team1Score()); m.setTeam2Score(request.team2Score()); m.setWinnerTournamentTeam(winner);
        m.setResultKind(draw ? group ? "DRAW" : "DRAW_WITH_TIEBREAK" : "NORMAL_WIN_LOSS");
        if (cardsProvided || penaltiesProvided) {
            m.setCompetitiveScore(competitiveScores.write(
                new CompetitiveMatchScore(penaltiesHome, penaltiesAway, request.homeCards(), request.awayCards())));
        }
        m.setStatus("COMPLETED"); m.setActualEndAt(now); m.setResultEnteredAt(now);
        m.setResultEnteredBy(users.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("Recorder not found")));
        if (Boolean.TRUE.equals(m.getTournament().getRanked())) {
            Map<Long, UserSportRank> current = new LinkedHashMap<>();
            // All matches acquire user locks in the same order, including first-ever rank rows.
            for (Long player : all) current.put(player, ranks.lockOrCreate(player, m.getTournament().getSport().getId()));
            double avgA = a.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            double avgB = b.stream().mapToInt(p -> current.get(p).getRatingPoints()).average().orElseThrow();
            double scoreA = draw ? 0.5 : aWins ? 1.0 : 0.0;
            int deltaA = elo.delta(avgA, avgB, scoreA), deltaB = elo.delta(avgB, avgA, 1.0 - scoreA);
            for (Long player : all) {
                boolean sideA = a.contains(player), won = sideA == aWins;
                UserSportRank rank = current.get(player);
                int before = rank.getRatingPoints(), after = Math.max(0, Math.addExact(before, sideA ? deltaA : deltaB));
                String tierBefore = elo.tier(before), tierAfter = elo.tier(after);
                rank.setRatingPoints(after); rank.setRankTier(tierAfter); rank.setRankedMatches(rank.getRankedMatches() + 1);
                if (draw) rank.setDraws(rank.getDraws() + 1);
                else if (won) rank.setWins(rank.getWins() + 1);
                else rank.setLosses(rank.getLosses() + 1);
                history.recordParticipant(new RecordMatchParticipantRequest(m.getId(), player,
                    (sideA ? m.getTeam1TournamentTeam() : m.getTeam2TournamentTeam()).getId(),
                    draw ? MatchResult.DRAW : won ? MatchResult.WIN : MatchResult.LOSS,
                    before, after - before, after, tierBefore, tierAfter));
            }
            m.setRatingProcessedAt(now);
            if (m.getRankSeasonId() != null) {
                m.setResultSequence(seasons.allocateResultSequence(sportId, m.getRankSeasonId(), m.getRankSeasonVersion()));
                m.setRatingPolicy("TEAM_ELO_V1");
            }
        }
        updateGroups(m);
        return dto(m);
    }

    private void lockMatchTournament(long id) {
        long tournamentId = matches.findTournamentId(id)
            .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        tournaments.findForUpdate(tournamentId)
            .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private void updateGroups(Match match) {
        if (match.getRound().getGroupName() != null) {
            em.flush();
            knockout.advanceGroups(match.getTournament());
        }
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

    private List<Long> selectedPlayers(long matchId, long teamId) {
        return jdbc.queryForList("""
            SELECT user_id FROM match_start_roster WHERE match_id=? AND tournament_team_id=? ORDER BY user_id
            """, Long.class, matchId, teamId);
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

    private void advance(Match m, Match target, String slot, TournamentTeam advancingTeam) {
        if (target == null) {
            if (slot != null) throw new ConflictException("Next match slot without next match");
            return;
        }
        // Validate forward-only before acquiring the target lock: no backwards/cyclic bracket locks.
        validateNext(m, target, slot);
        target = locked(target.getId());
        validateNext(m, target, slot);
        if (!Set.of("CREATED", "SCHEDULED").contains(target.getStatus())) throw new ConflictException("Next match is already started");
        boolean first = "TEAM1".equals(slot);
        if ((first ? target.getTeam1TournamentTeam() : target.getTeam2TournamentTeam()) != null)
            throw new ConflictException("Next match slot is occupied");
        TournamentTeam other = first ? target.getTeam2TournamentTeam() : target.getTeam1TournamentTeam();
        if (other != null && other.getId().equals(advancingTeam.getId())) throw new ConflictException("Team already occupies opposite slot");
        if (first) target.setTeam1TournamentTeam(advancingTeam); else target.setTeam2TournamentTeam(advancingTeam);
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
        m.setRound(required(TournamentRound.class, r.roundId())); m.setMatchNumber(r.matchNumber());
        m.setStatus(m.getRound().getGroupName() == null ? "CREATED" : "SCHEDULED");
        if (!m.getRound().getTournament().getId().equals(m.getTournament().getId())) throw new IllegalArgumentException("Round belongs to another tournament");
        if (r.team1TournamentTeamId() != null) { m.setTeam1TournamentTeam(required(TournamentTeam.class, r.team1TournamentTeamId())); validateTeam(m.getTeam1TournamentTeam(), m.getTournament()); }
        if (r.team2TournamentTeamId() != null) { m.setTeam2TournamentTeam(required(TournamentTeam.class, r.team2TournamentTeamId())); validateTeam(m.getTeam2TournamentTeam(), m.getTournament()); }
        if (r.team1TournamentTeamId() != null && r.team1TournamentTeamId().equals(r.team2TournamentTeamId())) throw new IllegalArgumentException("Duplicate team");
        if (r.nextMatchId() != null) { m.setNextMatch(required(Match.class, r.nextMatchId())); m.setNextMatchSlot(r.nextMatchSlot()); validateNext(m, m.getNextMatch(), r.nextMatchSlot()); }
        else if (r.nextMatchSlot() != null) throw new IllegalArgumentException("Next slot requires next match");
        return dto(matches.saveAndFlush(m));
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize("hasAuthority('MANAGE_MATCHES')")
    public MatchDto schedule(Long id, MatchScheduleRequest r) {
        Match m = locked(id);
        requireMatchScope(id);
        requireCourtScope(r.courtId());
        if (!Set.of("CREATED", "SCHEDULED").contains(m.getStatus())) throw new ConflictException("Cannot reschedule started match");
        if (r.startAt() == null || r.endAt() == null || !r.endAt().isAfter(r.startAt())) {
            throw new IllegalArgumentException("Thời gian bắt đầu trận đấu phải trước thời gian kết thúc.");
        }
        MatchSchedulePolicy policy = scheduling.getIfAvailable();
        if (policy == null) throw new ConflictException("Match scheduling/booking occupancy integration is not available");
        Court court = required(Court.class, r.courtId());
        if (!court.getSport().getId().equals(m.getTournament().getSport().getId())) throw new IllegalArgumentException("Court sport mismatch");
        policy.validateAndLock(m, r);
        requireMatchScope(id);
        requireCourtScope(r.courtId());
        m.setCourt(court); m.setScheduledStartAt(r.startAt()); m.setScheduledEndAt(r.endAt()); m.setStatus("SCHEDULED"); return dto(m);
    }

    private void requireMatchScope(long id) {
        if (!contracts.matchAllowed(SecurityContextHolder.getContext().getAuthentication(), id)) {
            throw new ForbiddenException("Trận đấu ngoài phạm vi được phép.");
        }
    }

    private void requireCourtScope(Long id) {
        if (!contracts.courtAllowed(SecurityContextHolder.getContext().getAuthentication(), id)) {
            throw new ForbiddenException("Sân đích ngoài phạm vi được phép.");
        }
    }

    private Match locked(Long id) {
        Match match = matches.findLockedById(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        // A bracket target may already be initialized in this persistence context before waiting.
        em.refresh(match, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return match;
    }
    private long lockMatchSport(Long id) {
        long sportId = matches.findSportId(id).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        seasons.lockSport(sportId);
        return sportId;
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
            m.getMatchNumber(), m.getCourt() == null ? null : m.getCourt().getId(),
            competitiveScores.read(m.getCompetitiveScore()), m.getRankSeasonId());
    }
}
