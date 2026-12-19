package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.require;

public final class SeasonWorkflowV2 {
    public record CreateCommand(
            String commandId,
            long sportId,
            int number,
            String name,
            Instant startAt,
            Instant endAt) {
        public CreateCommand {
            uuid(commandId);
            if (sportId <= 0
                    || number <= 0
                    || name == null
                    || name.isBlank()
                    || name.strip().length() > 150
                    || startAt == null
                    || endAt == null
                    || !startAt.isBefore(endAt)
                    || startAt.getNano() % 1000 != 0
                    || endAt.getNano() % 1000 != 0)
                throw new IllegalArgumentException("INVALID_SEASON");
            name = name.strip();
        }
    }

    public record ActionCommand(String commandId, int expectedVersion) {
        public ActionCommand {
            uuid(commandId);
            if (expectedVersion <= 0 || expectedVersion == Integer.MAX_VALUE)
                throw new IllegalArgumentException("INVALID_SEASON_VERSION");
        }
    }

    public record Receipt(
            String protocol,
            String commandId,
            String operation,
            String fingerprint,
            String auditId,
            String seasonId,
            String sportId,
            String status,
            int version,
            Instant occurredAt) {}

    private final EntityManager em;
    private final WorkflowTransaction transactions;
    private final JpaSeasonMatchEvidence evidence;
    private final Clock clock;
    private final ObjectMapper json =
            new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);
    private JpaSeasonLifecycleWriter terminal;

    public void configureTerminal(JpaSeasonLifecycleWriter writer) {
        if (terminal != null) throw new IllegalStateException("TERMINAL_ALREADY_CONFIGURED");
        terminal = Objects.requireNonNull(writer);
    }

    public SeasonEvidencePort.TerminalEvidence terminalPreview(
            long actor, long sport, long season, boolean finalize) {
        if (terminal == null) throw new IllegalStateException("TERMINAL_SCHEMA_NOT_READY");
        return terminal.terminalEvidence(sport, season, actor, finalize);
    }

    public record ProjectionRow(String userId, int position, int finalRating, String finalTier,
            int nextRating, String nextTier, String fullName, String username, String avatarUrl) {}

    public record Projection(List<ProjectionRow> items, int page, int size, int total) {}

    public record TerminalInspection(SeasonEvidencePort.Evidence scope, String fingerprint,
            SeasonEvidencePort.EmptyClassification classification, Projection projection) {}

    public TerminalInspection finalizationPreview(long actor, long sport, long season, int page, int size) {
        if (terminal == null) throw new IllegalStateException("TERMINAL_SCHEMA_NOT_READY");
        if (page < 0 || size < 1 || size > 100) throw new IllegalArgumentException("INVALID_PAGE");
        var result = terminal.inspectFinalization(sport, season, actor, page, size);
        var proof = result.evidence();
        var standings = result.standings();
        var ids = standings.stream().map(s -> s.lifetime().userId()).toList();
        var identities = new HashMap<Long, Object[]>();
        if (!ids.isEmpty()) {
            @SuppressWarnings("unchecked")
            var identityRows = em.createNativeQuery(
                            "SELECT u.id,u.username,p.full_name,p.avatar_url " +
                            "FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id " +
                            "WHERE u.id IN (:ids)")
                    .setParameter("ids", ids)
                    .getResultList();
            for (Object value : identityRows) {
                Object[] row = (Object[]) value;
                identities.put(((Number) row[0]).longValue(), row);
            }
        }
        var rows = standings.stream()
                .map(s -> {
                    long userId = s.lifetime().userId();
                    Object[] identity = identities.get(userId);
                    return new ProjectionRow(
                            Long.toString(userId), s.position(),
                            s.lifetime().ratingPoints(), s.lifetime().rankTier(),
                            s.nextRating(), s.nextTier(),
                            identity == null ? null : (String) identity[2],
                            identity == null ? null : (String) identity[1],
                            identity == null ? null : (String) identity[3]);
                })
                .toList();
        return new TerminalInspection(proof.scope(), proof.fingerprint(), proof.classification(),
                new Projection(rows, page, size, result.total()));
    }

    public Receipt terminalReceipt(long actor, long sport, long season, String command) {
        uuid(command);
        if (terminal == null) throw new IllegalStateException("TERMINAL_SCHEMA_NOT_READY");
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(List.of(actor));
                    var context =
                            new SeasonLifecycleStore.Context(
                                    sport,
                                    scope.sport().getStatus() == SportStatus.ACTIVE,
                                    true,
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    Set.of());
                    var rows =
                            em.createNativeQuery(
                                            "SELECT actor_user_id,season_id,operation,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4),command_fingerprint FROM season_workflow_commands WHERE command_id=:c")
                                    .setParameter("c", command)
                                    .getResultList();
                    require(rows.size() == 1, "ORIGINAL_TERMINAL_RECEIPT_REQUIRED");
                    Object[] row = (Object[]) rows.getFirst();
                    require(
                            row[0] instanceof Number a
                                    && a.longValue() == actor
                                    && row[1] instanceof Number s
                                    && s.longValue() == season
                                    && Set.of("FINALIZE", "VOID").contains(row[2]),
                            "TERMINAL_RECEIPT_SCOPE_MISMATCH");
                    if (!new JpaSeasonAuthorization(em)
                            .hasCurrentGrant(
                                    context,
                                    actor,
                                    "VOID".equals(row[2])
                                            ? SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS
                                            : SeasonAuthorizationPort.Grant.FINALIZE_RANK_SEASONS))
                        throw new SecurityException("PERSISTED_TERMINAL_GRANT_REQUIRED");
                    try {
                        var result = json.readValue(row[3].toString(), Receipt.class);
                        require(
                                "SEASON_LIFECYCLE_V2".equals(result.protocol())
                                        && Objects.equals(row[4], result.fingerprint())
                                        && Objects.equals(row[2], result.operation())
                                        && result.commandId().equals(command)
                                        && result.sportId().equals(Long.toString(sport))
                                        && result.seasonId().equals(Long.toString(season)),
                                "TERMINAL_RECEIPT_SCOPE_MISMATCH");
                        verifyReceipt(result, actor);
                        return result;
                    } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
                        throw new ConflictException("CORRUPT_TERMINAL_RECEIPT");
                    }
                });
    }

    public Receipt terminate(
            long actor,
            long sport,
            long season,
            String command,
            int expected,
            String fingerprint,
            String confirmation,
            String reason) {
        uuid(command);
        if (terminal == null) throw new IllegalStateException("TERMINAL_SCHEMA_NOT_READY");
        String operation = reason == null ? "FINALIZE" : "VOID";
        String digest =
                SeasonRegistrationProtocol.digest(
                        Arrays.asList(
                                "SEASON_TERMINAL_V2",
                                command,
                                actor,
                                sport,
                                season,
                                expected,
                                fingerprint,
                                confirmation,
                                reason));
        Receipt[] committed = {null};
        terminal.terminalCommand(
                sport,
                season,
                expected,
                actor,
                fingerprint,
                confirmation,
                reason,
                receipt -> {
                    var saved =
                            em.createNativeQuery(
                                            "SELECT command_fingerprint,actor_user_id,operation,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) FROM season_workflow_commands WHERE command_id=:c")
                                    .setParameter("c", command)
                                    .getResultList();
                    require(saved.size() <= 1, "AMBIGUOUS_TERMINAL_COMMAND");
                    if (!saved.isEmpty()) {
                        Object[] row = (Object[]) saved.getFirst();
                        require(
                                digest.equals(row[0])
                                        && row[1] instanceof Number n
                                        && n.longValue() == actor
                                        && operation.equals(row[2]),
                                "TERMINAL_COMMAND_CONFLICT");
                        try {
                            var original = json.readValue(row[3].toString(), Receipt.class);
                            require(
                                    command.equals(original.commandId())
                                            && digest.equals(original.fingerprint())
                                            && operation.equals(original.operation())
                                            && original.seasonId().equals(Long.toString(season))
                                            && original.version() == receipt.version(),
                                    "TERMINAL_RECEIPT_CONFLICT");
                            verifyReceipt(original, actor);
                            committed[0] = original;
                            return receipt;
                        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
                            throw new ConflictException("CORRUPT_TERMINAL_RECEIPT");
                        }
                    }
                    require(receipt.changed(), "EXACT_ORIGINAL_TERMINAL_COMMAND_REQUIRED");
                    var entity = em.find(RankSeasonEntity.class, season);
                    Instant at = reason == null ? entity.getClosedAt() : entity.getVoidedAt();
                    var event =
                            RankSeasonLifecycleAuditEntity.from(
                                    new RankSeasonLifecycleAuditEntity.Data(
                                            season,
                                            sport,
                                            "CLOSING",
                                            receipt.status().name(),
                                            expected,
                                            receipt.version(),
                                            "MANUAL",
                                            actor,
                                            at));
                    em.persist(event);
                    em.flush();
                    var result =
                            new Receipt(
                                    "SEASON_LIFECYCLE_V2",
                                    command,
                                    operation,
                                    digest,
                                    Long.toString(event.getId()),
                                    Long.toString(season),
                                    Long.toString(sport),
                                    receipt.status().name(),
                                    receipt.version(),
                                    at);
                    String encoded;
                    try {
                        encoded = json.writeValueAsString(result);
                    } catch (Exception invalid) {
                        throw new IllegalStateException("TERMINAL_ENCODING_FAILED");
                    }
                    int count =
                            em.createNativeQuery(
                                            "INSERT INTO season_workflow_commands(command_id,operation,command_fingerprint,actor_user_id,season_id,expected_version,resulting_version,receipt_json,occurred_at) VALUES(:c,:o,:f,:a,:s,:v,:n,CAST(:r AS JSON),:at)")
                                    .setParameter("c", command)
                                    .setParameter("o", operation)
                                    .setParameter("f", digest)
                                    .setParameter("a", actor)
                                    .setParameter("s", season)
                                    .setParameter("v", expected)
                                    .setParameter("n", receipt.version())
                                    .setParameter("r", encoded)
                                    .setParameter("at", Timestamp.from(at))
                                    .executeUpdate();
                    require(count == 1, "TERMINAL_COMMAND_WRITE_COUNT");
                    em.flush();
                    verifyReceipt(result, actor);
                    committed[0] = result;
                    return receipt;
                });
        require(committed[0] != null, "TERMINAL_COMMITTED_RECEIPT_REQUIRED");
        return committed[0];
    }

    public SeasonWorkflowV2(
            EntityManager em,
            WorkflowTransaction tx,
            JpaSeasonMatchEvidence evidence,
            Clock clock) {
        this.em = em;
        this.transactions = tx;
        this.evidence = evidence;
        this.clock = clock;
    }

    static void uuid(String value) {
        if (value == null
                || !value.matches(
                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("CANONICAL_UUID_V4_REQUIRED");
    }

    public Receipt create(long actor, CreateCommand command) {
        return execute(
                actor,
                command.sportId(),
                null,
                "CREATE",
                command.commandId(),
                0,
                List.of(command.number(), command.name(), command.startAt(), command.endAt()),
                command);
    }

    public Receipt activate(long actor, long sport, long season, ActionCommand command) {
        return execute(
                actor,
                sport,
                season,
                "ACTIVATE",
                command.commandId(),
                command.expectedVersion(),
                List.of(),
                null);
    }

    public Receipt close(long actor, long sport, long season, ActionCommand command) {
        return execute(
                actor,
                sport,
                season,
                "CLOSE",
                command.commandId(),
                command.expectedVersion(),
                List.of(),
                null);
    }

    private Receipt execute(
            long actor,
            long sport,
            Long season,
            String operation,
            String command,
            int expected,
            List<?> payload,
            CreateCommand create) {
        if (actor <= 0 || sport <= 0 || season != null && season <= 0)
            throw new IllegalArgumentException("INVALID_SEASON_SCOPE");
        return transactions.write(
                sport,
                scope -> {
                    require(scope.entityManager() == em, "WORKFLOW_UNIT_CHANGED");
                    var ids = new TreeSet<Long>();
                    ids.add(actor);
                    ids.addAll(
                            em.createQuery(
                                            "select r.user.id from UserSportRank r where r.sport.id=:sport order by r.user.id",
                                            Long.class)
                                    .setParameter("sport", sport)
                                    .getResultList());
                    scope.lockUsers(ids);
                    var ranks = new ArrayList<Rank>();
                    for (long id : ids)
                        scope.rank(id)
                                .ifPresent(
                                        r ->
                                                ranks.add(
                                                        new Rank(
                                                                r.getId(),
                                                                id,
                                                                sport,
                                                                r.getRatingPoints(),
                                                                r.getRankTier(),
                                                                r.getRankedMatches(),
                                                                r.getWins(),
                                                                r.getLosses(),
                                                                r.getDraws())));
                    var history =
                            scope.seasons().stream()
                                    .map(
                                            s ->
                                                    new State(
                                                            s.snapshot(),
                                                            s.getSeasonNumber(),
                                                            s.getName(),
                                                            s.getResultSequence()))
                                    .toList();
                    var baseline =
                            season == null
                                    ? List.<Enrollment>of()
                                    : em.createQuery(
                                                    "select e from UserSeasonEnrollmentEntity e where e.seasonId=:id order by e.userId",
                                                    UserSeasonEnrollmentEntity.class)
                                            .setParameter("id", season)
                                            .getResultStream()
                                            .map(UserSeasonEnrollmentEntity::snapshot)
                                            .toList();
                    var auditRows =
                            season == null
                                    ? List.<RankSeasonLifecycleAuditEntity>of()
                                    : em.createQuery(
                                                    "select a from RankSeasonLifecycleAuditEntity a where a.seasonId=:id order by a.id",
                                                    RankSeasonLifecycleAuditEntity.class)
                                            .setParameter("id", season)
                                            .getResultList();
                    var targets = new HashSet<SeasonStatus>();
                    for (var a : auditRows)
                        require(
                                a.getSportId() == sport
                                        && targets.add(SeasonStatus.valueOf(a.getNewStatus())),
                                "INVALID_LIFECYCLE_HISTORY");
                    var context =
                            new SeasonLifecycleStore.Context(
                                    sport,
                                    scope.sport().getStatus() == SportStatus.ACTIVE,
                                    true,
                                    history,
                                    ranks,
                                    baseline,
                                    targets);
                    var authorization = new JpaSeasonAuthorization(em);
                    if (!authorization.hasCurrentGrant(
                            context, actor, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS))
                        throw new SecurityException("PERSISTED_SEASON_GRANT_REQUIRED");
                    var fields =
                            new ArrayList<Object>(
                                    List.of(
                                            "SEASON_LIFECYCLE_V2",
                                            operation,
                                            actor,
                                            sport,
                                            season == null ? 0 : season,
                                            expected));
                    fields.addAll(payload);
                    String digest = SeasonRegistrationProtocol.digest(fields);
                    var saved =
                            em.createNativeQuery(
                                            "SELECT command_fingerprint,actor_user_id,operation,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) FROM season_workflow_commands WHERE command_id=:command")
                                    .setParameter("command", command)
                                    .getResultList();
                    require(saved.size() <= 1, "AMBIGUOUS_SEASON_RECEIPT");
                    if (!saved.isEmpty()) {
                        Object[] row = (Object[]) saved.getFirst();
                        require(
                                digest.equals(row[0])
                                        && row[1] instanceof Number n
                                        && n.longValue() == actor
                                        && operation.equals(row[2]),
                                "SEASON_COMMAND_CONFLICT");
                        try {
                            var receipt = json.readValue(row[3].toString(), Receipt.class);
                            require(
                                    "SEASON_LIFECYCLE_V2".equals(receipt.protocol())
                                            && command.equals(receipt.commandId())
                                            && digest.equals(receipt.fingerprint())
                                            && receipt.sportId().equals(Long.toString(sport))
                                            && operation.equals(receipt.operation()),
                                    "CORRUPT_SEASON_RECEIPT");
                            verifyReceipt(receipt, actor);
                            return receipt;
                        } catch (com.fasterxml.jackson.core.JsonProcessingException corrupt) {
                            throw new ConflictException("CORRUPT_SEASON_RECEIPT");
                        }
                    }
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    Decision decision;
                    State current =
                            season == null
                                    ? null
                                    : history.stream()
                                            .filter(s -> s.season().id() == season)
                                            .findFirst()
                                            .orElseThrow(
                                                    () ->
                                                            new ResourceNotFoundException(
                                                                    "Season not found"));
                    if (operation.equals("CREATE"))
                        decision =
                                SeasonLifecyclePolicy.create(
                                        context,
                                        new Create(
                                                sport,
                                                create.number(),
                                                create.name(),
                                                create.startAt(),
                                                create.endAt()),
                                        actor,
                                        now);
                    else {
                        if (operation.equals("CLOSE")) {
                            var pending =
                                    (Number)
                                            em.createNativeQuery(
                                                            "SELECT COUNT(*) FROM tournament_season_bindings b JOIN tournaments t ON t.id=b.tournament_id WHERE b.season_id=:season AND t.status NOT IN ('COMPLETED','CANCELLED')")
                                                    .setParameter("season", season)
                                                    .getSingleResult();
                            require(pending.longValue() == 0, "ASSOCIATED_TOURNAMENTS_STILL_OPEN");
                            decision =
                                    SeasonLifecyclePolicy.close(
                                            context,
                                            current,
                                            expected,
                                            actor,
                                            now,
                                            evidence.unboundMatches(context, current));
                        } else
                            decision =
                                    SeasonLifecyclePolicy.activate(
                                            context,
                                            current,
                                            expected,
                                            actor,
                                            now,
                                            evidence.unboundMatches(context, current));
                    }
                    if (decision instanceof NotReady)
                        throw new ConflictException("MATCH_EVIDENCE_NOT_VERIFIED");
                    if (decision instanceof Unchanged)
                        throw new ConflictException("EXACT_ORIGINAL_COMMAND_REQUIRED_FOR_RETRY");
                    RankSeasonEntity entity;
                    AuditIntent audit;
                    if (decision instanceof CreatePlan plan) {
                        entity = RankSeasonEntity.upcoming(plan);
                        em.persist(entity);
                        em.flush();
                        audit = plan.audit();
                    } else {
                        entity =
                                scope.seasons().stream()
                                        .filter(s -> s.getId().equals(season))
                                        .findFirst()
                                        .orElseThrow();
                        if (decision instanceof ActivationPlan plan) {
                            for (var e : plan.baselines())
                                em.persist(UserSeasonEnrollmentEntity.from(e));
                            em.flush();
                            entity.activate(
                                    plan.expectedVersion(),
                                    plan.proposedVersion(),
                                    plan.proposedProofAt());
                            audit = plan.audit();
                        } else if (decision instanceof ClosingPlan plan) {
                            entity.close(plan.expectedVersion(), plan.proposedVersion(), now);
                            audit = plan.audit();
                        } else throw new IllegalStateException("UNSUPPORTED_SEASON_PLAN");
                        em.flush();
                    }
                    var event =
                            RankSeasonLifecycleAuditEntity.from(
                                    new RankSeasonLifecycleAuditEntity.Data(
                                            entity.getId(),
                                            sport,
                                            audit.previous() == null
                                                    ? null
                                                    : audit.previous().name(),
                                            audit.target().name(),
                                            audit.previousVersion(),
                                            audit.newVersion(),
                                            "MANUAL",
                                            actor,
                                            now));
                    em.persist(event);
                    em.flush();
                    require(
                            event.getId() != null && event.getId() > 0,
                            "DURABLE_AUDIT_ID_REQUIRED");
                    var receipt =
                            new Receipt(
                                    "SEASON_LIFECYCLE_V2",
                                    command,
                                    operation,
                                    digest,
                                    Long.toString(event.getId()),
                                    Long.toString(entity.getId()),
                                    Long.toString(sport),
                                    entity.getStatus().name(),
                                    entity.getVersion(),
                                    now);
                    String encoded;
                    try {
                        encoded = json.writeValueAsString(receipt);
                    } catch (Exception invalid) {
                        throw new IllegalStateException("RECEIPT_SERIALIZATION_FAILED");
                    }
                    em.createNativeQuery(
                                    "INSERT INTO season_workflow_commands(command_id,operation,command_fingerprint,actor_user_id,season_id,expected_version,resulting_version,receipt_json,occurred_at) VALUES(:command,:operation,:digest,:actor,:season,:expected,:version,:receipt,:now)")
                            .setParameter("command", command)
                            .setParameter("operation", operation)
                            .setParameter("digest", digest)
                            .setParameter("actor", actor)
                            .setParameter("season", entity.getId())
                            .setParameter("expected", expected)
                            .setParameter("version", entity.getVersion())
                            .setParameter("receipt", encoded)
                            .setParameter("now", Timestamp.from(now))
                            .executeUpdate();
                    if (!authorization.hasCurrentGrant(
                            context, actor, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS))
                        throw new SecurityException("SEASON_GRANT_REVOKED");
                    if (operation.equals("ACTIVATE"))
                        require(
                                clock.instant().isBefore(entity.getEndAt()),
                                "ACTIVATION_INTERVAL_ENDED");
                    return receipt;
                });
    }

    private void verifyReceipt(Receipt receipt, long actor) {
        long auditId, seasonId;
        try {
            auditId = Long.parseLong(receipt.auditId());
            seasonId = Long.parseLong(receipt.seasonId());
        } catch (RuntimeException invalid) {
            throw new ConflictException("CORRUPT_SEASON_RECEIPT");
        }
        var audit = em.find(RankSeasonLifecycleAuditEntity.class, auditId);
        require(
                audit != null
                        && audit.getSeasonId() == seasonId
                        && Long.toString(audit.getSportId()).equals(receipt.sportId())
                        && Objects.equals(audit.getActorUserId(), actor)
                        && audit.getNewVersion() == receipt.version()
                        && audit.getNewStatus().equals(receipt.status())
                        && audit.getOccurredAt().equals(receipt.occurredAt())
                        && "MANUAL".equals(audit.getSource()),
                "CORRUPT_SEASON_AUDIT");
        var target =
                switch (receipt.operation()) {
                    case "CREATE" -> "UPCOMING";
                    case "ACTIVATE" -> "ACTIVE";
                    case "CLOSE" -> "CLOSING";
                    case "FINALIZE" -> "CLOSED";
                    case "VOID" -> "VOIDED";
                    default -> throw new ConflictException("CORRUPT_SEASON_OPERATION");
                };
        require(target.equals(audit.getNewStatus()), "CORRUPT_SEASON_AUDIT");
        var all =
                em.createQuery(
                                "select a from RankSeasonLifecycleAuditEntity a where a.seasonId=:id order by a.newVersion",
                                RankSeasonLifecycleAuditEntity.class)
                        .setParameter("id", seasonId)
                        .getResultList();
        int previousVersion = 0;
        String previousStatus = null;
        Instant previousTime = null;
        for (var event : all) {
            require(
                    event.getSportId() == audit.getSportId()
                            && event.getPreviousVersion() == previousVersion
                            && event.getNewVersion() == previousVersion + 1
                            && Objects.equals(previousStatus, event.getPreviousStatus())
                            && (previousTime == null
                                    || !event.getOccurredAt().isBefore(previousTime)),
                    "BROKEN_SEASON_AUDIT_CHAIN");
            previousVersion = event.getNewVersion();
            previousStatus = event.getNewStatus();
            previousTime = event.getOccurredAt();
        }
        var season = em.find(RankSeasonEntity.class, seasonId);
        require(
                season != null
                        && season.getVersion() == previousVersion
                        && season.getStatus().name().equals(previousStatus),
                "SEASON_HISTORY_HEAD_MISMATCH");
    }

    public record SeasonView(
            String id,
            String sportId,
            int number,
            String name,
            String status,
            int version,
            Instant startAt,
            Instant endAt,
            Instant activatedAt,
            String enrolledUsers) {}

    public record SeasonPage(List<SeasonView> content, int page, int size, String total) {}

    public SeasonPage list(
            long actor, long sport, String keyword, String status, int page, int size) {
        if (actor <= 0
                || sport <= 0
                || keyword != null && keyword.length() > 150
                || status != null
                        && !Set.of("UPCOMING", "ACTIVE", "CLOSING", "CLOSED", "VOIDED")
                                .contains(status)
                || page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("INVALID_SEASON_PAGE");
        return transactions.write(
                sport,
                scope -> {
                    scope.lockUsers(List.of(actor));
                    var context =
                            new SeasonLifecycleStore.Context(
                                    sport,
                                    scope.sport().getStatus() == SportStatus.ACTIVE,
                                    true,
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    Set.of());
                    if (!new JpaSeasonAuthorization(em)
                            .hasCurrentGrant(
                                    context,
                                    actor,
                                    SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS))
                        throw new SecurityException("PERSISTED_SEASON_GRANT_REQUIRED");
                    var rows =
                            scope.seasons().stream()
                                    .filter(
                                            row ->
                                                    (status == null
                                                                    || row.getStatus()
                                                                            .name()
                                                                            .equals(status))
                                                            && (keyword == null
                                                                    || row.getName()
                                                                            .toLowerCase(
                                                                                    Locale.ROOT)
                                                                            .contains(
                                                                                    keyword
                                                                                            .toLowerCase(
                                                                                                    Locale
                                                                                                            .ROOT))))
                                    .toList();
                    var content =
                            rows.stream()
                                    .skip((long) page * size)
                                    .limit(size)
                                    .map(
                                            row -> {
                                                var count =
                                                        em.createQuery(
                                                                        "select count(e) from UserSeasonEnrollmentEntity e where e.seasonId=:id",
                                                                        Long.class)
                                                                .setParameter("id", row.getId())
                                                                .getSingleResult();
                                                return new SeasonView(
                                                        row.getId().toString(),
                                                        Long.toString(sport),
                                                        row.getSeasonNumber(),
                                                        row.getName(),
                                                        row.getStatus().name(),
                                                        row.getVersion(),
                                                        row.getStartAt(),
                                                        row.getEndAt(),
                                                        row.getEnrollmentActivatedAt(),
                                                        count.toString());
                                            })
                                    .toList();
                    return new SeasonPage(content, page, size, Integer.toString(rows.size()));
                });
    }
}
