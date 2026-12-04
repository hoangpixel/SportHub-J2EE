package com.sporthub.service;

import com.sporthub.config.TeamMembershipHttpRuntime;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TeamMembershipReadService {
    private final TeamMembershipHttpRuntime runtime;
    private final PlatformTransactionManager manager;
    @PersistenceContext private EntityManager em;

    public TeamMembershipReadService(
            TeamMembershipHttpRuntime runtime, PlatformTransactionManager manager) {
        this.runtime = runtime;
        this.manager = manager;
    }

    public record Member(
            long membershipId,
            long teamId,
            long userId,
            String username,
            String displayName,
            String teamName,
            Status status,
            long invitationGeneration,
            long version,
            String sportName,
            String teamStatus,
            String logoUrl,
            String teamRole,
            String avatarUrl,
            String invitedByName,
            String invitedAt) {
        public Member(
                long membershipId,
                long teamId,
                long userId,
                String username,
                String displayName,
                String teamName,
                Status status,
                long invitationGeneration,
                long version,
                String sportName,
                String teamStatus,
                String logoUrl,
                String teamRole,
                String avatarUrl) {
            this(
                    membershipId,
                    teamId,
                    userId,
                    username,
                    displayName,
                    teamName,
                    status,
                    invitationGeneration,
                    version,
                    sportName,
                    teamStatus,
                    logoUrl,
                    teamRole,
                    avatarUrl,
                    null,
                    null);
        }

        public Member(
                long membershipId,
                long teamId,
                long userId,
                String username,
                String displayName,
                String teamName,
                Status status,
                long invitationGeneration,
                long version,
                String sportName,
                String teamStatus,
                String logoUrl,
                String teamRole) {
            this(
                    membershipId,
                    teamId,
                    userId,
                    username,
                    displayName,
                    teamName,
                    status,
                    invitationGeneration,
                    version,
                    sportName,
                    teamStatus,
                    logoUrl,
                    teamRole,
                    null);
        }
    }

    public record Directory(
            Page<Member> members,
            long actorUserId,
            long ownerUserId,
            boolean teamActive,
            boolean canManageMembership,
            Long activeTotal,
            Long invitedTotal) {
        public Directory(
                Page<Member> members, long actor, long owner, boolean active, boolean manage) {
            this(members, actor, owner, active, manage, null, null);
        }

        public Directory(Page<Member> members, long actor, long owner, boolean active) {
            this(members, actor, owner, active, actor == owner);
        }
    }

    public record JoinedTeam(
            long id, String name, String sportName, String status, String logoUrl) {}

    public record Invitee(
            long userId,
            String username,
            String displayName,
            Status status,
            long invitationGeneration,
            long expectedVersion,
            String avatarUrl) {
        public Invitee(
                long userId,
                String username,
                String displayName,
                Status status,
                long generation,
                long version) {
            this(userId, username, displayName, status, generation, version, null);
        }
    }

    private static final String FROM =
            " FROM team_members m JOIN teams t ON t.id=m.team_id "
                    + "JOIN sports s ON s.id=t.sport_id JOIN users u ON u.id=m.user_id LEFT JOIN user_profiles p ON p.user_id=u.id JOIN users sender ON sender.id=m.invited_by_user_id LEFT JOIN user_profiles sp ON sp.user_id=sender.id ";
    private static final String SELECT =
            "SELECT m.id,m.team_id,m.user_id,u.username,"
                    + "COALESCE(NULLIF(TRIM(p.full_name),''),u.username),t.name,m.status,m.invitation_generation,m.version,s.name,t.status,t.logo_url,m.team_role,p.avatar_url,COALESCE(NULLIF(TRIM(sp.full_name),''),sender.username),DATE_FORMAT(m.invited_at,'%Y-%m-%dT%H:%i:%s.%f')";

    public Directory members(long actor, long team, int page, int size) {
        return read(
                actor,
                page,
                size,
                () -> {
                    Object[] t = team(team);
                    long owner = number(t[0]);

                    if (owner != actor
                            && em.createNativeQuery(
                                            "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id "
                                                    + "JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='VIEW_TEAMS'")
                                    .setParameter("actor", actor)
                                    .getResultList()
                                    .isEmpty()) throw new SecurityException("Team read forbidden");
                    var query =
                            em.createNativeQuery(
                                            SELECT
                                                    + FROM
                                                    + "WHERE m.team_id=:team AND BINARY m.status IN ('ACTIVE','INVITED') ORDER BY m.user_id")
                                    .setParameter("team", team)
                                    .setFirstResult(page * size)
                                    .setMaxResults(size);
                    long total =
                            number(
                                    em.createNativeQuery(
                                                    "SELECT COUNT(*) FROM team_members WHERE team_id=:team AND BINARY status IN ('ACTIVE','INVITED')")
                                            .setParameter("team", team)
                                            .getSingleResult());
                    return new Directory(
                            new PageImpl<>(rows(query), PageRequest.of(page, size), total),
                            actor,
                            owner,
                            "ACTIVE".equals(t[1]),
                            owner == actor || manager(actor),
                            count(team, "ACTIVE"),
                            count(team, "INVITED"));
                });
    }

    public Page<Member> invitations(long actor, int page, int size) {
        return read(
                actor,
                page,
                size,
                () -> {
                    var query =
                            em.createNativeQuery(
                                            SELECT
                                                    + FROM
                                                    + "WHERE m.user_id=:actor AND BINARY m.status='INVITED' ORDER BY m.id")
                                    .setParameter("actor", actor)
                                    .setFirstResult(page * size)
                                    .setMaxResults(size);
                    long total =
                            number(
                                    em.createNativeQuery(
                                                    "SELECT COUNT(*) FROM team_members WHERE user_id=:actor AND BINARY status='INVITED'")
                                            .setParameter("actor", actor)
                                            .getSingleResult());
                    return new PageImpl<>(rows(query), PageRequest.of(page, size), total);
                });
    }

    public Page<JoinedTeam> joinedTeams(long actor, int page, int size) {
        return read(
                actor,
                page,
                size,
                () -> {
                    String from =
                            " FROM team_members m JOIN teams t ON t.id=m.team_id JOIN sports s ON s.id=t.sport_id "
                                    + "WHERE m.user_id=:actor AND BINARY m.status='ACTIVE' AND t.owner_user_id<>:actor";
                    var rows =
                            em.createNativeQuery(
                                            "SELECT t.id,t.name,s.name,t.status,t.logo_url"
                                                    + from
                                                    + " ORDER BY t.id")
                                    .setParameter("actor", actor)
                                    .setFirstResult(page * size)
                                    .setMaxResults(size)
                                    .getResultList();
                    List<JoinedTeam> result = new ArrayList<>();
                    for (Object r : rows) {
                        Object[] t = (Object[]) r;
                        result.add(
                                new JoinedTeam(
                                        number(t[0]),
                                        (String) t[1],
                                        (String) t[2],
                                        (String) t[3],
                                        (String) t[4]));
                    }
                    long total =
                            number(
                                    em.createNativeQuery("SELECT COUNT(*)" + from)
                                            .setParameter("actor", actor)
                                            .getSingleResult());
                    return new PageImpl<>(result, PageRequest.of(page, size), total);
                });
    }

    public Invitee lookup(long actor, long team, String email) {
        if (email == null || email.isBlank() || email.length() > 150)
            throw new IllegalArgumentException("Invalid invitee email");
        return read(
                actor,
                0,
                1,
                () -> {
                    Object[] t = team(team);
                    if (number(t[0]) != actor && !manager(actor))
                        throw new SecurityException(
                                "Current owner or persisted Team manager required");
                    if (!"ACTIVE".equals(t[1])) throw new ConflictException("Team inactive");
                    var users =
                            em.createNativeQuery(
                                            "SELECT u.id,u.username,COALESCE(NULLIF(TRIM(p.full_name),''),u.username),u.status,p.avatar_url "
                                                    + "FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.email=:email OR u.username=:email OR p.full_name=:email")
                                    .setParameter("email", email.strip())
                                    .getResultList();
                    if (users.isEmpty()) throw new ResourceNotFoundException("Invitee not found");
                    if (users.size() != 1) throw new ConflictException("Ambiguous invitee");
                    Object[] u = (Object[]) users.getFirst();
                    long user = number(u[0]);
                    if (!"ACTIVE".equals(u[3])) throw new ConflictException("Invitee inactive");
                    if (user == number(t[0]))
                        throw new ConflictException("Owner is not an invitation target");
                    var memberships =
                            em.createNativeQuery(
                                            "SELECT status,invitation_generation,version FROM team_members WHERE team_id=:team AND user_id=:user")
                                    .setParameter("team", team)
                                    .setParameter("user", user)
                                    .getResultList();
                    if (memberships.size() > 1) throw new ConflictException("Duplicate membership");
                    Status status = null;
                    long generation = 0, version = 0;
                    if (!memberships.isEmpty()) {
                        Object[] m = (Object[]) memberships.getFirst();
                        status = status(m[0]);
                        generation = number(m[1]);
                        version = number(m[2]);
                        validVersion(generation, version);
                        if (status == Status.ACTIVE || status == Status.INVITED)
                            throw new ConflictException("Membership or invitation exists");
                    }
                    return new Invitee(
                            user,
                            (String) u[1],
                            (String) u[2],
                            status,
                            generation,
                            version,
                            u.length > 4 ? (String) u[4] : null);
                });
    }

    private long count(long team, String status) {
        return number(
                em.createNativeQuery(
                                "SELECT COUNT(*) FROM team_members WHERE team_id=:team AND BINARY status=:status")
                        .setParameter("team", team)
                        .setParameter("status", status)
                        .getSingleResult());
    }

    private Object[] team(long team) {
        if (team <= 0) throw new IllegalArgumentException("Invalid Team");
        var rows =
                em.createNativeQuery("SELECT owner_user_id,status FROM teams WHERE id=:team")
                        .setParameter("team", team)
                        .getResultList();
        if (rows.isEmpty()) throw new ResourceNotFoundException("Team not found");
        return (Object[]) rows.getFirst();
    }

    private boolean manager(long actor) {
        return !em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='MANAGE_TEAMS'")
                .setParameter("actor", actor)
                .getResultList()
                .isEmpty();
    }

    private <T> T read(long actor, int page, int size, Supplier<T> work) {
        if (actor <= 0 || page < 0 || size < 1 || size > 50 || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("Invalid page");
        runtime.requireReady();
        var tx = new TransactionTemplate(manager);
        tx.setReadOnly(true);
        return tx.execute(
                s -> {
                    if (em.createNativeQuery(
                                    "SELECT id FROM users WHERE id=:actor AND status='ACTIVE'")
                            .setParameter("actor", actor)
                            .getResultList()
                            .isEmpty())
                        throw new SecurityException("Current ACTIVE actor required");
                    return work.get();
                });
    }

    private static List<Member> rows(Query query) {
        List<Member> result = new ArrayList<>();
        for (Object value : query.getResultList()) {
            Object[] r = (Object[]) value;
            long generation = number(r[7]), version = number(r[8]);
            validVersion(generation, version);
            result.add(
                    new Member(
                            number(r[0]),
                            number(r[1]),
                            number(r[2]),
                            (String) r[3],
                            (String) r[4],
                            (String) r[5],
                            status(r[6]),
                            generation,
                            version,
                            (String) r[9],
                            (String) r[10],
                            (String) r[11],
                            (String) r[12],
                            (String) r[13],
                            r.length > 14 ? (String) r[14] : null,
                            r.length > 15 ? (String) r[15] : null));
        }
        return List.copyOf(result);
    }

    private static Status status(Object value) {
        try {
            return Status.valueOf((String) value);
        } catch (RuntimeException e) {
            throw new ConflictException("Invalid membership status");
        }
    }

    private static void validVersion(long generation, long version) {
        if (generation <= 0 || version < generation)
            throw new ConflictException("Invalid membership version");
    }

    private static long number(Object value) {
        return ((Number) value).longValue();
    }
}
