package com.sporthub.service;

import com.sporthub.entity.Tournament;
import com.sporthub.entity.TournamentTeam;
import com.sporthub.entity.Team;
import com.sporthub.exception.*;
import com.sporthub.repository.TournamentRepository;
import com.sporthub.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class TournamentRegistrationService {
    private final TournamentRepository tournaments;
    private final UserRepository users;
    private final RankService ranks;
    private final EloService elo;
    private final RankSeasonLifecycleService seasons;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public Registration register(
            long id, long teamId, List<Long> nominees, String username, boolean manager) {
        long sportId = tournaments.findSportId(id).orElseThrow(
                () -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
        seasons.lockSport(sportId);
        var tournament = open(id);
        SportService.requireActive(tournament.getSport());
        long actor = actor(username);
        Team team = validTeam(tournament, teamId);
        requireRepresentative(teamId, actor, manager);
        validate(teamId, nominees);
        if (count(
                        "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id=? AND team_id=?",
                        id,
                        teamId)
                > 0) {
            throw new ConflictException("Đội đã đăng ký giải.");
        }
        var entry = new TournamentTeam();
        entry.setTournament(tournament);
        entry.setTeam(team);
        em.persist(entry);
        jdbc.update("UPDATE tournament_teams SET nominated_by=? WHERE id=?", actor, entry.getId());
        nominate(entry.getId(), nominees, actor);
        return detail(id, entry.getId(), username, manager);
    }

    public Registration amend(
            long id, long entryId, List<Long> nominees, String username, boolean manager) {
        var tournament = open(id);
        var entry = entry(id, entryId);
        long actor = actor(username);
        validTeam(tournament, entry.getTeam().getId());
        requireRepresentative(entry.getTeam().getId(), actor, manager);
        pending(entry);
        validate(entry.getTeam().getId(), nominees);
        jdbc.update(
                "DELETE FROM tournament_roster_nominations WHERE tournament_team_id=?", entryId);
        nominate(entryId, nominees, actor);
        return detail(id, entryId, username, manager);
    }

    public Registration review(long id, long entryId, boolean approve, String username) {
        long sportId =
                tournaments
                        .findSportId(id)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
        seasons.lockSport(sportId);
        var tournament = open(id);
        var entry = entry(id, entryId);
        long actor = actor(username);
        pending(entry);
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (approve) {
            Long seasonId =
                    Boolean.TRUE.equals(tournament.getRanked()) ? seasons.admission(sportId) : null;
            validTeam(tournament, entry.getTeam().getId());
            long approved =
                    count(
                            "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id=? AND registration_status='APPROVED'",
                            id);
            if (tournament.getMaxTeams() == null || approved >= tournament.getMaxTeams()) {
                throw new ConflictException("Giải đã đủ số đội.");
            }
            var nominees = nominees(entryId);
            validate(entry.getTeam().getId(), nominees);
            List<Player> snapshot = new ArrayList<>();
            for (long player : nominees) {
                if (count(
                                "SELECT COUNT(*) FROM tournament_team_members WHERE tournament_id=? AND user_id=?",
                                id,
                                player)
                        > 0) {
                    throw new ConflictException("Vận động viên đã đại diện đội khác trong giải.");
                }
                var rank = ranks.getRank(player, tournament.getSport().getId());
                if (!elo.tier(rank.ratingPoints()).equals(rank.rankTier())) {
                    throw new ConflictException(
                            "Hạng và điểm xếp hạng của thành viên không nhất quán.");
                }
                snapshot.add(new Player(player, rank.ratingPoints(), rank.rankTier(), seasonId));
            }
            for (Player player : snapshot) {
                jdbc.update(
                        """
                    INSERT INTO tournament_team_members(tournament_team_id,tournament_id,user_id,rating_points_snapshot,rank_tier_snapshot,registered_at,rank_season_id)
                    VALUES (?,?,?,?,?,?,?)
                    """,
                        entryId,
                        id,
                        player.userId(),
                        player.ratingPointsSnapshot(),
                        player.rankTierSnapshot(),
                        now,
                        seasonId);
            }
            entry.setSeedNumber(Math.toIntExact(approved + 1));
            jdbc.update(
                    "UPDATE tournament_teams SET roster_frozen_at=?,roster_count=?,roster_hash=? WHERE id=?",
                    now,
                    snapshot.size(),
                    hash(snapshot),
                    entryId);
        }
        entry.setRegistrationStatus(approve ? "APPROVED" : "REJECTED");
        em.flush();
        jdbc.update(
                "UPDATE tournament_teams SET reviewed_by=?,reviewed_at=? WHERE id=?",
                actor,
                now,
                entryId);
        return detail(id, entryId, username, true);
    }

    @Transactional(readOnly = true)
    public Registration detail(long id, long entryId, String username, boolean manager) {
        var entry = entry(id, entryId);
        requireRepresentative(entry.getTeam().getId(), actor(username), manager);
        return view(entryId);
    }

    @Transactional(readOnly = true)
    public List<Registration> list(long id, String username, boolean mine) {
        long actor = actor(username);
        var ids =
                jdbc.queryForList(
                        """
            SELECT tt.id FROM tournament_teams tt JOIN teams t ON t.id=tt.team_id
            WHERE tt.tournament_id=? AND (?=false OR t.owner_user_id=? OR EXISTS (
                SELECT 1 FROM team_members tm WHERE tm.team_id=t.id AND tm.user_id=?
                AND tm.team_role='CAPTAIN' AND tm.status='ACTIVE'))
            ORDER BY tt.id
            """,
                        Long.class,
                        id,
                        mine,
                        actor,
                        actor);
        return ids.stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<EligibleTeam> eligible(long id, String username) {
        long actor = actor(username);
        var tournament =
                tournaments
                        .findById(id)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
        return jdbc.query(
                """
            SELECT t.id,t.name,t.owner_user_id FROM teams t WHERE t.sport_id=? AND t.status='ACTIVE'
                AND (t.owner_user_id=? OR EXISTS(SELECT 1 FROM team_members tm WHERE tm.team_id=t.id
                    AND tm.user_id=? AND tm.team_role='CAPTAIN' AND tm.status='ACTIVE'))
                ORDER BY t.name,t.id
            """,
                (row, index) -> {
                    long teamId = row.getLong("id");
                    return new EligibleTeam(
                            teamId,
                            row.getString("name"),
                            row.getLong("owner_user_id") == actor ? "OWNER" : "CAPTAIN",
                            members(teamId));
                },
                tournament.getSport().getId(),
                actor,
                actor);
    }

    private List<Member> members(long teamId) {
        return jdbc.query(
                """
            SELECT u.id,COALESCE(p.full_name,u.username) AS name,tm.team_role FROM team_members tm
            JOIN users u ON u.id=tm.user_id LEFT JOIN user_profiles p ON p.user_id=u.id
            WHERE tm.team_id=? AND tm.status='ACTIVE' AND u.status='ACTIVE' ORDER BY u.id
            """,
                (row, index) ->
                        new Member(
                                row.getLong("id"),
                                row.getString("name"),
                                row.getString("team_role")),
                teamId);
    }

    private Registration view(long id) {
        var nominated = nominees(id);
        var names =
                jdbc.query(
                        """
            SELECT u.id,COALESCE(p.full_name,u.username)
            FROM tournament_roster_nominations n JOIN users u ON u.id=n.user_id
            LEFT JOIN user_profiles p ON p.user_id=u.id
            WHERE n.tournament_team_id=? ORDER BY u.id
            """,
                        (row, index) -> new Nominee(row.getLong(1), row.getString(2)),
                        id);
        var frozen =
                jdbc.query(
                        """
            SELECT user_id,rating_points_snapshot,rank_tier_snapshot,rank_season_id FROM tournament_team_members
            WHERE tournament_team_id=? ORDER BY user_id
            """,
                        (row, index) ->
                                new Player(
                                        row.getLong(1),
                                        row.getInt(2),
                                        row.getString(3),
                                        row.getObject(4, Long.class)),
                        id);
        return jdbc.queryForObject(
                """
            SELECT tt.*,t.name AS team_name FROM tournament_teams tt JOIN teams t ON t.id=tt.team_id WHERE tt.id=?
            """,
                (row, index) ->
                        new Registration(
                                id,
                                row.getLong("tournament_id"),
                                row.getLong("team_id"),
                                row.getString("team_name"),
                                row.getString("registration_status"),
                                row.getObject("roster_count", Integer.class),
                                row.getString("roster_hash"),
                                nominated,
                                names,
                                frozen,
                                row.getObject("reviewed_by", Long.class),
                                utc(row.getObject("reviewed_at", LocalDateTime.class)),
                                utc(row.getObject("roster_frozen_at", LocalDateTime.class))),
                id);
    }

    private Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private List<Long> nominees(long id) {
        return jdbc.queryForList(
                "SELECT user_id FROM tournament_roster_nominations WHERE tournament_team_id=? ORDER BY user_id",
                Long.class,
                id);
    }

    private void nominate(long id, List<Long> nominees, long actor) {
        for (long player : nominees.stream().sorted().toList()) {
            jdbc.update(
                    """
                INSERT INTO tournament_roster_nominations(tournament_team_id,user_id,nominated_by,nominated_at) VALUES (?,?,?,?)
                """,
                    id,
                    player,
                    actor,
                    LocalDateTime.now(ZoneOffset.UTC));
        }
    }

    private Tournament open(long id) {
        var tournament =
                tournaments
                        .findForUpdate(id)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        if (!"REGISTRATION_OPEN".equals(tournament.getStatus())
                || tournament.getRegistrationStart() == null
                || tournament.getRegistrationEnd() == null
                || today.isBefore(tournament.getRegistrationStart())
                || today.isAfter(tournament.getRegistrationEnd())) {
            throw new ConflictException("Giải chưa mở hoặc đã đóng đăng ký.");
        }
        return tournament;
    }

    private Team validTeam(Tournament tournament, long teamId) {
        Team team = em.find(Team.class, teamId, LockModeType.PESSIMISTIC_WRITE);
        if (team == null
                || !"ACTIVE".equals(team.getStatus())
                || !team.getSport().getId().equals(tournament.getSport().getId())) {
            throw new ConflictException("Đội phải đang hoạt động và cùng môn với giải.");
        }
        return team;
    }

    private void requireRepresentative(long teamId, long actor, boolean manager) {
        if (!manager
                && count(
                                """
            SELECT COUNT(*) FROM teams t WHERE t.id=? AND (t.owner_user_id=? OR EXISTS (
               SELECT 1 FROM team_members tm WHERE tm.team_id=t.id AND tm.user_id=? AND tm.status='ACTIVE' AND tm.team_role='CAPTAIN'))
            """,
                                teamId,
                                actor,
                                actor)
                        == 0) {
            throw new ForbiddenException("Chỉ chủ đội hoặc đội trưởng được quản lý đăng ký.");
        }
    }

    private void validate(long teamId, List<Long> nominees) {
        if (nominees == null
                || nominees.isEmpty()
                || nominees.size() > 100
                || nominees.stream().anyMatch(id -> id == null || id <= 0)
                || new HashSet<>(nominees).size() != nominees.size()) {
            throw new IllegalArgumentException("Chọn từ 1 đến 100 thành viên khác nhau.");
        }
        for (long player : nominees.stream().sorted().toList()) {
            users.findLockedById(player)
                    .filter(user -> user.getStatus() == com.sporthub.enums.UserStatus.ACTIVE)
                    .orElseThrow(() -> new ConflictException("Thành viên không hoạt động."));
        }
        var available = members(teamId).stream().map(Member::userId).collect(Collectors.toSet());
        if (!available.containsAll(nominees)) {
            throw new ConflictException(
                    "Đội hình chỉ được gồm các thành viên đang hoạt động của đội.");
        }
    }

    private TournamentTeam entry(long tournamentId, long id) {
        var entry = em.find(TournamentTeam.class, id);
        if (entry == null || !entry.getTournament().getId().equals(tournamentId)) {
            throw new ResourceNotFoundException("Không tìm thấy đăng ký trong giải.");
        }
        return entry;
    }

    private void pending(TournamentTeam entry) {
        if (!"PENDING".equals(entry.getRegistrationStatus())) {
            throw new ConflictException("Chỉ xử lý đăng ký đang chờ duyệt.");
        }
    }

    private long actor(String username) {
        return users.findByUsername(username)
                .filter(user -> user.getStatus() == com.sporthub.enums.UserStatus.ACTIVE)
                .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."))
                .getId();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String hash(List<Player> records) {
        String value =
                records.stream()
                        .map(
                                player ->
                                        player.userId()
                                                + ":"
                                                + player.ratingPointsSnapshot()
                                                + ":"
                                                + player.rankTierSnapshot())
                        .collect(Collectors.joining(";"));
        try {
            return HexFormat.of()
                    .withUpperCase()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public record Player(
            long userId, int ratingPointsSnapshot, String rankTierSnapshot, Long rankSeasonId) {}

    public record Member(long userId, String name, String teamRole) {}

    public record Nominee(long userId, String name) {}

    public record EligibleTeam(
            long id, String name, String representativeRole, List<Member> members) {}

    public record Registration(
            long id,
            long tournamentId,
            long teamId,
            String teamName,
            String status,
            Integer rosterCount,
            String rosterHash,
            List<Long> nominatedUserIds,
            List<Nominee> nominees,
            List<Player> frozenRoster,
            Long reviewedBy,
            Instant reviewedAt,
            Instant frozenAt) {}
}
