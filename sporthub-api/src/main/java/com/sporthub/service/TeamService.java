package com.sporthub.service;

import com.sporthub.constant.Permissions;
import com.sporthub.constant.Roles;
import com.sporthub.dto.request.TeamRequests.*;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import jakarta.persistence.*;
import java.util.function.Supplier;
import org.hibernate.Session;
import org.springframework.data.domain.*;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

@Service
public class TeamService {
    private final TeamRepository teams;
    private final SportRepository sports;
    private final PlatformTransactionManager manager;
    @PersistenceContext private EntityManager em;

    public TeamService(
            TeamRepository teams, SportRepository sports, PlatformTransactionManager manager) {
        this.teams = teams;
        this.sports = sports;
        this.manager = manager;
    }

    public record AdminView(
            TeamResponse team, boolean canEditMetadata, boolean canManageMembership) {}

    public String uploadLogo(
            long actor,
            Long teamId,
            org.springframework.web.multipart.MultipartFile file,
            AzureBlobStorageService storage) {
        read(
                () -> {
                    active(actor, false);
                    if (teamId == null) grant(actor, Permissions.CREATE_TEAM, false);
                    else {
                        positive(teamId);
                        var team =
                                teams.findDetailed(teamId)
                                        .orElseThrow(
                                                () ->
                                                        new ResourceNotFoundException(
                                                                "Team not found"));
                        if (team.getOwnerUser().getId() != actor) manage(actor);
                        if (!"ACTIVE".equals(team.getStatus()))
                            throw new ConflictException("Team inactive");
                    }
                    return true;
                });
        TeamLogoImage.validate(file);
        try {
            if (storage == null) throw new IllegalStateException();
            return storage.uploadImage(file, "team-logos/" + actor);
        } catch (IllegalStateException
                | com.azure.storage.blob.models.BlobStorageException unavailable) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "TEAM_LOGO_UPLOAD_UNAVAILABLE");
        }
    }

    public Page<AdminView> inventory(
            long actor, String keyword, Long sport, String status, int page, int size) {
        if (page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size
                || sport != null && sport <= 0
                || keyword != null && keyword.length() > 150
                || status != null && !java.util.Set.of("ACTIVE", "INACTIVE").contains(status))
            throw new IllegalArgumentException("INVALID_TEAM_FILTER");
        String pattern =
                "%"
                        + (keyword == null ? "" : keyword.strip())
                                .replace("!", "!!")
                                .replace("%", "!%")
                                .replace("_", "!_")
                        + "%";
        return read(
                () -> {
                    active(actor, false);
                    grant(actor, Permissions.VIEW_TEAMS, false);
                    boolean manager = metadataManager(actor);
                    boolean membershipManager = membershipManager(actor);
                    return teams.findInventory(
                                    sport,
                                    status,
                                    pattern,
                                    PageRequest.of(page, size, Sort.by("id").ascending()))
                            .map(team -> adminView(team, actor, manager, membershipManager));
                });
    }

    public AdminView adminDetail(long actor, long id) {
        positive(id);
        return read(
                () -> {
                    active(actor, false);
                    grant(actor, Permissions.VIEW_TEAMS, false);
                    var team =
                            teams.findDetailed(id)
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Team not found"));
                    return adminView(team, actor, metadataManager(actor), membershipManager(actor));
                });
    }

    private static AdminView adminView(
            Team team, long actor, boolean manager, boolean membershipManager) {
        boolean owner = team.getOwnerUser().getId() == actor;
        return new AdminView(
                TeamResponse.from(team),
                "ACTIVE".equals(team.getStatus()) && (owner || manager),
                owner || membershipManager);
    }

    private boolean membershipManager(long actor) {
        return !em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:code")
                .setParameter("actor", actor)
                .setParameter("code", Permissions.MANAGE_TEAMS)
                .getResultList()
                .isEmpty();
    }

    private boolean metadataManager(long actor) {
        if (!em.createNativeQuery(
                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=:actor AND BINARY r.name=:role")
                .setParameter("actor", actor)
                .setParameter("role", Roles.ADMIN)
                .getResultList()
                .isEmpty()) return true;
        return !em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id "
                                + "JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:code")
                .setParameter("actor", actor)
                .setParameter("code", Permissions.MANAGE_TEAMS)
                .getResultList()
                .isEmpty();
    }

    public Page<TeamResponse> mine(long actor, int page, int size) {
        if (page < 0 || size < 1 || size > 50)
            throw new IllegalArgumentException("INVALID_TEAM_PAGE");
        return read(
                () -> {
                    active(actor, false);
                    return teams.findOwned(
                                    actor, PageRequest.of(page, size, Sort.by("id").ascending()))
                            .map(TeamResponse::from);
                });
    }

    public TeamResponse detail(long actor, long id) {
        positive(id);
        return read(
                () -> {
                    active(actor, false);
                    var team =
                            teams.findDetailed(id)
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Team not found"));
                    if (team.getOwnerUser().getId() != actor)
                        grant(actor, Permissions.VIEW_TEAMS, false);
                    return TeamResponse.from(team);
                });
    }

    public TeamResponse create(long actor, Create request) {
        return createOwned(actor, actor, request, false);
    }

    public TeamResponse createForOwner(long actor, long owner, Create request) {
        positive(owner);
        return createOwned(actor, owner, request, true);
    }

    private TeamResponse createOwned(
            long actor, long owner, Create request, boolean administrative) {
        return write(
                () -> {
                    var sport =
                            sports.findLockedById(request.sportId())
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Sport not found"));
                    em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
                    for (long id : new java.util.TreeSet<>(java.util.List.of(actor, owner)))
                        active(id, true);
                    grant(actor, Permissions.CREATE_TEAM, true);
                    if (administrative) grant(actor, Permissions.MANAGE_TEAMS, true);
                    if (sport.getStatus() != SportStatus.ACTIVE)
                        throw new ConflictException("Sport inactive");
                    var team = new Team();
                    team.setSport(sport);
                    team.setOwnerUser(em.getReference(User.class, owner));
                    team.setName(request.name().strip());
                    team.setDescription(
                            request.description() == null ? null : request.description().strip());
                    team.setLogoUrl(request.logoUrl());
                    em.persist(team);
                    em.flush();
                    return TeamResponse.from(team);
                });
    }

    public record OwnerOption(long userId, String username, String fullName, String avatarUrl) {}

    public java.util.List<OwnerOption> ownerOptions(long actor, String keyword) {
        if (keyword == null || keyword.strip().length() < 2 || keyword.length() > 100)
            throw new IllegalArgumentException("OWNER_SEARCH_REQUIRED");
        return read(
                () -> {
                    active(actor, false);
                    grant(actor, Permissions.CREATE_TEAM, false);
                    grant(actor, Permissions.MANAGE_TEAMS, false);
                    String pattern =
                            "%"
                                    + keyword.strip()
                                            .replace("!", "!!")
                                            .replace("%", "!%")
                                            .replace("_", "!_")
                                    + "%";
                    java.util.List<?> rows =
                            em.createNativeQuery(
                                            "SELECT u.id,u.username,p.full_name,p.avatar_url FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.status='ACTIVE' AND (u.username LIKE :q ESCAPE '!' OR u.email LIKE :q ESCAPE '!' OR p.full_name LIKE :q ESCAPE '!') ORDER BY u.id")
                                    .setParameter("q", pattern)
                                    .setMaxResults(20)
                                    .getResultList();
                    return rows.stream()
                            .map(
                                    value -> {
                                        var row = (Object[]) value;
                                        return new OwnerOption(
                                                ((Number) row[0]).longValue(),
                                                (String) row[1],
                                                (String) row[2],
                                                (String) row[3]);
                                    })
                            .toList();
                });
    }

    public TeamResponse update(long actor, long id, Update request) {
        positive(id);
        return write(
                () -> {
                    long sportId =
                            teams.findSportId(id)
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Team not found"));
                    var sport =
                            sports.findLockedById(sportId)
                                    .orElseThrow(
                                            () -> new ResourceNotFoundException("Sport not found"));
                    em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
                    active(actor, true);
                    var team = em.find(Team.class, id, LockModeType.PESSIMISTIC_WRITE);
                    if (team == null) throw new ResourceNotFoundException("Team not found");
                    em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
                    if (team.getSport().getId() != sportId)
                        throw new ConflictException("Team sport changed");
                    if (team.getOwnerUser().getId() != actor) manage(actor);
                    if (!"ACTIVE".equals(team.getStatus()))
                        throw new ConflictException("Team inactive");
                    team.setName(request.name().strip());
                    team.setDescription(
                            request.description() == null ? null : request.description().strip());
                    team.setLogoUrl(request.logoUrl());
                    em.flush();
                    return TeamResponse.from(team);
                });
    }

    private void active(long actor, boolean lock) {
        if (actor <= 0
                || em.createNativeQuery(
                                "SELECT id FROM users WHERE id=:actor AND status='ACTIVE'"
                                        + (lock ? " FOR UPDATE" : ""))
                        .setParameter("actor", actor)
                        .getResultList()
                        .isEmpty()) throw new SecurityException("ACTIVE actor required");
    }

    private void manage(long actor) {

        if (!em.createNativeQuery(
                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=:actor AND BINARY r.name=:role FOR SHARE")
                .setParameter("actor", actor)
                .setParameter("role", Roles.ADMIN)
                .getResultList()
                .isEmpty()) return;
        grant(actor, Permissions.MANAGE_TEAMS, true);
    }

    private void grant(long actor, String code, boolean lock) {
        if (em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id "
                                + "JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:code"
                                + (lock ? " FOR SHARE" : ""))
                .setParameter("actor", actor)
                .setParameter("code", code)
                .getResultList()
                .isEmpty()) throw new SecurityException("Persisted Team grant required");
    }

    private <T> T read(Supplier<T> work) {
        var tx = new TransactionTemplate(manager);
        tx.setReadOnly(true);
        return tx.execute(status -> work.get());
    }

    private <T> T write(Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Independent Team transaction required");
        var resource = TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder holder
                && holder.getEntityManager().unwrap(Session.class).isDirty())
            throw new IllegalStateException("Dirty persistence context forbidden");
        var tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx.execute(
                status -> {
                    if (!status.isNewTransaction())
                        throw new IllegalStateException("Independent Team transaction required");
                    return work.get();
                });
    }

    private static void positive(long id) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_TEAM_ID");
    }
}
