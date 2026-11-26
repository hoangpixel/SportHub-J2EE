package com.sporthub.controller;

import com.sporthub.entity.Team;
import com.sporthub.enums.SportStatus;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.service.AzureBlobStorageService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TeamController {
    private final EntityManager entities;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final SportRepository sports;
    private final AzureBlobStorageService images;

    private static final String TEAM_COLUMNS = """
        SELECT t.id,t.name,t.description,t.sport_id,t.owner_user_id,t.status,t.logo_url,s.name AS sport_name,
            (SELECT COUNT(*) FROM team_members tm WHERE tm.team_id=t.id AND tm.status='ACTIVE') AS member_count
        FROM teams t JOIN sports s ON s.id=t.sport_id
        """;

    @GetMapping("/teams")
    @PreAuthorize("hasAuthority('VIEW_TEAMS')")
    @Transactional(readOnly = true)
    public TeamPage list(@RequestParam(defaultValue = "") @Size(max = 150) String search,
        @RequestParam(required = false) Long sportId, @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, Authentication actor) {
        if (page < 1 || size < 1 || size > 100
            || (status != null && !List.of("ACTIVE", "INACTIVE").contains(status))) {
            throw new IllegalArgumentException("Bộ lọc hoặc phân trang không hợp lệ.");
        }
        long userId = actorId(actor);
        String filter = """
            WHERE LOCATE(LOWER(?), LOWER(t.name)) > 0
            AND (? IS NULL OR t.sport_id=?) AND (? IS NULL OR t.status=?)
            """;
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM teams t " + filter,
            Long.class, search.strip(), sportId, sportId, status, status);
        var items = jdbc.query(TEAM_COLUMNS + filter + " ORDER BY t.name,t.id LIMIT ? OFFSET ?",
            teamRow(userId), search.strip(), sportId, sportId, status, status, size, (long) (page - 1) * size);
        return new TeamPage(total, page, size, items);
    }

    @GetMapping("/teams/{id}")
    @PreAuthorize("hasAuthority('VIEW_TEAMS')")
    @Transactional(readOnly = true)
    public TeamView get(@PathVariable long id, Authentication actor) {
        return jdbc.query(TEAM_COLUMNS + " WHERE t.id=?", teamRow(actorId(actor)), id).stream().findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đội."));
    }

    @GetMapping("/teams/my")
    @PreAuthorize("hasAuthority('VIEW_TEAMS')")
    @Transactional(readOnly = true)
    public List<TeamView> mine(Authentication actor) {
        long userId = actorId(actor);
        return jdbc.query(TEAM_COLUMNS + """
            JOIN team_members m ON m.team_id=t.id
            WHERE m.user_id=? AND m.status='ACTIVE' AND t.status='ACTIVE'
            ORDER BY t.name,t.id
            """, teamRow(userId), userId);
    }

    @PostMapping("/teams")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CREATE_TEAM')")
    @Transactional
    public TeamView create(@Valid @RequestBody CreateTeam request, Authentication actor) {
        var owner = users.findByUsername(actor.getName()).filter(u -> u.getStatus() == UserStatus.ACTIVE)
            .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."));
        var sport = sports.findById(request.sportId()).filter(s -> s.getStatus() == SportStatus.ACTIVE)
            .orElseThrow(() -> new ConflictException("Môn thể thao phải đang hoạt động."));
        var team = new Team();
        team.setOwnerUser(owner);
        team.setSport(sport);
        team.setName(request.name().strip());
        team.setDescription(request.description());
        entities.persist(team);
        entities.flush();
        jdbc.update("INSERT INTO team_members(team_id,user_id,team_role,status) VALUES (?,?,'CAPTAIN','ACTIVE')",
            team.getId(), owner.getId());
        return view(team, owner.getId());
    }

    @PutMapping("/teams/{id}")
    @Transactional
    public TeamView update(@PathVariable long id, @Valid @RequestBody EditTeam request, Authentication actor) {
        long userId = actorId(actor);
        Team team = managed(id, userId, actor);
        team.setName(request.name().strip());
        team.setDescription(request.description());
        return view(team, userId);
    }

    @PatchMapping("/teams/{id}/status")
    @PreAuthorize("hasAuthority('MANAGE_TEAMS')")
    @Transactional
    public TeamView status(@PathVariable long id, @Valid @RequestBody Status request, Authentication actor) {
        long userId = actorId(actor);
        Team team = managed(id, userId, actor);
        team.setStatus(request.status());
        return view(team, userId);
    }

    @PutMapping(path = "/teams/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public TeamView logo(@PathVariable long id, @RequestPart("file") MultipartFile file, Authentication actor) {
        long userId = actorId(actor);
        Team team = managed(id, userId, actor);
        team.setLogoUrl(images.uploadImage(file, "teams/" + id));
        return view(team, userId);
    }

    @GetMapping("/teams/{id}/members")
    @PreAuthorize("hasAuthority('VIEW_TEAMS')")
    @Transactional(readOnly = true)
    public List<Member> members(@PathVariable long id, Authentication actor) {
        long userId = actorId(actor);
        if (!manager(actor) && jdbc.queryForObject("""
            SELECT COUNT(*) FROM team_members WHERE team_id=? AND user_id=? AND status='ACTIVE'
            """, Long.class, id, userId) == 0) {
            throw new ForbiddenException("Bạn không có quyền xem thành viên của đội.");
        }
        return jdbc.query("""
            SELECT u.id,COALESCE(p.full_name,u.username),m.team_role
            FROM team_members m JOIN users u ON u.id=m.user_id
            LEFT JOIN user_profiles p ON p.user_id=u.id
            WHERE m.team_id=? AND m.status='ACTIVE' AND u.status='ACTIVE' ORDER BY u.id
            """, (row, index) -> new Member(row.getLong(1), row.getString(2), row.getString(3)), id);
    }

    @DeleteMapping("/teams/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void remove(@PathVariable long id, @PathVariable long userId, Authentication actor) {
        Team team = managed(id, actorId(actor), actor);
        if (team.getOwnerUser().getId().equals(userId)) {
            throw new ConflictException("Không thể xóa chủ đội.");
        }
        if (jdbc.update("DELETE FROM team_members WHERE team_id=? AND user_id=?", id, userId) == 0) {
            throw new ResourceNotFoundException("Không tìm thấy thành viên.");
        }
    }

    @PostMapping("/teams/{id}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void invite(@PathVariable long id, @Valid @RequestBody Invite request, Authentication actor) {
        Team team = managed(id, actorId(actor), actor);
        requireActive(team);
        long recipient = users.findByEmail(request.email().strip()).filter(u -> u.getStatus() == UserStatus.ACTIVE)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản đang hoạt động.")).getId();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM team_members WHERE team_id=? AND user_id=?", Long.class, id, recipient) > 0
            || jdbc.queryForObject("SELECT COUNT(*) FROM team_invitations WHERE team_id=? AND user_id=?", Long.class, id, recipient) > 0) {
            throw new ConflictException("Người này đã là thành viên hoặc đã được mời.");
        }
        jdbc.update("INSERT INTO team_invitations(team_id,user_id) VALUES (?,?)", id, recipient);
    }

    @GetMapping("/team-invitations/my")
    @Transactional(readOnly = true)
    public List<Invitation> invitations(Authentication actor) {
        return jdbc.query("""
            SELECT i.id,t.id AS team_id,t.name FROM team_invitations i JOIN teams t ON t.id=i.team_id
            WHERE i.user_id=? AND t.status='ACTIVE' ORDER BY i.id
            """, (row, index) -> new Invitation(row.getLong("id"), row.getLong("team_id"), row.getString("name")), actorId(actor));
    }

    @GetMapping("/teams/{id}/invitations")
    @Transactional(readOnly = true)
    public List<PendingInvitation> pending(@PathVariable long id, Authentication actor) {
        requireManagement(entities.find(Team.class, id), actorId(actor), actor);
        return jdbc.query("""
            SELECT i.id,u.id,COALESCE(p.full_name,u.username) FROM team_invitations i
            JOIN users u ON u.id=i.user_id LEFT JOIN user_profiles p ON p.user_id=u.id
            WHERE i.team_id=? ORDER BY i.id
            """, (row, index) -> new PendingInvitation(row.getLong(1), row.getLong(2), row.getString(3)), id);
    }

    @DeleteMapping("/team-invitations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void revoke(@PathVariable long id, Authentication actor) {
        long teamId = jdbc.queryForList("SELECT team_id FROM team_invitations WHERE id=?", Long.class, id)
            .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lời mời."));
        managed(teamId, actorId(actor), actor);
        if (jdbc.update("DELETE FROM team_invitations WHERE id=? AND team_id=?", id, teamId) == 0) {
            throw new ResourceNotFoundException("Không tìm thấy lời mời.");
        }
    }

    @PostMapping("/team-invitations/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void accept(@PathVariable long id, Authentication actor) {
        long userId = actorId(actor);
        long teamId = jdbc.queryForList("SELECT team_id FROM team_invitations WHERE id=? AND user_id=?", Long.class, id, userId)
            .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lời mời."));
        Team team = entities.find(Team.class, teamId, LockModeType.PESSIMISTIC_WRITE);
        requireActive(team);
        consume(id, userId);
        jdbc.update("INSERT INTO team_members(team_id,user_id,team_role,status) VALUES (?,?,'MEMBER','ACTIVE')",
            teamId, userId);
    }

    @PostMapping("/team-invitations/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void decline(@PathVariable long id, Authentication actor) {
        consume(id, actorId(actor));
    }

    private void consume(long id, long userId) {
        if (jdbc.update("DELETE FROM team_invitations WHERE id=? AND user_id=?", id, userId) == 0) {
            throw new ResourceNotFoundException("Không tìm thấy lời mời.");
        }
    }

    private void requireActive(Team team) {
        if (team == null || !"ACTIVE".equals(team.getStatus())) {
            throw new ConflictException("Đội phải đang hoạt động.");
        }
    }

    private long actorId(Authentication actor) {
        return users.findByUsername(actor.getName()).filter(u -> u.getStatus() == UserStatus.ACTIVE)
            .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động.")).getId();
    }

    private Team managed(long id, long userId, Authentication actor) {
        Team team = entities.find(Team.class, id, LockModeType.PESSIMISTIC_WRITE);
        requireManagement(team, userId, actor);
        return team;
    }

    private void requireManagement(Team team, long userId, Authentication actor) {
        if (team == null) {
            throw new ResourceNotFoundException("Không tìm thấy đội.");
        }
        if (!team.getOwnerUser().getId().equals(userId) && !manager(actor)) {
            throw new ForbiddenException("Bạn không có quyền quản lý đội này.");
        }
    }

    private boolean manager(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(a -> "MANAGE_TEAMS".equals(a.getAuthority()));
    }

    private TeamView view(Team team, long actor) {
        return new TeamView(team.getId(), team.getName(), team.getDescription(), team.getSport().getId(),
            team.getSport().getName(), team.getOwnerUser().getId() == actor, team.getStatus(), team.getLogoUrl(),
            jdbc.queryForObject("SELECT COUNT(*) FROM team_members WHERE team_id=? AND status='ACTIVE'", Long.class, team.getId()));
    }

    private RowMapper<TeamView> teamRow(long userId) {
        return (row, index) -> new TeamView(row.getLong("id"), row.getString("name"), row.getString("description"),
            row.getLong("sport_id"), row.getString("sport_name"), row.getLong("owner_user_id") == userId,
            row.getString("status"), row.getString("logo_url"), row.getLong("member_count"));
    }

    public record CreateTeam(@NotNull @Positive Long sportId, @NotBlank @Size(max = 150) String name,
                             @Size(max = 10000) String description) {}
    public record EditTeam(@NotBlank @Size(max = 150) String name, @Size(max = 10000) String description) {}
    public record Status(@NotBlank @Pattern(regexp = "ACTIVE|INACTIVE") String status) {}
    public record TeamView(long id, String name, String description, long sportId, String sportName, boolean owner,
                           String status, String logoUrl, long memberCount) {}
    public record TeamPage(long total, int page, int size, List<TeamView> items) {}
    public record Member(long userId, String name, String teamRole) {}
    public record Invite(@NotBlank @Email @Size(max = 100) String email) {}
    public record Invitation(long id, long teamId, String teamName) {}
    public record PendingInvitation(long id, long userId, String name) {}
}
