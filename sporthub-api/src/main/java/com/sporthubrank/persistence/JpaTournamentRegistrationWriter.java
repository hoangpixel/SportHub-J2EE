package com.sporthubrank.persistence;

import com.sporthub.constant.*;
import static com.sporthubrank.persistence.RankedRegistrationEvidence.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentRegistrationEligibility.*;
import com.sporthub.dto.request.RankedRegistrationCommandRequest;
import com.sporthub.dto.request.RankedRegistrationApprovalRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.EloPolicy;
import jakarta.persistence.*;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class JpaTournamentRegistrationWriter {
    private final JpaSportTransactionRunner runner;
    private final EntityManager em;
    private final Clock clock;
    private final RankedRegistrationEvidence evidence;
    private static final String INCOMPLETE = "REGISTRATION_RECEIPT_INCOMPLETE";

    public record MemberReceipt(
            String userId,
            String membershipId,
            String membershipGeneration,
            int ratingPointsSnapshot,
            String rankTierSnapshot) {}

    public record Receipt(
            String contractVersion,
            String auditId,
            String commandId,
            String commandFingerprint,
            String event,
            String entryId,
            String tournamentId,
            String teamId,
            String sportId,
            String actorUserId,
            String registrationStatusAtSubmission,
            String registrationVersionAtSubmission,
            String capturedAt,
            String captureState,
            int memberCount,
            List<MemberReceipt> members) {
        public Receipt {
            members = List.copyOf(members);
        }
    }

    public record ApprovalReceipt(
            String contractVersion,
            String auditId,
            String commandId,
            String commandFingerprint,
            String event,
            String entryId,
            String tournamentId,
            String teamId,
            String sportId,
            String actorUserId,
            String previousStatus,
            String newStatus,
            String expectedVersion,
            String newVersion,
            String approvedAt,
            String captureFingerprint,
            Receipt submission) {}

    public JpaTournamentRegistrationWriter(
            JpaSportTransactionRunner runner, EntityManager em, Clock clock) {
        this.runner = Objects.requireNonNull(runner);
        this.em = Objects.requireNonNull(em);
        this.clock = Objects.requireNonNull(clock);
        this.evidence = new RankedRegistrationEvidence(em);
    }

    public Receipt execute(long tournamentId, RankedRegistrationCommandRequest command) {
        Objects.requireNonNull(command);
        if (tournamentId <= 0)
            throw new IllegalArgumentException("INVALID_TOURNAMENT_REGISTRATION_COMMAND");
        cleanContext();
        long actor = actor();
        long sport =
                em.createQuery(
                                "select t.sport.id from Tournament t where t.id=:tournament",
                                Long.class)
                        .setParameter("tournament", tournamentId)
                        .getResultStream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        return runner.execute(
                sport,
                null,
                scope -> {
                    var currentRanks = new HashMap<Long, UserSportRank>();
                    var users = new TreeSet<>(command.memberUserIds());
                    users.add(actor);
                    for (long user : users)
                        scope.lockRank(user).ifPresent(rank -> currentRanks.put(user, rank));
                    var tournament =
                            em.find(
                                    com.sporthub.entity.Tournament.class,
                                    tournamentId,
                                    LockModeType.PESSIMISTIC_WRITE);
                    var team =
                            em.find(
                                    com.sporthub.entity.Team.class,
                                    command.teamId(),
                                    LockModeType.PESSIMISTIC_WRITE);
                    if (tournament == null || team == null)
                        throw new ResourceNotFoundException("Tournament or Team not found");
                    em.refresh(tournament, LockModeType.PESSIMISTIC_WRITE);
                    em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
                    require(
                            tournament.getId() == tournamentId
                                    && team.getId() == command.teamId()
                                    && tournament.getSport().getId() == sport
                                    && team.getSport().getId() == sport,
                            "REGISTRATION_ROUTING_CHANGED");
                    authorize(actor, scope.lockedUser(actor), team);
                    String hash = fingerprint(command, tournamentId, actor, sport);
                    var accepted =
                            em.createQuery(
                                            "select a from TournamentRegistrationAuditEntity a where a.commandId=:command",
                                            TournamentRegistrationAuditEntity.class)
                                    .setParameter("command", command.commandId())
                                    .getResultList();
                    require(accepted.size() <= 1, INCOMPLETE);
                    if (!accepted.isEmpty()) {
                        var a = accepted.getFirst();
                        require(
                                a.getActorId() == actor
                                        && a.getTournamentId() == tournamentId
                                        && a.getTeamId() == command.teamId()
                                        && "SUBMIT".equals(a.getEvent())
                                        && hash.equals(a.getCommandFingerprint()),
                                "REGISTRATION_COMMAND_INTENT_MISMATCH");
                        var entry =
                                em.find(
                                        RankedRegistrationEntryEntity.class,
                                        a.getEntryId(),
                                        LockModeType.PESSIMISTIC_WRITE);
                        require(entry != null, INCOMPLETE);
                        em.refresh(entry, LockModeType.PESSIMISTIC_WRITE);
                        var capture = evidence.readCapture(entry, sport);
                        require(
                                Objects.equals(capture.audit().getId(), a.getId())
                                        && capture.members().stream()
                                                .map(StoredMember::user)
                                                .toList()
                                                .equals(command.memberUserIds()),
                                INCOMPLETE);
                        authorize(actor, scope.lockedUser(actor), team);
                        return receipt(capture);
                    }
                    var sameTeam =
                            em.createQuery(
                                            "select e from RankedRegistrationEntryEntity e where e.tournamentId=:tournament and e.teamId=:team",
                                            RankedRegistrationEntryEntity.class)
                                    .setParameter("tournament", tournamentId)
                                    .setParameter("team", command.teamId())
                                    .getResultList();
                    require(sameTeam.isEmpty(), "REGISTRATION_ALREADY_EXISTS_OR_UNTRUSTED");
                    var entries =
                            em.createQuery(
                                            "select e from RankedRegistrationEntryEntity e where e.tournamentId=:tournament order by e.id",
                                            RankedRegistrationEntryEntity.class)
                                    .setParameter("tournament", tournamentId)
                                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                    .getResultList();
                    var membership =
                            em.createQuery(
                                            "select m from TeamMembershipEntity m where m.teamId=:team and m.userId in :users order by m.id",
                                            TeamMembershipEntity.class)
                                    .setParameter("team", command.teamId())
                                    .setParameter("users", command.memberUserIds())
                                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                    .getResultList();
                    for (var m : membership) em.refresh(m, LockModeType.PESSIMISTIC_WRITE);
                    var reserved = new HashSet<Long>();
                    var entryIds = new HashSet<Long>();
                    for (var e : entries) {
                        require(
                                e.getId() != null
                                        && e.getId() > 0
                                        && entryIds.add(e.getId())
                                        && e.getTournamentId() == tournamentId,
                                "UNTRUSTED_TOURNAMENT_REGISTRATION_INVENTORY");
                        em.refresh(e, LockModeType.PESSIMISTIC_WRITE);
                        for (var p : evidence.readCapture(e, sport).members())
                            require(
                                    reserved.add(p.user()),
                                    "UNTRUSTED_TOURNAMENT_REGISTRATION_INVENTORY");
                    }
                    Number count =
                            (Number)
                                    em.createNativeQuery(
                                                    "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id=:tournament")
                                            .setParameter("tournament", tournamentId)
                                            .getSingleResult();
                    require(
                            count.longValue() == entries.size(),
                            "UNTRUSTED_TOURNAMENT_REGISTRATION_INVENTORY");
                    var storedReservations =
                            em.createNativeQuery(
                                            "SELECT user_id FROM tournament_team_members WHERE tournament_id=:tournament ORDER BY user_id")
                                    .setParameter("tournament", tournamentId)
                                    .getResultList();
                    var actualReserved = new HashSet<Long>();
                    for (Object row : storedReservations)
                        require(
                                row instanceof Number
                                        && ((Number) row).longValue() > 0
                                        && actualReserved.add(((Number) row).longValue()),
                                "UNTRUSTED_TOURNAMENT_REGISTRATION_INVENTORY");
                    require(
                            actualReserved.equals(reserved),
                            "UNTRUSTED_TOURNAMENT_REGISTRATION_INVENTORY");
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    admission(tournament, team, count.longValue(), command.memberUserIds().size());
                    var players = new ArrayList<RankedRosterCapturePrerequisites.PlayerEvidence>();
                    for (var m : membership) {
                        require(
                                command.memberUserIds().contains(m.getUserId()),
                                "SUBMITTED_INVENTORY_MISMATCH");
                        m.snapshot();
                        require(
                                scope.lockedUser(m.getUserId()).getStatus() == UserStatus.ACTIVE,
                                "SELECTED_ACCOUNT_INACTIVE");
                        var rank = currentRanks.get(m.getUserId());
                        require(
                                rank != null && rank.getId() != null && rank.getId() > 0,
                                "EXISTING_SAME_SPORT_RANK_REQUIRED");
                        require(
                                rank.getUser().getId() == m.getUserId()
                                        && rank.getSport().getId() == sport,
                                "EXISTING_SAME_SPORT_RANK_REQUIRED");
                        var audits =
                                em.createQuery(
                                                "select a from TeamMembershipAuditEntity a where a.teamMemberId=:member and (a.newVersion=:version or a.newVersion=:previous) order by a.newVersion",
                                                TeamMembershipAuditEntity.class)
                                        .setParameter("member", m.getId())
                                        .setParameter("version", m.getVersion())
                                        .setParameter("previous", m.getVersion() - 1)
                                        .getResultList();
                        require(audits.size() == 2, "ACCEPTED_INVITATION_AUDITS_REQUIRED");
                        for (var audit : audits) membershipCommand(audit);
                        var player =
                                new Player(
                                        m.getUserId(),
                                        new Membership(
                                                m.getId(),
                                                m.getTeamId(),
                                                m.getUserId(),
                                                m.getStatus(),
                                                m.getInvitationGeneration(),
                                                m.getVersion(),
                                                m.getAcceptedByUserId() == null
                                                        ? 0
                                                        : m.getAcceptedByUserId(),
                                                m.getInvitedAt(),
                                                m.getAcceptedAt()),
                                        new Rank(
                                                rank.getId(),
                                                m.getUserId(),
                                                sport,
                                                rank.getRatingPoints(),
                                                rank.getRankTier()));
                        players.add(
                                new RankedRosterCapturePrerequisites.PlayerEvidence(
                                        player,
                                        m.getInvitedByUserId(),
                                        auditProjection(audits.get(0)),
                                        auditProjection(audits.get(1))));
                    }
                    var allowed =
                            RankedRosterCapturePrerequisites.evaluate(
                                    new RankedRosterCapturePrerequisites.Scope(
                                            tournamentId, team.getId(), sport),
                                    new Actor(actor, true, Set.of(Permissions.REGISTER_TOURNAMENT)),
                                    new TournamentRegistrationEligibility.Tournament(
                                            tournamentId,
                                            sport,
                                            tournament.getCreatedBy().getId(),
                                            Boolean.TRUE.equals(tournament.getRanked()),
                                            tournament.getRegistrationStart(),
                                            tournament.getRegistrationEnd(),
                                            tournament.getRankEligibilityRule(),
                                            tournament.getMinRatingPoints(),
                                            tournament.getMaxRatingPoints()),
                                    new TournamentRegistrationEligibility.Team(
                                            team.getId(),
                                            sport,
                                            team.getOwnerUser().getId(),
                                            "ACTIVE".equals(team.getStatus())),
                                    command.memberUserIds(),
                                    command.memberUserIds().size(),
                                    players,
                                    reserved,
                                    false,
                                    now);
                    var entry =
                            RankedRegistrationEntryEntity.pending(tournamentId, team.getId(), now);
                    em.persist(entry);
                    em.flush();
                    require(
                            entry.getId() != null && entry.getId() > 0,
                            "GENERATED_REGISTRATION_ID_REQUIRED");
                    var header =
                            TournamentRosterCaptureEntity.capturing(
                                    entry.getId(),
                                    tournamentId,
                                    team.getId(),
                                    sport,
                                    actor,
                                    allowed.expectedCount(),
                                    now);
                    em.persist(header);
                    em.flush();
                    for (var row : allowed.eligibility().snapshots())
                        em.persist(TournamentRosterMemberEntity.capture(header, row));
                    em.flush();
                    var actual =
                            evidence.readMembers(header).stream()
                                    .map(
                                            p ->
                                                    new Snapshot(
                                                            p.user(),
                                                            p.membership(),
                                                            p.generation(),
                                                            p.rating(),
                                                            p.tier()))
                                    .toList();
                    require(
                            actual.equals(allowed.eligibility().snapshots()),
                            "PERSISTED_CAPTURE_INVENTORY_MISMATCH");
                    header.freeze();
                    em.flush();
                    em.refresh(header, LockModeType.PESSIMISTIC_WRITE);
                    require(
                            "FROZEN".equals(header.getCaptureState())
                                    && now.equals(header.getFrozenAt()),
                            INCOMPLETE);
                    var audit =
                            TournamentRegistrationAuditEntity.submit(
                                    header, command.commandId(), hash);
                    em.persist(audit);
                    em.flush();
                    authorize(actor, scope.lockedUser(actor), team);
                    return receipt(evidence.readCapture(entry, sport));
                });
    }

    public ApprovalReceipt approve(
            long tournamentId, long entryId, RankedRegistrationApprovalRequest command) {
        Objects.requireNonNull(command);
        if (tournamentId <= 0 || entryId <= 0)
            throw new IllegalArgumentException("INVALID_TOURNAMENT_REGISTRATION_COMMAND");
        cleanContext();
        long actor = actor();
        long sport =
                em.createQuery(
                                "select t.sport.id from Tournament t where t.id=:tournament",
                                Long.class)
                        .setParameter("tournament", tournamentId)
                        .getResultStream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        long teamHint =
                em.createQuery(
                                "select e.teamId from RankedRegistrationEntryEntity e where e.id=:entry and e.tournamentId=:tournament",
                                Long.class)
                        .setParameter("entry", entryId)
                        .setParameter("tournament", tournamentId)
                        .getResultStream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        return runner.execute(
                sport,
                null,
                scope -> {
                    scope.lockRank(actor);
                    var tournament =
                            em.find(
                                    com.sporthub.entity.Tournament.class,
                                    tournamentId,
                                    LockModeType.PESSIMISTIC_WRITE);
                    var team =
                            em.find(
                                    com.sporthub.entity.Team.class,
                                    teamHint,
                                    LockModeType.PESSIMISTIC_WRITE);
                    if (tournament == null || team == null)
                        throw new ResourceNotFoundException("Tournament or Team not found");
                    em.refresh(tournament, LockModeType.PESSIMISTIC_WRITE);
                    em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
                    require(
                            tournament.getId() == tournamentId
                                    && team.getId() == teamHint
                                    && tournament.getSport().getId() == sport
                                    && team.getSport().getId() == sport,
                            "REGISTRATION_ROUTING_CHANGED");
                    authorizeOrganizer(actor, scope.lockedUser(actor), tournament);
                    require(
                            Boolean.TRUE.equals(tournament.getRanked()),
                            "RANKED_TOURNAMENT_REQUIRED");
                    var entry =
                            em.find(
                                    RankedRegistrationEntryEntity.class,
                                    entryId,
                                    LockModeType.PESSIMISTIC_WRITE);
                    if (entry == null)
                        throw new ResourceNotFoundException("Registration not found");
                    em.refresh(entry, LockModeType.PESSIMISTIC_WRITE);
                    require(
                            entry.getId() == entryId
                                    && entry.getTournamentId() == tournamentId
                                    && entry.getTeamId() == teamHint,
                            "REGISTRATION_ROUTING_CHANGED");
                    var capture = evidence.readCapture(entry, sport);
                    String hash = approvalFingerprint(command, actor, capture);
                    var accepted =
                            em.createQuery(
                                            "select a from TournamentRegistrationAuditEntity a where a.commandId=:command",
                                            TournamentRegistrationAuditEntity.class)
                                    .setParameter("command", command.commandId())
                                    .getResultList();
                    require(accepted.size() <= 1, INCOMPLETE);
                    if (!accepted.isEmpty()) {
                        var a = accepted.getFirst();
                        require(
                                "APPROVE".equals(a.getEvent())
                                        && a.getActorId() == actor
                                        && a.getEntryId() == entryId
                                        && a.getTournamentId() == tournamentId
                                        && a.getTeamId() == teamHint
                                        && hash.equals(a.getCommandFingerprint()),
                                "REGISTRATION_COMMAND_INTENT_MISMATCH");
                        require(
                                capture.approval() != null
                                        && Objects.equals(capture.approval().getId(), a.getId()),
                                INCOMPLETE);
                        authorizeOrganizer(actor, scope.lockedUser(actor), tournament);
                        return approvalReceipt(capture);
                    }
                    require(capture.approval() == null, "REGISTRATION_VERSION_CHANGED_OR_LEGACY");
                    var h = capture.header();
                    var plan =
                            TournamentRegistrationEligibility.approval(
                                    new Actor(actor, true, Set.of(Permissions.MANAGE_TOURNAMENTS)),
                                    new TournamentRegistrationEligibility.Tournament(
                                            tournamentId,
                                            sport,
                                            tournament.getCreatedBy().getId(),
                                            true,
                                            tournament.getRegistrationStart(),
                                            tournament.getRegistrationEnd(),
                                            tournament.getRankEligibilityRule(),
                                            tournament.getMinRatingPoints(),
                                            tournament.getMaxRatingPoints()),
                                    new TournamentRegistrationEligibility.Team(
                                            teamHint,
                                            sport,
                                            team.getOwnerUser().getId(),
                                            "ACTIVE".equals(team.getStatus())),
                                    new Entry(
                                            entryId,
                                            tournamentId,
                                            teamHint,
                                            entry.getRegistrationStatus(),
                                            entry.getRegistrationVersion()),
                                    new FrozenCapture(
                                            entryId,
                                            tournamentId,
                                            teamHint,
                                            sport,
                                            h.getSubmittedBy(),
                                            h.getSubmittedAt(),
                                            h.getFrozenAt(),
                                            h.getCaptureState(),
                                            h.getExpectedCount(),
                                            capture.members().stream()
                                                    .map(
                                                            m ->
                                                                    new Snapshot(
                                                                            m.user(),
                                                                            m.membership(),
                                                                            m.generation(),
                                                                            m.rating(),
                                                                            m.tier()))
                                                    .toList()),
                                    command.expectedVersion());
                    require(
                            plan.previousVersion() == 1 && plan.nextVersion() == 2,
                            "REGISTRATION_VERSION_CHANGED_OR_LEGACY");
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    require(
                            !now.isBefore(h.getSubmittedAt()),
                            "INVALID_REGISTRATION_APPROVAL_TIME");
                    entry.approve(command.expectedVersion());
                    em.flush();
                    em.persist(
                            TournamentRegistrationAuditEntity.approve(
                                    h, actor, command.commandId(), hash, now));
                    em.flush();
                    em.refresh(entry, LockModeType.PESSIMISTIC_WRITE);
                    var verified = evidence.readCapture(entry, sport);
                    require(
                            verified.approval() != null
                                    && command.commandId()
                                            .equals(verified.approval().getCommandId())
                                    && hash.equals(verified.approval().getCommandFingerprint()),
                            INCOMPLETE);
                    authorizeOrganizer(actor, scope.lockedUser(actor), tournament);
                    return approvalReceipt(verified);
                });
    }

    private void cleanContext() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Sport writer requires its own clean transaction");
        Object resource =
                TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        if (resource instanceof EntityManagerHolder holder
                && holder.getEntityManager().unwrap(Session.class).isDirty())
            throw new IllegalStateException(
                    "Sport writer cannot discard a dirty persistence context");
    }

    static String fingerprint(
            RankedRegistrationCommandRequest c, long tournament, long actor, long sport) {
        var fields =
                new ArrayList<Object>(
                        List.of(
                                "JAVA_RANKED_REGISTRATION_SUBMIT_V1",
                                "SUBMIT",
                                actor,
                                tournament,
                                c.teamId(),
                                sport,
                                0,
                                c.memberUserIds().size()));
        fields.addAll(c.memberUserIds());
        return SeasonFingerprint.hash(fields);
    }

    private static long actor() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0)
            throw new SecurityException("TOURNAMENT_AUTHENTICATION_REQUIRED");
        return u.getId();
    }

    private void authorize(long actor, User user, com.sporthub.entity.Team team) {
        authorizeCurrent(
                actor,
                user,
                team.getOwnerUser() == null || team.getOwnerUser().getId() == null
                        ? 0
                        : team.getOwnerUser().getId(),
                Permissions.REGISTER_TOURNAMENT);
    }

    private void authorizeOrganizer(
            long actor, User user, com.sporthub.entity.Tournament tournament) {
        authorizeCurrent(
                actor,
                user,
                tournament.getCreatedBy() == null || tournament.getCreatedBy().getId() == null
                        ? 0
                        : tournament.getCreatedBy().getId(),
                Permissions.MANAGE_TOURNAMENTS);
    }

    private void authorizeCurrent(
            long actor, User user, long requiredOwnerOrCreator, String grant) {
        if (actor() != actor
                || user.getId() == null
                || user.getId() != actor
                || user.getStatus() != UserStatus.ACTIVE
                || requiredOwnerOrCreator != actor)
            throw new SecurityException("PERSISTED_TOURNAMENT_AUTHORITY_REQUIRED");
        if (!em.createNativeQuery(
                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=:actor AND BINARY r.name=:role FOR SHARE")
                .setParameter("actor", actor)
                .setParameter("role", Roles.ADMIN)
                .getResultList()
                .isEmpty()) return;
        if (em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:grant FOR SHARE")
                .setParameter("actor", actor)
                .setParameter("grant", grant)
                .getResultList()
                .isEmpty()) throw new SecurityException("PERSISTED_TOURNAMENT_AUTHORITY_REQUIRED");
    }

    private static void admission(
            com.sporthub.entity.Tournament t,
            com.sporthub.entity.Team team,
            long count,
            int members) {
        require("UPCOMING".equals(t.getStatus()), "TOURNAMENT_NOT_ACCEPTING_REGISTRATION");
        require(t.getMaxTeams() != null && t.getMaxTeams() > 0, "INVALID_TOURNAMENT_CAPACITY");
        require(count < t.getMaxTeams(), "TOURNAMENT_FULL");
        require(t.getEntryFee() != null && t.getEntryFee().signum() >= 0, "INVALID_TOURNAMENT_FEE");
        require(t.getEntryFee().signum() == 0, "REGISTRATION_PAYMENT_UNSUPPORTED");
        require("ACTIVE".equals(team.getStatus()), "TEAM_INACTIVE");
        Integer min = t.getMinPlayersPerTeam(), max = t.getMaxPlayersPerTeam();
        require(
                (min == null || min > 0)
                        && (max == null || max > 0)
                        && (min == null || max == null || min <= max),
                "INVALID_TOURNAMENT_ROSTER_SIZE");
        require(
                (min == null || members >= min) && (max == null || members <= max),
                "INVALID_TOURNAMENT_ROSTER_SIZE");
    }

    private void membershipCommand(TeamMembershipAuditEntity a) {
        require(
                a.getCommandId() != null
                        && a.getCommandFingerprint() != null
                        && a.getEvent() != null,
                "ACCEPTED_INVITATION_AUDITS_REQUIRED");
        try {
            require(
                    UUID.fromString(a.getCommandId()).toString().equals(a.getCommandId()),
                    "ACCEPTED_INVITATION_AUDITS_REQUIRED");
        } catch (IllegalArgumentException invalid) {
            throw new ConflictException("ACCEPTED_INVITATION_AUDITS_REQUIRED");
        }
        Operation op =
                switch (a.getEvent()) {
                    case "INVITE", "REINVITE" -> Operation.INVITE;
                    case "ACCEPT" -> Operation.ACCEPT;
                    default -> throw new ConflictException("ACCEPTED_INVITATION_AUDITS_REQUIRED");
                };
        var c =
                new JpaTeamMembershipWriter.Command(
                        a.getCommandId(),
                        op,
                        a.getTeamId(),
                        a.getSubjectUserId(),
                        a.getPreviousGeneration(),
                        a.getExpectedVersion(),
                        a.getReason());
        require(
                JpaTeamMembershipWriter.fingerprint(c, a.getActorUserId())
                        .equals(a.getCommandFingerprint()),
                "ACCEPTED_INVITATION_AUDITS_REQUIRED");
    }

    private static RankedRosterCapturePrerequisites.MembershipAudit auditProjection(
            TeamMembershipAuditEntity a) {
        return new RankedRosterCapturePrerequisites.MembershipAudit(
                a.getId() == null ? 0 : a.getId(),
                a.getTeamMemberId(),
                a.getTeamId(),
                a.getSubjectUserId(),
                a.getActorUserId(),
                a.getEvent(),
                a.getPreviousStatus(),
                a.getNewStatus(),
                a.getPreviousGeneration(),
                a.getNewGeneration(),
                a.getExpectedVersion(),
                a.getNewVersion(),
                a.getInvitedByUserId(),
                a.getInvitedAt(),
                a.getAcceptedByUserId(),
                a.getAcceptedAt(),
                a.getOccurredAt());
    }

    private static ApprovalReceipt approvalReceipt(Capture c) {
        var a = c.approval();
        require(a != null, INCOMPLETE);
        var h = c.header();
        return new ApprovalReceipt(
                "APPROVE_V1",
                Long.toString(a.getId()),
                a.getCommandId(),
                a.getCommandFingerprint(),
                "APPROVE",
                Long.toString(h.getEntryId()),
                Long.toString(h.getTournamentId()),
                Long.toString(h.getTeamId()),
                Long.toString(h.getSportId()),
                Long.toString(a.getActorId()),
                a.getPreviousStatus(),
                a.getNewStatus(),
                Long.toString(a.getExpectedVersion()),
                Long.toString(a.getNewVersion()),
                utc(a.getOccurredAt()),
                captureFingerprint(c),
                receipt(c));
    }

    private static Receipt receipt(Capture c) {
        var h = c.header();
        var a = c.audit();
        return new Receipt(
                "SUBMIT_V1",
                Long.toString(a.getId()),
                a.getCommandId(),
                a.getCommandFingerprint(),
                "SUBMIT",
                Long.toString(h.getEntryId()),
                Long.toString(h.getTournamentId()),
                Long.toString(h.getTeamId()),
                Long.toString(h.getSportId()),
                Long.toString(a.getActorId()),
                "PENDING",
                "1",
                new DateTimeFormatterBuilder()
                        .appendInstant(6)
                        .toFormatter()
                        .format(h.getSubmittedAt()),
                "FROZEN",
                h.getExpectedCount(),
                c.members().stream()
                        .map(
                                p ->
                                        new MemberReceipt(
                                                Long.toString(p.user()),
                                                Long.toString(p.membership()),
                                                Long.toString(p.generation()),
                                                p.rating(),
                                                p.tier()))
                        .toList());
    }

    private static boolean micros(Instant t) {
        return t != null && t.getNano() % 1000 == 0;
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw new ConflictException(code);
    }
}
