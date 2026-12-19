package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.constant.Permissions;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.*;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.*;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.require;

public final class RegistrationWorkflowV2 {
    private final EntityManager em;
    private final WorkflowTransaction transactions;
    private final Clock clock;
    private final OfficialEntryMaterializer official;
    private final ObjectMapper json =
            new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);

    public RegistrationWorkflowV2(EntityManager em, WorkflowTransaction transactions, Clock clock) {
        this.em = em;
        this.transactions = transactions;
        this.clock = clock;
        this.official = new OfficialEntryMaterializer(em);
    }

    public Receipt execute(long actor, long tournamentId, Command command) {
        if (actor <= 0 || tournamentId <= 0) throw new IllegalArgumentException("INVALID_SCOPE");
        boolean submitting = command.operation().equals("SUBMIT");
        require(!command.operation().equals("CLOSE_REGISTRATION"), "UNSUPPORTED_REVIEW_OPERATION");
        Row route = one("SELECT t.sport_id FROM tournaments t WHERE t.id=:id", "id", tournamentId);
        long team =
                submitting
                        ? command.teamId()
                        : one(
                                        "SELECT team_id FROM tournament_registration_requests WHERE id=:id AND tournament_id=:t",
                                        "id",
                                        command.targetId(),
                                        "t",
                                        tournamentId)
                                .n("team_id");
        long owner =
                one("SELECT owner_user_id FROM teams WHERE id=:id", "id", team).n("owner_user_id");
        List<Long> hint =
                submitting || command.operation().equals("AMEND")
                        ? command.memberUserIds()
                        : nominees(command.targetId(), null);
        var locks = new TreeSet<Long>(hint);
        locks.add(actor);
        locks.add(owner);
        return transactions.write(
                route.n("sport_id"),
                scope -> {
                    require(scope.entityManager() == em, "WORKFLOW_UNIT_CHANGED");
                    scope.lockUsers(locks);
                    Tournament tournament = scope.tournament(tournamentId);
                    Team currentTeam = scope.team(team);
                    require(currentTeam.getOwnerUser().getId() == owner, "OWNER_ROUTING_CHANGED");
                    boolean ownerCommand = submitting || command.operation().equals("AMEND");
                    authorize(
                            scope,
                            actor,
                            ownerCommand ? owner : tournament.getCreatedBy().getId(),
                            ownerCommand
                                    ? Permissions.REGISTER_TOURNAMENT
                                    : Permissions.MANAGE_TOURNAMENTS);
                    Row binding =
                            one(
                                    "SELECT season_id,registration_closed_at FROM tournament_season_bindings WHERE tournament_id=:id FOR UPDATE",
                                    "id",
                                    tournamentId);
                    var bound =
                            scope.seasons().stream()
                                    .filter(s -> s.getId() == binding.n("season_id"))
                                    .findFirst()
                                    .orElseThrow(
                                            () -> new ConflictException("BOUND_SEASON_MISSING"));
                    String digest =
                            command.fingerprint(
                                    actor, tournamentId, scope.sport().getId(), bound.getId());
                    var accepted =
                            rows(
                                    "SELECT command_id,operation,command_fingerprint,actor_user_id,request_id,expected_version,resulting_version,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,occurred_at FROM registration_workflow_commands WHERE command_id=:id",
                                    "id",
                                    command.commandId());
                    if (!accepted.isEmpty())
                        return retry(
                                accepted.getFirst(),
                                command,
                                actor,
                                tournamentId,
                                team,
                                bound.getId(),
                                digest);
                    var active =
                            SeasonRegistrationPolicy.active(
                                    scope.sport().getId(),
                                    scope.seasons().stream()
                                            .map(RankSeasonEntity::snapshot)
                                            .toList());
                    require(active.id() == binding.n("season_id"), "BOUND_SEASON_NOT_ACTIVE");
                    SeasonRegistrationPolicy.coverage(
                            scope.sport().getId(),
                            active,
                            tournament.getStartDate(),
                            tournament.getEndDate());
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    if (ownerCommand)
                        SeasonRegistrationPolicy.registrationOpen(
                                tournament.getStatus(),
                                tournament.getRegistrationStart(),
                                tournament.getRegistrationEnd(),
                                now,
                                binding.has("registration_closed_at"));
                    else
                        require(
                                "UPCOMING".equals(tournament.getStatus()),
                                "TOURNAMENT_NOT_REVIEWABLE");
                    require(
                            "ACTIVE".equals(currentTeam.getStatus())
                                    && scope.user(owner).getStatus() == UserStatus.ACTIVE,
                            "TEAM_OWNER_INACTIVE");
                    require(
                            tournament.getEntryFee() != null
                                    && tournament.getEntryFee().signum() == 0,
                            "PAYMENT_UNSUPPORTED");
                    require(
                            !submitting
                                    || scope.sport().getStatus() == com.sporthub.enums.SportStatus.ACTIVE,
                            "SPORT_INACTIVE");
                    trustedInventory(tournamentId);
                    Row request = null;
                    long id, version = 0, nomination = 0;
                    String status = null;
                    if (submitting) {
                        require(command.targetId() == tournamentId, "ROUTING_CHANGED");
                        require(
                                rows(
                                                "SELECT id FROM tournament_registration_requests WHERE tournament_id=:t AND team_id=:team",
                                                "t",
                                                tournamentId,
                                                "team",
                                                team)
                                        .isEmpty(),
                                "DUPLICATE_REGISTRATION");
                        id = 0;
                    } else {
                        request =
                                one(
                                        "SELECT * FROM tournament_registration_requests WHERE id=:id AND tournament_id=:t FOR UPDATE",
                                        "id",
                                        command.targetId(),
                                        "t",
                                        tournamentId);
                        require(
                                request.n("team_id") == team
                                        && request.n("season_id") == active.id()
                                        && request.n("sport_id") == scope.sport().getId()
                                        && request.bool("is_ranked")
                                                == Boolean.TRUE.equals(tournament.getRanked()),
                                "REGISTRATION_SCOPE_CHANGED");
                        id = request.n("id");
                        verifyHistory(id);
                        version = request.n("version");
                        nomination = request.n("nomination_version");
                        status = request.s("status");
                        if (!command.operation().equals("AMEND"))
                            require(
                                    nominees(id, nomination).equals(hint),
                                    "NOMINATIONS_CHANGED_RELOAD");
                    }
                    long approved =
                            number(
                                    "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id AND status='APPROVED'",
                                    "id",
                                    tournamentId);
                    var decision =
                            SeasonRegistrationPolicy.transition(
                                    Operation.valueOf(command.operation()),
                                    status,
                                    version,
                                    nomination,
                                    command.expectedVersion(),
                                    approved,
                                    tournament.getMaxTeams() == null ? 0 : tournament.getMaxTeams(),
                                    command.reason());
                    List<Long> selected =
                            ownerCommand || command.operation().equals("APPROVE")
                                    ? SeasonRegistrationPolicy.nominees(
                                            ownerCommand ? command.memberUserIds() : hint,
                                            tournament.getMinPlayersPerTeam() == null
                                                    ? 1
                                                    : tournament.getMinPlayersPerTeam(),
                                            tournament.getMaxPlayersPerTeam() == null
                                                    ? 100
                                                    : tournament.getMaxPlayersPerTeam())
                                    : hint;
                    List<FrozenPlayer> frozen = List.of();
                    String rosterDigest = null;
                    if (ownerCommand || decision.capturesRoster()) {
                        boolean ratingLimits =
                                tournament.getMinRatingPoints() != null
                                        || tournament.getMaxRatingPoints() != null;
                        var members =
                                loadMembers(
                                        scope,
                                        team,
                                        selected,
                                        now,
                                        Boolean.TRUE.equals(tournament.getRanked())
                                                && (decision.capturesRoster() || ratingLimits),
                                        active);
                        if (ratingLimits)
                            for (var member : members) {
                                require(member.rank() != null, "EXISTING_RANK_REQUIRED");
                                com.sporthub.domain.tournament.TournamentRegistrationEligibility
                                        .requireRatingWithin(
                                                tournament.getMinRatingPoints(),
                                                tournament.getMaxRatingPoints(),
                                                member.rank().ratingPoints());
                            }
                        if (decision.capturesRoster())
                            frozen =
                                    SeasonRegistrationPolicy.capture(
                                            Boolean.TRUE.equals(tournament.getRanked()),
                                            active,
                                            scope.sport().getId(),
                                            selected,
                                            members,
                                            now);
                    }
                    if (submitting) {
                        update(
                                "INSERT INTO tournament_registration_requests(tournament_id,team_id,sport_id,season_id,is_ranked,version,nomination_version,status,submitted_by,submitted_at) VALUES(:t,:team,:sport,:season,:ranked,1,1,'PENDING',:actor,:now)",
                                "t",
                                tournamentId,
                                "team",
                                team,
                                "sport",
                                scope.sport().getId(),
                                "season",
                                active.id(),
                                "ranked",
                                tournament.getRanked(),
                                "actor",
                                actor,
                                "now",
                                Timestamp.from(now));
                        id = number("SELECT LAST_INSERT_ID() AS value");
                    } else if (command.operation().equals("AMEND")) {
                        require(
                                update(
                                                "UPDATE tournament_registration_requests SET version=:next,nomination_version=:next WHERE id=:id AND version=:expected AND status='PENDING'",
                                                "next",
                                                decision.newVersion(),
                                                "id",
                                                id,
                                                "expected",
                                                version)
                                        == 1,
                                "STALE_REGISTRATION");
                    }
                    if (ownerCommand) {
                        for (long user : selected)
                            update(
                                    "INSERT INTO tournament_registration_nominations(request_id,nomination_version,user_id,nominated_by,nominated_at) VALUES(:id,:v,:user,:actor,:now)",
                                    "id",
                                    id,
                                    "v",
                                    decision.nominationVersion(),
                                    "user",
                                    user,
                                    "actor",
                                    actor,
                                    "now",
                                    Timestamp.from(now));
                    }
                    if (decision.capturesRoster()) {
                        var fields =
                                new ArrayList<Object>(
                                        List.of(
                                                SeasonRegistrationProtocol.VERSION,
                                                "FROZEN",
                                                id,
                                                tournamentId,
                                                team,
                                                scope.sport().getId(),
                                                active.id(),
                                                actor,
                                                now,
                                                decision.newVersion(),
                                                frozen.size()));
                        for (var member : frozen)
                            fields.addAll(
                                    Arrays.asList(
                                            member.userId(),
                                            member.membershipId(),
                                            member.generation(),
                                            member.ranked(),
                                            member.rankId(),
                                            member.enrollmentId(),
                                            member.rating(),
                                            member.tier()));
                        rosterDigest = SeasonRegistrationProtocol.digest(fields);
                        update(
                                "INSERT INTO tournament_approved_rosters(request_id,tournament_id,team_id,sport_id,season_id,is_ranked,nomination_version,approval_version,approved_by,approved_at,member_count,capture_state,roster_fingerprint) VALUES(:id,:t,:team,:sport,:season,:ranked,:nom,:version,:actor,:now,:count,'CAPTURING',:digest)",
                                "id",
                                id,
                                "t",
                                tournamentId,
                                "team",
                                team,
                                "sport",
                                scope.sport().getId(),
                                "season",
                                active.id(),
                                "ranked",
                                tournament.getRanked(),
                                "nom",
                                nomination,
                                "version",
                                decision.newVersion(),
                                "actor",
                                actor,
                                "now",
                                Timestamp.from(now),
                                "count",
                                frozen.size(),
                                "digest",
                                rosterDigest);
                        for (var member : frozen)
                            update(
                                    "INSERT INTO tournament_approved_players(request_id,tournament_id,team_id,sport_id,season_id,user_id,membership_id,membership_generation,is_ranked,rank_id,enrollment_id,rating_points,rank_tier) VALUES(:id,:t,:team,:sport,:season,:user,:member,:generation,:ranked,:rank,:enrollment,:rating,:tier)",
                                    "id",
                                    id,
                                    "t",
                                    tournamentId,
                                    "team",
                                    team,
                                    "sport",
                                    scope.sport().getId(),
                                    "season",
                                    active.id(),
                                    "user",
                                    member.userId(),
                                    "member",
                                    member.membershipId(),
                                    "generation",
                                    member.generation(),
                                    "ranked",
                                    member.ranked(),
                                    "rank",
                                    member.rankId(),
                                    "enrollment",
                                    member.enrollmentId(),
                                    "rating",
                                    member.rating(),
                                    "tier",
                                    member.tier());
                        require(
                                number(
                                                "SELECT COUNT(*) FROM tournament_approved_players WHERE request_id=:id",
                                                "id",
                                                id)
                                        == frozen.size(),
                                "INCOMPLETE_APPROVAL_CAPTURE");
                        update(
                                "UPDATE tournament_approved_rosters SET capture_state='FROZEN' WHERE request_id=:id AND capture_state='CAPTURING'",
                                "id",
                                id);
                    }
                    if (command.operation().equals("APPROVE")
                            || command.operation().equals("REJECT"))
                        require(
                                update(
                                                "UPDATE tournament_registration_requests SET version=:v,status=:status,reviewed_by=:actor,reviewed_at=:now,rejection_reason=:reason WHERE id=:id AND version=:expected AND status='PENDING'",
                                                "v",
                                                decision.newVersion(),
                                                "status",
                                                decision.newStatus(),
                                                "actor",
                                                actor,
                                                "now",
                                                Timestamp.from(now),
                                                "reason",
                                                decision.reason(),
                                                "id",
                                                id,
                                                "expected",
                                                version)
                                        == 1,
                                "STALE_REGISTRATION");
                    var receipt =
                            new Receipt(
                                    SeasonRegistrationProtocol.VERSION,
                                    command.commandId(),
                                    command.operation(),
                                    digest,
                                    command.commandId(),
                                    Long.toString(id),
                                    Long.toString(tournamentId),
                                    Long.toString(team),
                                    Long.toString(active.id()),
                                    decision.previousStatus(),
                                    decision.newStatus(),
                                    command.expectedVersion(),
                                    decision.newVersion(),
                                    decision.nominationVersion(),
                                    now,
                                    decision.reason(),
                                    rosterDigest,
                                    frozen);
                    update(
                            "INSERT INTO registration_workflow_commands(command_id,operation,command_fingerprint,actor_user_id,request_id,expected_version,resulting_version,receipt_json,occurred_at) VALUES(:command,:op,:digest,:actor,:id,:expected,:version,:receipt,:now)",
                            "command",
                            command.commandId(),
                            "op",
                            command.operation(),
                            "digest",
                            digest,
                            "actor",
                            actor,
                            "id",
                            id,
                            "expected",
                            command.expectedVersion(),
                            "version",
                            decision.newVersion(),
                            "receipt",
                            encode(receipt),
                            "now",
                            Timestamp.from(now));
                    em.flush();
                    verifyHistory(id);
                    if (decision.capturesRoster()) {
                        require(
                                verifiedFrozen(id).equals(frozen),
                                "FROZEN_ROSTER_READBACK_MISMATCH");
                        official.materialize(receipt, scope.sport().getId(), this);
                        trustedInventory(tournamentId);
                    }
                    authorize(
                            scope,
                            actor,
                            ownerCommand ? owner : tournament.getCreatedBy().getId(),
                            ownerCommand
                                    ? Permissions.REGISTER_TOURNAMENT
                                    : Permissions.MANAGE_TOURNAMENTS);
                    return receipt;
                });
    }

    public record ApprovalPreview(
            String registrationId,
            String expectedVersion,
            String seasonId,
            boolean ranked,
            Instant observedAt,
            List<FrozenPlayer> proposedPlayers,
            boolean frozen) {}

    public ApprovalPreview preview(long actor, long tournamentId, long id) {
        if (actor <= 0 || tournamentId <= 0 || id <= 0)
            throw new IllegalArgumentException("INVALID_PREVIEW_SCOPE");
        Row hint =
                one(
                        "SELECT sport_id,team_id FROM tournament_registration_requests WHERE id=:id AND tournament_id=:t",
                        "id",
                        id,
                        "t",
                        tournamentId);
        long team = hint.n("team_id"),
                owner =
                        one("SELECT owner_user_id FROM teams WHERE id=:id", "id", team)
                                .n("owner_user_id");
        var selected = nominees(id, null);
        var users = new TreeSet<>(selected);
        users.add(actor);
        users.add(owner);
        return transactions.write(
                hint.n("sport_id"),
                scope -> {
                    scope.lockUsers(users);
                    var tournament = scope.tournament(tournamentId);
                    var current = scope.team(team);
                    require(current.getOwnerUser().getId() == owner, "OWNER_ROUTING_CHANGED");
                    authorize(
                            scope,
                            actor,
                            tournament.getCreatedBy().getId(),
                            Permissions.MANAGE_TOURNAMENTS);
                    var request =
                            one(
                                    "SELECT * FROM tournament_registration_requests WHERE id=:id FOR UPDATE",
                                    "id",
                                    id);
                    verifyHistory(id);
                    require(
                            "PENDING".equals(request.s("status"))
                                    && nominees(id, null).equals(selected),
                            "STALE_REGISTRATION");
                    require(
                            "UPCOMING".equals(tournament.getStatus())
                                    && "ACTIVE".equals(current.getStatus())
                                    && scope.user(owner).getStatus() == UserStatus.ACTIVE,
                            "TOURNAMENT_TEAM_NOT_ELIGIBLE");
                    var active =
                            SeasonRegistrationPolicy.active(
                                    scope.sport().getId(),
                                    scope.seasons().stream()
                                            .map(RankSeasonEntity::snapshot)
                                            .toList());
                    require(active.id() == request.n("season_id"), "BOUND_SEASON_NOT_ACTIVE");
                    SeasonRegistrationPolicy.coverage(
                            scope.sport().getId(),
                            active,
                            tournament.getStartDate(),
                            tournament.getEndDate());
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    var frozen =
                            SeasonRegistrationPolicy.capture(
                                    request.bool("is_ranked"),
                                    active,
                                    scope.sport().getId(),
                                    selected,
                                    loadMembers(
                                            scope,
                                            team,
                                            selected,
                                            now,
                                            request.bool("is_ranked"),
                                            active),
                                    now);
                    for (var player : frozen)
                        if (player.ranked())
                            com.sporthub.domain.tournament.TournamentRegistrationEligibility
                                    .requireRatingWithin(
                                            tournament.getMinRatingPoints(),
                                            tournament.getMaxRatingPoints(),
                                            player.rating());
                    return new ApprovalPreview(
                            Long.toString(id),
                            Long.toString(request.n("version")),
                            Long.toString(active.id()),
                            request.bool("is_ranked"),
                            now,
                            frozen,
                            false);
                });
    }

    public record Entry(
            String id,
            String teamId,
            String status,
            String version,
            String nominationVersion,
            List<String> nominatedUserIds,
            String rejectionReason,
            List<FrozenPlayer> frozenPlayers) {}

    public record OwnRegistration(
            String tournamentId, String teamId, String seasonId, List<Entry> content) {}

    public record NominationRecovery(Receipt receipt, List<String> memberUserIds) {}

    public NominationRecovery recoverNomination(
            long actor, long tournamentId, long teamId, String commandId) {
        if (actor <= 0
                || tournamentId <= 0
                || teamId <= 0
                || commandId == null
                || !commandId.matches(
                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("INVALID_RECOVERY_SCOPE");
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournamentId)
                        .n("sport_id");
        return transactions.write(
                sport,
                scope -> {
                    require(scope.entityManager() == em, "WORKFLOW_UNIT_CHANGED");
                    scope.lockUsers(List.of(actor));
                    var tournament = scope.tournament(tournamentId);
                    var team = scope.team(teamId);
                    authorize(
                            scope,
                            actor,
                            team.getOwnerUser().getId(),
                            Permissions.REGISTER_TOURNAMENT);
                    Row request =
                            one(
                                    "SELECT * FROM tournament_registration_requests WHERE tournament_id=:t AND team_id=:team",
                                    "t",
                                    tournamentId,
                                    "team",
                                    teamId);
                    long id = request.n("id"), season = request.n("season_id");
                    Row binding =
                            one(
                                    "SELECT season_id FROM tournament_season_bindings WHERE tournament_id=:id",
                                    "id",
                                    tournamentId);
                    require(
                            request.n("tournament_id") == tournamentId
                                    && request.n("team_id") == teamId
                                    && request.n("sport_id") == scope.sport().getId()
                                    && binding.n("season_id") == season
                                    && scope.seasons().stream().anyMatch(s -> s.getId() == season)
                                    && request.bool("is_ranked")
                                            == Boolean.TRUE.equals(tournament.getRanked()),
                            "RECOVERY_SCOPE_CHANGED");
                    Row audit =
                            one(
                                    "SELECT command_id,operation,command_fingerprint,actor_user_id,request_id,expected_version,resulting_version,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,occurred_at FROM registration_workflow_commands WHERE command_id=:command AND request_id=:id AND actor_user_id=:actor",
                                    "command",
                                    commandId,
                                    "id",
                                    id,
                                    "actor",
                                    actor);
                    require(
                            audit.s("command_id").equals(commandId)
                                    && audit.n("request_id") == id
                                    && audit.n("actor_user_id") == actor
                                    && Set.of("SUBMIT", "AMEND").contains(audit.s("operation")),
                            "RECOVERY_COMMAND_SCOPE_CHANGED");
                    Receipt stored;
                    try {
                        stored = json.readValue(audit.s("receipt_json"), Receipt.class);
                        if (stored == null) throw new IllegalArgumentException();
                    } catch (Exception corrupt) {
                        throw new ConflictException("CORRUPT_COMMAND_RECEIPT");
                    }

                    verifyHistory(id);
                    var selected = nominees(id, stored.nominationVersion());
                    boolean submit = audit.s("operation").equals("SUBMIT");
                    var original =
                            new Command(
                                    commandId,
                                    audit.s("operation"),
                                    submit ? tournamentId : id,
                                    submit ? teamId : 0,
                                    audit.n("expected_version"),
                                    selected,
                                    null);
                    Receipt accepted =
                            retry(
                                    audit,
                                    original,
                                    actor,
                                    tournamentId,
                                    teamId,
                                    season,
                                    original.fingerprint(actor, tournamentId, sport, season));
                    authorize(
                            scope,
                            actor,
                            team.getOwnerUser().getId(),
                            Permissions.REGISTER_TOURNAMENT);
                    return new NominationRecovery(
                            accepted, selected.stream().map(Object::toString).toList());
                });
    }

    public record EligiblePlayer(String userId, String membershipId, String generation) {}

    public record Preparation(
            String tournamentId,
            String teamId,
            String seasonId,
            int minimum,
            int maximum,
            List<EligiblePlayer> players,
            Instant observedAt) {}

    public Preparation prepare(long actor, long tournamentId, long teamId) {
        if (actor <= 0 || tournamentId <= 0 || teamId <= 0)
            throw new IllegalArgumentException("INVALID_PREPARATION_SCOPE");
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournamentId)
                        .n("sport_id");
        var hint =
                em.createQuery(
                                "select m.userId from TeamMembershipEntity m where m.teamId=:team and m.status=:status order by m.userId",
                                Long.class)
                        .setParameter("team", teamId)
                        .setParameter(
                                "status",
                                com.sporthub.domain.team.TeamMembershipPolicy.Status.ACTIVE)
                        .getResultList();
        if (hint.size() > 100) throw new ConflictException("PREPARATION_ROSTER_LIMIT");
        var users = new TreeSet<Long>(hint);
        users.add(actor);
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(users);
                    var tournament = scope.tournament(tournamentId);
                    var team = scope.team(teamId);
                    authorize(
                            scope,
                            actor,
                            team.getOwnerUser().getId(),
                            Permissions.REGISTER_TOURNAMENT);
                    require("ACTIVE".equals(team.getStatus()), "TEAM_SPORT_INACTIVE");
                    if (scope.sport().getStatus() != com.sporthub.enums.SportStatus.ACTIVE)
                        require(
                                !rows(
                                                "SELECT id FROM tournament_registration_requests WHERE tournament_id=:t AND team_id=:team",
                                                "t", tournamentId, "team", teamId)
                                        .isEmpty(),
                                "SPORT_INACTIVE");
                    var binding =
                            one(
                                    "SELECT season_id,registration_closed_at FROM tournament_season_bindings WHERE tournament_id=:id FOR UPDATE",
                                    "id",
                                    tournamentId);
                    var season =
                            SeasonRegistrationPolicy.active(
                                    sport,
                                    scope.seasons().stream()
                                            .map(RankSeasonEntity::snapshot)
                                            .toList());
                    require(season.id() == binding.n("season_id"), "BOUND_SEASON_NOT_ACTIVE");
                    SeasonRegistrationPolicy.coverage(
                            sport, season, tournament.getStartDate(), tournament.getEndDate());
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    SeasonRegistrationPolicy.registrationOpen(
                            tournament.getStatus(),
                            tournament.getRegistrationStart(),
                            tournament.getRegistrationEnd(),
                            now,
                            binding.has("registration_closed_at"));
                    require(
                            tournament.getEntryFee() != null
                                    && tournament.getEntryFee().signum() == 0,
                            "PAYMENT_UNSUPPORTED");
                    trustedInventory(tournamentId);
                    var current =
                            em.createQuery(
                                            "select m.userId from TeamMembershipEntity m where m.teamId=:team and m.status=:status order by m.userId",
                                            Long.class)
                                    .setParameter("team", teamId)
                                    .setParameter(
                                            "status",
                                            com.sporthub.domain.team.TeamMembershipPolicy.Status
                                                    .ACTIVE)
                                    .getResultList();
                    require(current.equals(hint), "MEMBERSHIP_INVENTORY_CHANGED");

                    var candidates =
                            hint.stream()
                                    .filter(id -> scope.user(id).getStatus() == UserStatus.ACTIVE)
                                    .toList();
                    var members =
                            candidates.isEmpty()
                                    ? List.<Member>of()
                                    : loadMembers(scope, teamId, candidates, now, false, season);
                    var players =
                            members.stream()
                                    .map(
                                            m ->
                                                    new EligiblePlayer(
                                                            Long.toString(m.userId()),
                                                            Long.toString(m.membershipId()),
                                                            Long.toString(m.generation())))
                                    .toList();
                    int minimum =
                            tournament.getMinPlayersPerTeam() == null
                                    ? 1
                                    : tournament.getMinPlayersPerTeam();
                    int maximum =
                            tournament.getMaxPlayersPerTeam() == null
                                    ? 100
                                    : tournament.getMaxPlayersPerTeam();
                    require(
                            minimum >= 1 && maximum >= minimum && maximum <= 100,
                            "INVALID_ROSTER_BOUNDS");
                    return new Preparation(
                            Long.toString(tournamentId),
                            Long.toString(teamId),
                            Long.toString(season.id()),
                            minimum,
                            maximum,
                            players,
                            now);
                });
    }

    public OwnRegistration own(long actor, long tournamentId, long teamId) {
        if (actor <= 0 || tournamentId <= 0 || teamId <= 0)
            throw new IllegalArgumentException("INVALID_OWN_REGISTRATION_SCOPE");
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournamentId)
                        .n("sport_id");
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(List.of(actor));
                    scope.tournament(tournamentId);
                    var team = scope.team(teamId);
                    authorize(
                            scope,
                            actor,
                            team.getOwnerUser().getId(),
                            Permissions.REGISTER_TOURNAMENT);
                    var binding =
                            one(
                                    "SELECT season_id FROM tournament_season_bindings WHERE tournament_id=:id",
                                    "id",
                                    tournamentId);
                    var requests =
                            rows(
                                    "SELECT * FROM tournament_registration_requests WHERE tournament_id=:id AND team_id=:team",
                                    "id",
                                    tournamentId,
                                    "team",
                                    teamId);
                    require(requests.size() <= 1, "DUPLICATE_REGISTRATION");
                    var result =
                            requests.stream()
                                    .map(
                                            row -> {
                                                long id = row.n("id");
                                                verifyHistory(id);
                                                return new Entry(
                                                        Long.toString(id),
                                                        Long.toString(teamId),
                                                        row.s("status"),
                                                        Long.toString(row.n("version")),
                                                        Long.toString(row.n("nomination_version")),
                                                        nominees(id, null).stream()
                                                                .map(Object::toString)
                                                                .toList(),
                                                        row.s("rejection_reason"),
                                                        "APPROVED".equals(row.s("status"))
                                                                ? verifiedFrozen(id)
                                                                : List.of());
                                            })
                                    .toList();
                    return new OwnRegistration(
                            Long.toString(tournamentId),
                            Long.toString(teamId),
                            Long.toString(binding.n("season_id")),
                            result);
                });
    }

    public record Inventory(
            String tournamentId,
            String seasonId,
            String pending,
            String approved,
            String rejected,
            String maximum,
            boolean closed,
            String closeVersion,
            boolean readyForStart,
            List<Entry> content,
            int page,
            int size,
            String total) {}

    public Inventory inventory(long actor, long tournamentId, String status, int page, int size) {
        if (actor <= 0
                || tournamentId <= 0
                || page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size
                || status != null && !Set.of("PENDING", "APPROVED", "REJECTED").contains(status))
            throw new IllegalArgumentException("INVALID_WORKFLOW_PAGE");
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournamentId)
                        .n("sport_id");
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(List.of(actor));
                    var tournament = scope.tournament(tournamentId);
                    authorize(
                            scope,
                            actor,
                            tournament.getCreatedBy().getId(),
                            Permissions.MANAGE_TOURNAMENTS);
                    Row binding =
                            one(
                                    "SELECT * FROM tournament_season_bindings WHERE tournament_id=:id",
                                    "id",
                                    tournamentId);
                    trustedInventory(tournamentId);
                    long pending =
                            number(
                                    "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id AND status='PENDING'",
                                    "id",
                                    tournamentId);
                    long approved =
                            number(
                                    "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id AND status='APPROVED'",
                                    "id",
                                    tournamentId);
                    long rejected =
                            number(
                                    "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id AND status='REJECTED'",
                                    "id",
                                    tournamentId);
                    String filter = status == null ? "" : " AND status=:status";
                    var query =
                            em.createNativeQuery(
                                            "SELECT id FROM tournament_registration_requests WHERE tournament_id=:id"
                                                    + filter
                                                    + " ORDER BY id")
                                    .setParameter("id", tournamentId)
                                    .setFirstResult(page * size)
                                    .setMaxResults(size);
                    if (status != null) query.setParameter("status", status);
                    @SuppressWarnings("unchecked")
                    List<Number> ids = query.getResultList();
                    var content =
                            ids.stream()
                                    .map(
                                            n -> {
                                                long id = n.longValue();
                                                verifyHistory(id);
                                                Row r =
                                                        one(
                                                                "SELECT * FROM tournament_registration_requests WHERE id=:id",
                                                                "id",
                                                                id);
                                                return new Entry(
                                                        Long.toString(id),
                                                        Long.toString(r.n("team_id")),
                                                        r.s("status"),
                                                        Long.toString(r.n("version")),
                                                        Long.toString(r.n("nomination_version")),
                                                        nominees(id, null).stream()
                                                                .map(Object::toString)
                                                                .toList(),
                                                        r.s("rejection_reason"),
                                                        "APPROVED".equals(r.s("status"))
                                                                ? verifiedFrozen(id)
                                                                : List.of());
                                            })
                                    .toList();
                    long total =
                            status == null
                                    ? pending + approved + rejected
                                    : switch (status) {
                                        case "PENDING" -> pending;
                                        case "APPROVED" -> approved;
                                        default -> rejected;
                                    };

                    return new Inventory(
                            Long.toString(tournamentId),
                            Long.toString(binding.n("season_id")),
                            Long.toString(pending),
                            Long.toString(approved),
                            Long.toString(rejected),
                            Objects.toString(tournament.getMaxTeams(), "0"),
                            binding.has("registration_closed_at"),
                            Long.toString(binding.n("close_version")),
                            false,
                            content,
                            page,
                            size,
                            Long.toString(total));
                });
    }

    public record CloseReceipt(
            String protocol,
            String commandId,
            String fingerprint,
            String tournamentId,
            String seasonId,
            String version,
            Instant occurredAt) {}

    public CloseReceipt closeRegistration(long actor, long tournamentId, Command command) {
        if (actor <= 0
                || tournamentId <= 0
                || !command.operation().equals("CLOSE_REGISTRATION")
                || command.targetId() != tournamentId)
            throw new IllegalArgumentException("INVALID_CLOSURE_SCOPE");
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournamentId)
                        .n("sport_id");
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(List.of(actor));
                    var tournament = scope.tournament(tournamentId);
                    authorize(
                            scope,
                            actor,
                            tournament.getCreatedBy().getId(),
                            Permissions.MANAGE_TOURNAMENTS);
                    Row binding =
                            one(
                                    "SELECT * FROM tournament_season_bindings WHERE tournament_id=:id FOR UPDATE",
                                    "id",
                                    tournamentId);
                    String hash =
                            command.fingerprint(actor, tournamentId, sport, binding.n("season_id"));
                    var saved =
                            rows(
                                    "SELECT tournament_id,command_id,command_fingerprint,actor_user_id,expected_version,resulting_version,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,occurred_at FROM tournament_registration_closures WHERE command_id=:command",
                                    "command",
                                    command.commandId());
                    if (!saved.isEmpty()) {
                        Row row = saved.getFirst();
                        require(
                                row.n("tournament_id") == tournamentId
                                        && row.n("actor_user_id") == actor
                                        && row.s("command_fingerprint").equals(hash)
                                        && row.n("expected_version") == command.expectedVersion(),
                                "CLOSURE_COMMAND_CONFLICT");
                        try {
                            var receipt = json.readValue(row.s("receipt_json"), CloseReceipt.class);
                            require(
                                    receipt.protocol().equals(SeasonRegistrationProtocol.VERSION)
                                            && receipt.commandId().equals(command.commandId())
                                            && receipt.fingerprint().equals(hash)
                                            && receipt.tournamentId()
                                                    .equals(Long.toString(tournamentId))
                                            && receipt.seasonId()
                                                    .equals(Long.toString(binding.n("season_id")))
                                            && receipt.version().equals("2")
                                            && receipt.occurredAt()
                                                    .equals(binding.time("registration_closed_at"))
                                            && receipt.occurredAt().equals(row.time("occurred_at")),
                                    "CORRUPT_CLOSURE_RECEIPT");
                            return receipt;
                        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
                            throw new ConflictException("CORRUPT_CLOSURE_RECEIPT");
                        }
                    }
                    require(
                            "UPCOMING".equals(tournament.getStatus())
                                    && !binding.has("registration_closed_at")
                                    && binding.n("close_version") == command.expectedVersion()
                                    && command.expectedVersion() == 1,
                            "STALE_REGISTRATION_CLOSURE");
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    var receipt =
                            new CloseReceipt(
                                    SeasonRegistrationProtocol.VERSION,
                                    command.commandId(),
                                    hash,
                                    Long.toString(tournamentId),
                                    Long.toString(binding.n("season_id")),
                                    "2",
                                    now);
                    require(
                            update(
                                            "UPDATE tournament_season_bindings SET registration_closed_at=:now,close_version=2 WHERE tournament_id=:id AND close_version=1 AND registration_closed_at IS NULL",
                                            "now",
                                            Timestamp.from(now),
                                            "id",
                                            tournamentId)
                                    == 1,
                            "STALE_REGISTRATION_CLOSURE");
                    update(
                            "INSERT INTO tournament_registration_closures(tournament_id,command_id,command_fingerprint,actor_user_id,expected_version,resulting_version,receipt_json,occurred_at) VALUES(:id,:command,:hash,:actor,1,2,:receipt,:now)",
                            "id",
                            tournamentId,
                            "command",
                            command.commandId(),
                            "hash",
                            hash,
                            "actor",
                            actor,
                            "receipt",
                            encode(receipt),
                            "now",
                            Timestamp.from(now));
                    return receipt;
                });
    }

    private List<Member> loadMembers(
            WorkflowTransaction.Locked scope,
            long team,
            List<Long> ids,
            Instant now,
            boolean ranked,
            Season season) {
        var rows =
                em.createQuery(
                                "select m from TeamMembershipEntity m where m.teamId=:team and m.userId in :users order by m.id",
                                TeamMembershipEntity.class)
                        .setParameter("team", team)
                        .setParameter("users", ids)
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .getResultList();
        require(rows.size() == ids.size(), "INCOMPLETE_MEMBERSHIP");
        var result = new ArrayList<Member>();
        for (var m : rows) {
            em.refresh(m, LockModeType.PESSIMISTIC_WRITE);
            require(scope.user(m.getUserId()).getStatus() == UserStatus.ACTIVE, "NOMINEE_INACTIVE");
            require(
                    m.getStatus() == com.sporthub.domain.team.TeamMembershipPolicy.Status.ACTIVE,
                    "NOMINEE_MEMBERSHIP_NOT_ACTIVE");
            WorkflowMembershipProof.verify(em, m, now);
            Rank rank = null;
            Enrollment enrollment = null;
            Long enrollmentId = null;
            if (ranked) {
                var actual =
                        scope.rank(m.getUserId())
                                .orElseThrow(() -> new ConflictException("EXISTING_RANK_REQUIRED"));
                rank =
                        new Rank(
                                actual.getId(),
                                m.getUserId(),
                                scope.sport().getId(),
                                actual.getRatingPoints(),
                                actual.getRankTier(),
                                actual.getRankedMatches(),
                                actual.getWins(),
                                actual.getLosses(),
                                actual.getDraws());
                var en =
                        em.createQuery(
                                        "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                        UserSeasonEnrollmentEntity.class)
                                .setParameter("season", season.id())
                                .setParameter("user", m.getUserId())
                                .getResultList();
                require(en.size() == 1, "EXACT_SEASON_ENROLLMENT_REQUIRED");
                enrollment = en.getFirst().snapshot();
                enrollmentId = en.getFirst().getId();
            }
            result.add(
                    new Member(
                            m.getUserId(),
                            m.getId(),
                            m.getInvitationGeneration(),
                            m.getStatus()
                                    == com.sporthub.domain.team.TeamMembershipPolicy.Status.ACTIVE,
                            m.getAcceptedByUserId(),
                            m.getAcceptedAt(),
                            true,
                            rank,
                            enrollment,
                            enrollmentId));
        }
        return List.copyOf(result);
    }

    private Receipt retry(
            Row audit,
            Command command,
            long actor,
            long tournament,
            long team,
            long season,
            String digest) {
        require(
                audit.n("actor_user_id") == actor
                        && audit.s("operation").equals(command.operation())
                        && audit.s("command_fingerprint").equals(digest),
                "COMMAND_INTENT_CONFLICT");
        Receipt receipt;
        try {
            receipt = json.readValue(audit.s("receipt_json"), Receipt.class);
        } catch (Exception corrupt) {
            throw new ConflictException("CORRUPT_COMMAND_RECEIPT");
        }
        require(
                receipt.commandId().equals(command.commandId())
                        && receipt.operation().equals(command.operation())
                        && receipt.fingerprint().equals(digest)
                        && receipt.tournamentId().equals(Long.toString(tournament))
                        && receipt.teamId().equals(Long.toString(team))
                        && receipt.seasonId().equals(Long.toString(season))
                        && receipt.registrationId().equals(Long.toString(audit.n("request_id")))
                        && receipt.expectedVersion() == command.expectedVersion()
                        && receipt.version() == audit.n("resulting_version"),
                "CORRUPT_COMMAND_RECEIPT");
        verifyHistory(audit.n("request_id"));
        if (command.operation().equals("SUBMIT") || command.operation().equals("AMEND"))
            require(
                    nominees(audit.n("request_id"), receipt.nominationVersion())
                            .equals(command.memberUserIds()),
                    "CORRUPT_NOMINATION_HISTORY");
        if (command.operation().equals("APPROVE")) {
            require(
                    verifiedFrozen(audit.n("request_id")).equals(receipt.frozenPlayers()),
                    "CORRUPT_FROZEN_HISTORY");
            official.reconcile(receipt, this);
            trustedInventory(tournament);
        }
        return receipt;
    }

    public List<FrozenPlayer> verifiedFrozen(long id) {
        Row h = one("SELECT * FROM tournament_approved_rosters WHERE request_id=:id", "id", id);
        Row request = one("SELECT * FROM tournament_registration_requests WHERE id=:id", "id", id);
        Receipt approved = verifyHistory(id);
        require(
                "APPROVE".equals(approved.operation())
                        && "FROZEN".equals(h.s("capture_state"))
                        && "APPROVED".equals(request.s("status"))
                        && request.n("version") == h.n("approval_version"),
                "UNVERIFIED_APPROVED_ROSTER");
        require(
                h.n("tournament_id") == request.n("tournament_id")
                        && h.n("team_id") == request.n("team_id")
                        && h.n("sport_id") == request.n("sport_id")
                        && h.n("season_id") == request.n("season_id")
                        && h.bool("is_ranked") == request.bool("is_ranked")
                        && h.n("nomination_version") == request.n("nomination_version")
                        && h.n("approved_by") == request.n("reviewed_by")
                        && h.time("approved_at").equals(request.time("reviewed_at"))
                        && h.time("approved_at").equals(approved.occurredAt()),
                "CORRUPT_FROZEN_SCOPE");
        List<Row> players =
                rows(
                        "SELECT * FROM tournament_approved_players WHERE request_id=:id ORDER BY user_id",
                        "id",
                        id);
        require(players.size() == h.n("member_count"), "INCOMPLETE_FROZEN_ROSTER");
        var result =
                players.stream()
                        .map(
                                p -> {
                                    for (String key :
                                            List.of(
                                                    "tournament_id",
                                                    "team_id",
                                                    "sport_id",
                                                    "season_id"))
                                        require(
                                                p.n(key) == h.n(key),
                                                "CORRUPT_FROZEN_PLAYER_SCOPE");
                                    require(
                                            p.bool("is_ranked") == h.bool("is_ranked")
                                                    && p.n("membership_id") > 0
                                                    && p.n("membership_generation") > 0,
                                            "CORRUPT_FROZEN_MEMBERSHIP");
                                    WorkflowMembershipProof.historical(
                                            em,
                                            p.n("membership_id"),
                                            h.n("team_id"),
                                            p.n("user_id"),
                                            p.n("membership_generation"),
                                            h.time("approved_at"));
                                    boolean ranked = p.bool("is_ranked");
                                    require(
                                            ranked
                                                    ? p.has("rank_id")
                                                            && p.has("enrollment_id")
                                                            && p.has("rating_points")
                                                            && p.has("rank_tier")
                                                    : !p.has("rank_id")
                                                            && !p.has("enrollment_id")
                                                            && !p.has("rating_points")
                                                            && !p.has("rank_tier"),
                                            "CORRUPT_FROZEN_RANK_MODE");
                                    if (ranked)
                                        require(
                                                p.n("rank_id") > 0
                                                        && p.n("enrollment_id") > 0
                                                        && com.sporthub.service.EloPolicy.tier(
                                                                        Math.toIntExact(
                                                                                p.n(
                                                                                        "rating_points")))
                                                                .equals(p.s("rank_tier")),
                                                "CORRUPT_FROZEN_RANK");
                                    return new FrozenPlayer(
                                            p.n("user_id"),
                                            p.n("membership_id"),
                                            p.n("membership_generation"),
                                            ranked,
                                            p.nullable("rank_id"),
                                            p.nullable("enrollment_id"),
                                            p.has("rating_points")
                                                    ? Math.toIntExact(p.n("rating_points"))
                                                    : null,
                                            p.s("rank_tier"));
                                })
                        .toList();
        require(
                result.stream()
                        .map(FrozenPlayer::userId)
                        .toList()
                        .equals(nominees(id, h.n("nomination_version"))),
                "FROZEN_NOMINATIONS_MISMATCH");
        var fields =
                new ArrayList<Object>(
                        List.of(
                                SeasonRegistrationProtocol.VERSION,
                                "FROZEN",
                                id,
                                h.n("tournament_id"),
                                h.n("team_id"),
                                h.n("sport_id"),
                                h.n("season_id"),
                                h.n("approved_by"),
                                h.time("approved_at"),
                                h.n("approval_version"),
                                result.size()));
        for (var member : result)
            fields.addAll(
                    Arrays.asList(
                            member.userId(),
                            member.membershipId(),
                            member.generation(),
                            member.ranked(),
                            member.rankId(),
                            member.enrollmentId(),
                            member.rating(),
                            member.tier()));
        require(
                SeasonRegistrationProtocol.digest(fields).equals(h.s("roster_fingerprint"))
                        && h.s("roster_fingerprint").equals(approved.rosterFingerprint())
                        && result.equals(approved.frozenPlayers()),
                "CORRUPT_FROZEN_DIGEST");
        return result;
    }

    private Receipt verifyHistory(long id) {
        Row r = one("SELECT * FROM tournament_registration_requests WHERE id=:id", "id", id);
        List<Row> events =
                rows(
                        "SELECT command_id,operation,command_fingerprint,actor_user_id,request_id,expected_version,resulting_version,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,occurred_at FROM registration_workflow_commands WHERE request_id=:id ORDER BY resulting_version",
                        "id",
                        id);
        require(
                !events.isEmpty() && events.size() == r.n("version"),
                "INCOMPLETE_REGISTRATION_HISTORY");
        long version = 0, revision = 0;
        String status = null;
        Instant previous = null;
        Receipt last = null;
        for (Row a : events) {
            Receipt value;
            try {
                value = json.readValue(a.s("receipt_json"), Receipt.class);
            } catch (Exception invalid) {
                throw new ConflictException("CORRUPT_COMMAND_RECEIPT");
            }
            String operation = a.s("operation");
            boolean nomination = operation.equals("SUBMIT") || operation.equals("AMEND");
            long expected = a.n("expected_version");
            require(
                    expected == version
                            && a.n("resulting_version") == version + 1
                            && Objects.equals(value.previousStatus(), status),
                    "BROKEN_REGISTRATION_CHAIN");
            Command original =
                    new Command(
                            a.s("command_id"),
                            operation,
                            operation.equals("SUBMIT") ? r.n("tournament_id") : id,
                            operation.equals("SUBMIT") ? r.n("team_id") : 0,
                            expected,
                            nomination ? nominees(id, value.nominationVersion()) : List.of(),
                            value.reason());
            String digest =
                    original.fingerprint(
                            a.n("actor_user_id"),
                            r.n("tournament_id"),
                            r.n("sport_id"),
                            r.n("season_id"));
            Decision decision =
                    SeasonRegistrationPolicy.transition(
                            Operation.valueOf(operation),
                            status,
                            version,
                            revision,
                            expected,
                            0,
                            Long.MAX_VALUE,
                            value.reason());
            require(
                    digest.equals(a.s("command_fingerprint"))
                            && digest.equals(value.fingerprint())
                            && value.commandId().equals(a.s("command_id"))
                            && value.auditId().equals(a.s("command_id"))
                            && value.operation().equals(operation)
                            && value.registrationId().equals(Long.toString(id))
                            && value.tournamentId().equals(Long.toString(r.n("tournament_id")))
                            && value.teamId().equals(Long.toString(r.n("team_id")))
                            && value.seasonId().equals(Long.toString(r.n("season_id")))
                            && value.expectedVersion() == expected
                            && value.version() == decision.newVersion()
                            && value.nominationVersion() == decision.nominationVersion()
                            && value.status().equals(decision.newStatus())
                            && (previous == null || !value.occurredAt().isBefore(previous)),
                    "CORRUPT_REGISTRATION_HISTORY");
            require(
                    value.occurredAt().equals(a.time("occurred_at")),
                    "REGISTRATION_AUDIT_TIME_MISMATCH:receipt="
                            + value.occurredAt()
                            + ":stored="
                            + a.time("occurred_at"));
            if (nomination) {
                var evidence =
                        rows(
                                "SELECT nominated_by,nominated_at FROM tournament_registration_nominations WHERE request_id=:id AND nomination_version=:version",
                                "id",
                                id,
                                "version",
                                value.nominationVersion());
                require(
                        !evidence.isEmpty()
                                && evidence.stream()
                                        .allMatch(
                                                n ->
                                                        n.n("nominated_by") == a.n("actor_user_id")
                                                                && n.time("nominated_at")
                                                                        .equals(
                                                                                value
                                                                                        .occurredAt())),
                        "CORRUPT_NOMINATION_PROVENANCE");
            }
            if (operation.equals("SUBMIT"))
                require(
                        a.n("actor_user_id") == r.n("submitted_by")
                                && value.occurredAt().equals(r.time("submitted_at")),
                        "CORRUPT_SUBMIT_IDENTITY");
            if (!operation.equals("APPROVE"))
                require(
                        value.rosterFingerprint() == null && value.frozenPlayers().isEmpty(),
                        "SUBMISSION_IS_NOT_FROZEN");
            if (operation.equals("APPROVE") || operation.equals("REJECT"))
                require(
                        a.n("actor_user_id") == r.n("reviewed_by")
                                && value.occurredAt().equals(r.time("reviewed_at"))
                                && Objects.equals(value.reason(), r.s("rejection_reason")),
                        "CORRUPT_REVIEW_IDENTITY");
            version = value.version();
            revision = value.nominationVersion();
            status = value.status();
            previous = value.occurredAt();
            last = value;
        }
        require(
                version == r.n("version")
                        && revision == r.n("nomination_version")
                        && status.equals(r.s("status")),
                "CORRUPT_REGISTRATION_HEAD");
        return last;
    }

    private void trustedInventory(long tournament) {

        official.inventory(tournament, this);
    }

    private void authorize(
            WorkflowTransaction.Locked scope, long actor, long requiredOwner, String code) {
        if (Permissions.MANAGE_TOURNAMENTS.equals(code)) {
            new WorkflowAuthorization(em).review(actor, requiredOwner);
            return;
        }
        if (scope.user(actor).getStatus() != UserStatus.ACTIVE || actor != requiredOwner)
            throw new SecurityException("PERSISTED_OWNER_OR_ORGANIZER_REQUIRED");
        boolean admin =
                !rows(
                                "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=:actor AND BINARY r.name='ADMIN' FOR SHARE",
                                "actor",
                                actor)
                        .isEmpty();
        if (!admin
                && rows(
                                "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code=:code FOR SHARE",
                                "actor",
                                actor,
                                "code",
                                code)
                        .isEmpty())
            throw new SecurityException("PERSISTED_WORKFLOW_GRANT_REQUIRED");
    }

    private List<Long> nominees(long id, Long revision) {
        String sql =
                "SELECT n.user_id FROM tournament_registration_nominations n JOIN tournament_registration_requests r ON r.id=n.request_id WHERE n.request_id=:id AND n.nomination_version="
                        + (revision == null ? "r.nomination_version" : ":revision")
                        + " ORDER BY n.user_id";
        return (revision == null ? rows(sql, "id", id) : rows(sql, "id", id, "revision", revision))
                .stream().map(r -> r.n("user_id")).toList();
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalStateException("RECEIPT_SERIALIZATION_FAILED");
        }
    }

    private Query query(String sql, Object... values) {
        var q = em.createNativeQuery(sql, Tuple.class);
        for (int i = 0; i < values.length; i += 2)
            q.setParameter((String) values[i], values[i + 1]);
        return q;
    }

    @SuppressWarnings("unchecked")
    private List<Row> rows(String sql, Object... values) {
        return ((List<Tuple>) query(sql, values).getResultList())
                .stream()
                        .map(
                                t -> {
                                    var m = new HashMap<String, Object>();
                                    for (var e : t.getElements())
                                        m.put(e.getAlias().toLowerCase(Locale.ROOT), t.get(e));
                                    return new Row(m);
                                })
                        .toList();
    }

    private Row one(String sql, Object... values) {
        var result = rows(sql, values);
        if (result.isEmpty()) throw new ResourceNotFoundException("Workflow resource not found");
        require(result.size() == 1, "AMBIGUOUS_WORKFLOW_RESOURCE");
        return result.getFirst();
    }

    private long number(String sql, Object... values) {
        var row = one(sql, values);
        require(row.values.size() == 1, "INVALID_COUNT_RESULT");
        Object value = row.values.values().iterator().next();
        if (!(value instanceof Number n)) throw new IllegalStateException("INVALID_COUNT_RESULT");
        return n.longValue();
    }

    private int update(String sql, Object... values) {
        var q = em.createNativeQuery(sql);
        for (int i = 0; i < values.length; i += 2)
            q.setParameter((String) values[i], values[i + 1]);
        return q.executeUpdate();
    }

    private record Row(Map<String, Object> values) {
        boolean has(String k) {
            return values.get(k) != null;
        }

        String s(String k) {
            Object v = values.get(k);
            return v == null ? null : v.toString();
        }

        long n(String k) {
            Object v = values.get(k);
            if (v instanceof Number n) return n.longValue();
            throw new ConflictException("INVALID_STORED_WORKFLOW_NUMBER");
        }

        Long nullable(String k) {
            return has(k) ? n(k) : null;
        }

        Instant time(String k) {
            Object value = values.get(k);
            if (value instanceof Instant i) return i;
            if (value instanceof java.time.LocalDateTime d) return d.toInstant(ZoneOffset.UTC);
            if (value instanceof Timestamp t) return t.toInstant();
            throw new ConflictException("INVALID_STORED_WORKFLOW_TIME");
        }

        boolean bool(String k) {
            return Boolean.TRUE.equals(values.get(k))
                    || values.get(k) instanceof Number n && n.intValue() == 1;
        }
    }
}
