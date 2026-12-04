package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.TournamentStartReadiness;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.entity.*;
import com.sporthub.entity.Match;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.require;

public final class TournamentStartWriter {
    public static final String PROTOCOL = "TOURNAMENT_START_V2";

    public record Command(String commandId, long expectedVersion) {
        public Command {
            if (commandId == null
                    || !UUID.fromString(commandId).toString().equals(commandId)
                    || expectedVersion <= 0
                    || expectedVersion == Long.MAX_VALUE)
                throw new IllegalArgumentException("INVALID_START_COMMAND");
        }
    }

    public record EntrantRow(
            String entryId,
            int seed,
            int drawLot,
            String rosterFingerprint,
            String materializationCommandId) {}

    public record GroupRow(int number, String name, List<String> entries) {
        public GroupRow {
            entries = List.copyOf(entries);
        }
    }

    public record RoundRow(String id, int number) {}

    public record FixtureRow(
            String id, int number, int round, int matchNumber, Integer group, boolean thirdPlace) {}

    public record SourceRow(
            int fixture,
            String slot,
            String kind,
            String entryId,
            Integer sourceFixture,
            Integer qualifier) {}

    public record Result(
            String protocol,
            String commandId,
            String tournamentId,
            String version,
            String fingerprint,
            String generationFingerprint,
            Instant startedAt,
            Options options,
            List<EntrantRow> entrants,
            List<GroupRow> groups,
            List<RoundRow> rounds,
            List<FixtureRow> fixtures,
            List<TournamentStartPlan.Qualifier> qualifiers,
            List<SourceRow> sources) {
        public Result {
            entrants = List.copyOf(entrants);
            groups = List.copyOf(groups);
            rounds = List.copyOf(rounds);
            fixtures = List.copyOf(fixtures);
            qualifiers = List.copyOf(qualifiers);
            sources = List.copyOf(sources);
        }
    }

    private final EntityManager em;
    private final WorkflowTransaction tx;
    private final RegistrationWorkflowV2 registrations;
    private final TournamentStartReadiness ready;
    private final JpaTransactionManager manager;
    private final Clock clock;
    private final ObjectMapper json =
            new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);

    public TournamentStartWriter(
            EntityManager em,
            JpaTransactionManager manager,
            RegistrationWorkflowV2 registrations,
            TournamentStartReadiness ready,
            Clock clock) {
        this.em = Objects.requireNonNull(em);
        this.manager = Objects.requireNonNull(manager);
        this.registrations = Objects.requireNonNull(registrations);
        this.ready = Objects.requireNonNull(ready);
        ready.requireUnit(em, manager);
        this.tx = new WorkflowTransaction(em, manager, ready::recheck);
        this.clock = Objects.requireNonNull(clock);
    }

    private java.util.function.LongFunction<com.sporthub.service.TournamentResultWorkflow.View>
            currentStructureVerifier;
    private java.util.function.BiConsumer<Long, Tournament> venueScope = (actor, tournament) -> {};

    public void configureVenueScope(java.util.function.BiConsumer<Long, Tournament> scope) {
        venueScope = Objects.requireNonNull(scope);
    }

    public void configureCurrentStructureVerifier(
            java.util.function.LongFunction<com.sporthub.service.TournamentResultWorkflow.View>
                    verifier) {
        if (currentStructureVerifier != null)
            throw new IllegalStateException("STRUCTURE_VERIFIER_ALREADY_CONFIGURED");
        currentStructureVerifier = Objects.requireNonNull(verifier);
    }

    public boolean available() {
        ready.requireUnit(em, manager);
        ready.recheck();
        return true;
    }

    public record StructureView(
            @com.fasterxml.jackson.annotation.JsonUnwrapped Result structure,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    com.sporthub.service.TournamentResultWorkflow.View competition) {}

    public Result start(long actor, long tournament, Command command) {
        return execute(actor, tournament, command).structure();
    }

    public Result read(long actor, long tournament) {
        return execute(actor, tournament, null).structure();
    }

    public StructureView readCurrent(long actor, long tournament) {
        return execute(actor, tournament, null);
    }

    private StructureView execute(long actor, long tournament, Command command) {
        if (actor <= 0 || tournament <= 0)
            throw new IllegalArgumentException("INVALID_START_SCOPE");
        ready.requireUnit(em, manager);
        ready.recheck();
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournament)
                        .n("sport_id");
        return tx.write(
                sport,
                scope -> {
                    require(scope.entityManager() == em, "START_CONTEXT_CHANGED");
                    var users = new TreeSet<Long>();
                    users.add(actor);
                    for (var r :
                            rows(
                                    "SELECT p.user_id FROM tournament_approved_players p WHERE p.tournament_id=:id ORDER BY p.user_id",
                                    "id",
                                    tournament)) users.add(r.n("user_id"));
                    scope.lockUsers(users);
                    Tournament current = scope.tournament(tournament);
                    new WorkflowAuthorization(em).review(actor, current.getCreatedBy().getId());
                    for (Row route :
                            rows(
                                    "SELECT team_id FROM tournament_teams WHERE tournament_id=:id ORDER BY team_id",
                                    "id",
                                    tournament)) scope.team(route.n("team_id"));
                    var saved =
                            rows(
                                    "SELECT * FROM tournament_starts WHERE tournament_id=:id FOR UPDATE",
                                    "id",
                                    tournament);
                    if (!saved.isEmpty()) {
                        Row header = saved.getFirst();
                        if (command != null)
                            require(
                                    header.s("command_id").equals(command.commandId())
                                            && header.n("actor_user_id") == actor
                                            && header.n("expected_version")
                                                    == command.expectedVersion()
                                            && header.s("request_fingerprint")
                                                    .equals(intent(actor, tournament, command)),
                                    "START_COMMAND_CONFLICT");
                        return readback(header, current, scope);
                    }
                    if (command == null)
                        throw new ResourceNotFoundException("Tournament structure not found");
                    require(
                            rows(
                                            "SELECT tournament_id FROM tournament_starts WHERE command_id=:c",
                                            "c",
                                            command.commandId())
                                    .isEmpty(),
                            "START_COMMAND_CONFLICT");
                    venueScope.accept(actor, current);
                    var prepared =
                            prepare(tournament, scope, current, users, command.expectedVersion());
                    long season = prepared.season();
                    var plan = prepared.plan();
                    var entries = plan.entrants();
                    Instant at = prepared.at();
                    String generation = generation(plan),
                            fingerprint = intent(actor, tournament, command);
                    update(
                            "INSERT INTO tournament_starts(tournament_id,command_id,actor_user_id,sport_id,season_id,expected_version,resulting_version,structure_version,protocol,algorithm,request_fingerprint,generation_fingerprint,options_json,capture_state,entrant_count,group_count,round_count,fixture_count,qualifier_count,started_at) VALUES(:t,:c,:a,:s,:season,:v,:next,1,:p,:algorithm,:f,:g,:options,'BUILDING',:entrants,:groups,:rounds,:fixtures,:qualifiers,:at)",
                            "t",
                            tournament,
                            "c",
                            command.commandId(),
                            "a",
                            actor,
                            "s",
                            sport,
                            "season",
                            season,
                            "v",
                            command.expectedVersion(),
                            "next",
                            Math.addExact(command.expectedVersion(), 1),
                            "p",
                            PROTOCOL,
                            "algorithm",
                            TournamentStartPlan.ALGORITHM,
                            "f",
                            fingerprint,
                            "g",
                            generation,
                            "options",
                            encode(plan.options()),
                            "entrants",
                            entries.size(),
                            "groups",
                            plan.groups().size(),
                            "rounds",
                            plan.fixtures().stream()
                                    .map(TournamentStartPlan.Fixture::round)
                                    .distinct()
                                    .count(),
                            "fixtures",
                            plan.fixtures().size(),
                            "qualifiers",
                            plan.qualifiers().size(),
                            "at",
                            Timestamp.from(at));
                    var result = persist(current, command, plan, fingerprint, generation, at);
                    update(
                            "INSERT INTO tournament_start_receipts(tournament_id,command_id,receipt_json) VALUES(:t,:c,:json)",
                            "t",
                            tournament,
                            "c",
                            command.commandId(),
                            "json",
                            encode(result));
                    update(
                            "UPDATE tournament_starts SET capture_state='FROZEN' WHERE tournament_id=:id AND capture_state='BUILDING'",
                            "id",
                            tournament);
                    require(
                            update(
                                            "UPDATE tournament_management_state SET version=version+1 WHERE tournament_id=:id AND version=:v",
                                            "id",
                                            tournament,
                                            "v",
                                            command.expectedVersion())
                                    == 1,
                            "STALE_START_VERSION");
                    current.setStatus("ONGOING");
                    em.flush();
                    new WorkflowAuthorization(em).review(actor, current.getCreatedBy().getId());
                    StructureView actual =
                            readback(
                                    one(
                                            "SELECT * FROM tournament_starts WHERE tournament_id=:id",
                                            "id",
                                            tournament),
                                    current,
                                    scope);
                    require(actual.structure().equals(result), "START_READBACK_MISMATCH");
                    return actual;
                });
    }

    public record Inspection(
            boolean available,
            boolean ready,
            String tournamentId,
            String expectedVersion,
            Integer officialTeams,
            Integer initialMatches,
            boolean alreadyStarted,
            Options options,
            List<String> blockers) {
        public Inspection {
            blockers = List.copyOf(blockers);
        }
    }

    private record Prepared(long season, long version, TournamentStartPlan.Plan plan, Instant at) {}

    private static final class NotReady extends ConflictException {
        final String code;

        NotReady(String code) {
            super(code);
            this.code = code;
        }
    }

    private <T> T check(String code, java.util.function.Supplier<T> work) {
        try {
            return work.get();
        } catch (ConflictException | ResourceNotFoundException | IllegalArgumentException failure) {
            throw new NotReady(code);
        }
    }

    public Inspection readiness(long actor, long tournament) {
        if (actor <= 0 || tournament <= 0)
            throw new IllegalArgumentException("INVALID_START_SCOPE");
        ready.requireUnit(em, manager);
        ready.recheck();
        long sport =
                one("SELECT sport_id FROM tournaments WHERE id=:id", "id", tournament)
                        .n("sport_id");
        try {
            return tx.write(
                    sport,
                    scope -> {
                        require(scope.entityManager() == em, "START_CONTEXT_CHANGED");
                        var users = new TreeSet<Long>();
                        users.add(actor);
                        for (var r :
                                rows(
                                        "SELECT p.user_id FROM tournament_approved_players p WHERE p.tournament_id=:id ORDER BY p.user_id",
                                        "id",
                                        tournament)) users.add(r.n("user_id"));
                        scope.lockUsers(users);
                        Tournament current = scope.tournament(tournament);
                        new WorkflowAuthorization(em).review(actor, current.getCreatedBy().getId());
                        for (Row route :
                                rows(
                                        "SELECT team_id FROM tournament_teams WHERE tournament_id=:id ORDER BY team_id",
                                        "id",
                                        tournament)) scope.team(route.n("team_id"));
                        var saved =
                                rows(
                                        "SELECT * FROM tournament_starts WHERE tournament_id=:id FOR UPDATE",
                                        "id",
                                        tournament);
                        if (!saved.isEmpty()) {
                            var result =
                                    check(
                                            "EXISTING_STRUCTURE_CONFLICT",
                                            () ->
                                                    readback(saved.getFirst(), current, scope)
                                                            .structure());
                            return new Inspection(
                                    true,
                                    false,
                                    Long.toString(tournament),
                                    result.version(),
                                    result.entrants().size(),
                                    result.fixtures().size(),
                                    true,
                                    result.options(),
                                    List.of("ALREADY_STARTED"));
                        }
                        venueScope.accept(actor, current);
                        var prepared = prepare(tournament, scope, current, users, null);
                        return new Inspection(
                                true,
                                true,
                                Long.toString(tournament),
                                Long.toString(prepared.version()),
                                prepared.plan().entrants().size(),
                                prepared.plan().fixtures().size(),
                                false,
                                prepared.plan().options(),
                                List.of());
                    });
        } catch (NotReady blocked) {
            return new Inspection(
                    true,
                    false,
                    Long.toString(tournament),
                    null,
                    null,
                    null,
                    false,
                    null,
                    List.of(blocked.code));
        }
    }

    private Prepared prepare(
            long tournament,
            WorkflowTransaction.Locked scope,
            Tournament current,
            Set<Long> users,
            Long expected) {
        long sport = scope.sport().getId();
        check(
                "TOURNAMENT_NOT_ELIGIBLE",
                () -> {
                    require(
                            "UPCOMING".equals(current.getStatus())
                                    && "SINGLE_ELIMINATION".equals(current.getBracketType())
                                    && scope.sport().getStatus() == SportStatus.ACTIVE,
                            "START_NOT_UPCOMING");
                    return true;
                });
        Row binding =
                check(
                        "REGISTRATION_CLOSURE_REQUIRED",
                        () -> {
                            var row =
                                    one(
                                            "SELECT * FROM tournament_season_bindings WHERE tournament_id=:id FOR UPDATE",
                                            "id",
                                            tournament);
                            verifyClosure(row, tournament);
                            return row;
                        });
        long season = binding.n("season_id");
        check(
                "PENDING_REGISTRATIONS_REMAIN",
                () -> {
                    require(
                            number(
                                            "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id AND status='PENDING'",
                                            "id",
                                            tournament)
                                    == 0,
                            "PENDING_REGISTRATIONS_REMAIN");
                    return true;
                });
        var active =
                check(
                        "SEASON_PROVENANCE_REQUIRED",
                        () -> {
                            var value =
                                    SeasonRegistrationPolicy.active(
                                            sport,
                                            scope.seasons().stream()
                                                    .map(RankSeasonEntity::snapshot)
                                                    .toList());
                            require(
                                    value.id() == season && binding.n("sport_id") == sport,
                                    "START_SEASON_BINDING_MISMATCH");
                            SeasonRegistrationPolicy.coverage(
                                    sport, value, current.getStartDate(), current.getEndDate());
                            verifyActivation(
                                    season, sport, value.version(), value.enrollmentActivatedAt());
                            return value;
                        });
        check(
                "EXISTING_STRUCTURE_CONFLICT",
                () -> {
                    require(
                            number(
                                                    "SELECT COUNT(*) FROM tournament_rounds WHERE tournament_id=:id",
                                                    "id",
                                                    tournament)
                                            == 0
                                    && number(
                                                    "SELECT COUNT(*) FROM matches WHERE tournament_id=:id",
                                                    "id",
                                                    tournament)
                                            == 0,
                            "UNRECONCILED_EXISTING_STRUCTURE");
                    return true;
                });
        var entries =
                check(
                        "OFFICIAL_ROSTER_EVIDENCE_REQUIRED",
                        () -> officialInventory(tournament, scope, users));
        check(
                "UNSUPPORTED_OFFICIAL_COUNT",
                () -> {
                    require(
                            current.getMaxTeams() != null
                                    && entries.size() <= current.getMaxTeams()
                                    && TournamentPlanner.supports(entries.size()),
                            "UNSUPPORTED_OFFICIAL_COUNT");
                    return true;
                });
        Row state =
                check(
                        "MANAGEMENT_VERSION_CHANGED",
                        () -> {
                            var row =
                                    one(
                                            "SELECT * FROM tournament_management_state WHERE tournament_id=:id FOR UPDATE",
                                            "id",
                                            tournament);
                            require(
                                    row.n("version") > 0
                                            && row.n("version") < Long.MAX_VALUE
                                            && (expected == null || row.n("version") == expected),
                                    "STALE_START_VERSION");
                            return row;
                        });
        var plan =
                check(
                        "FORMAT_OPTIONS_INVALID",
                        () ->
                                TournamentStartPlan.create(
                                        entries,
                                        new Options(
                                                FourTeams.valueOf(state.s("four_team_mode")),
                                                TwelveTeams.valueOf(state.s("twelve_team_mode")),
                                                state.bool("has_final"),
                                                state.bool("has_third_place"),
                                                TieBreaker.valueOf(state.s("tie_breaker")))));
        Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
        check(
                "START_CLOCK_OR_DURATION_INVALID",
                () -> {
                    require(
                            !at.isBefore(active.startAt())
                                    && at.isBefore(active.endAt())
                                    && !at.isBefore(binding.time("registration_closed_at")),
                            "START_OUTSIDE_AUTHORITATIVE_INTERVAL");
                    require(
                            current.getMatchDurationMinutes() != null
                                    && current.getMatchDurationMinutes() > 0,
                            "MATCH_DURATION_REQUIRED");
                    return true;
                });
        return new Prepared(season, state.n("version"), plan, at);
    }

    private List<TournamentStartPlan.Entry> officialInventory(
            long tournament, WorkflowTransaction.Locked scope, Set<Long> locked) {
        var materializer = new OfficialEntryMaterializer(em);
        materializer.inventory(tournament, registrations);
        var roster = new WorkflowRosterReader(em, registrations);
        var result = new ArrayList<TournamentStartPlan.Entry>();
        var entries =
                rows(
                        "SELECT id,team_id,seed_number FROM tournament_teams WHERE tournament_id=:id ORDER BY team_id,id",
                        "id",
                        tournament);
        for (Row r : entries) {
            var verified = roster.entry(r.n("id"));
            require(
                    !verified.players().isEmpty()
                            && verified.players().stream()
                                    .allMatch(p -> locked.contains(p.userId())),
                    "ROSTER_LOCK_INVENTORY_CHANGED");
            var receipt = verified.receipt();
            require(!clock.instant().isBefore(receipt.occurredAt()), "START_BEFORE_APPROVAL");
            int seed = r.has("seed_number") ? Math.toIntExact(r.n("seed_number")) : 0;
            result.add(
                    new TournamentStartPlan.Entry(
                            r.n("id"), seed, 0, receipt.rosterFingerprint(), receipt.commandId()));
        }
        result.sort(
                Comparator.comparingInt(TournamentStartPlan.Entry::seed)
                        .thenComparingLong(TournamentStartPlan.Entry::id));
        var fixed = new ArrayList<TournamentStartPlan.Entry>();
        for (var e : result)
            fixed.add(
                    new TournamentStartPlan.Entry(
                            e.id(),
                            e.seed(),
                            fixed.size() + 1,
                            e.rosterFingerprint(),
                            e.materializationCommandId()));
        return fixed;
    }

    private void verifyClosure(Row binding, long tournament) {
        var row =
                one(
                        "SELECT * FROM tournament_registration_closures WHERE tournament_id=:t",
                        "t",
                        tournament);
        require(
                binding.has("registration_closed_at")
                        && binding.time("registration_closed_at").equals(row.time("occurred_at"))
                        && binding.n("close_version") == 2
                        && row.n("expected_version") == 1
                        && row.n("resulting_version") == 2,
                "OFFICIAL_REGISTRATION_CLOSURE_REQUIRED");
        var receipt = decode(row.json("receipt_json"), RegistrationWorkflowV2.CloseReceipt.class);
        var command =
                new SeasonRegistrationProtocol.Command(
                        row.s("command_id"),
                        "CLOSE_REGISTRATION",
                        tournament,
                        0,
                        1,
                        List.of(),
                        null);
        String digest =
                command.fingerprint(
                        row.n("actor_user_id"),
                        tournament,
                        binding.n("sport_id"),
                        binding.n("season_id"));
        require(
                row.s("command_fingerprint").equals(digest)
                        && receipt.protocol().equals(SeasonRegistrationProtocol.VERSION)
                        && receipt.fingerprint().equals(digest)
                        && receipt.commandId().equals(command.commandId())
                        && receipt.tournamentId().equals(Long.toString(tournament))
                        && receipt.seasonId().equals(Long.toString(binding.n("season_id")))
                        && receipt.version().equals("2")
                        && receipt.occurredAt().equals(row.time("occurred_at")),
                "CORRUPT_REGISTRATION_CLOSURE");
    }

    private void verifyActivation(long season, long sport, int version, Instant proof) {
        var audits =
                rows(
                        "SELECT * FROM rank_season_lifecycle_audits WHERE season_id=:id ORDER BY new_version",
                        "id",
                        season);
        long previous = 0;
        String status = null;
        Instant time = null;
        Row active = null;
        for (Row row : audits) {
            require(
                    row.n("sport_id") == sport
                            && row.n("previous_version") == previous
                            && row.n("new_version") == previous + 1
                            && Objects.equals(row.s("previous_status"), status)
                            && (time == null || !row.time("occurred_at").isBefore(time)),
                    "BROKEN_START_SEASON_HISTORY");
            previous = row.n("new_version");
            status = row.s("new_status");
            time = row.time("occurred_at");
            if (status.equals("ACTIVE")) active = row;
        }
        require(
                previous == version
                        && "ACTIVE".equals(status)
                        && active != null
                        && proof != null
                        && proof.equals(active.time("occurred_at")),
                "START_SEASON_PROVENANCE_REQUIRED");
        Row a = active;
        var commands =
                rows(
                        "SELECT command_id,command_fingerprint,actor_user_id,operation,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json FROM season_workflow_commands WHERE season_id=:id AND operation='ACTIVATE'",
                        "id",
                        season);
        require(commands.size() == 1, "START_ACTIVATION_COMMAND_REQUIRED");
        Row c = commands.getFirst();
        var receipt = decode(c.s("receipt_json"), SeasonWorkflowV2.Receipt.class);
        String digest =
                SeasonRegistrationProtocol.digest(
                        List.of(
                                "SEASON_LIFECYCLE_V2",
                                "ACTIVATE",
                                c.n("actor_user_id"),
                                sport,
                                season,
                                a.n("previous_version")));
        require(
                receipt.protocol().equals("SEASON_LIFECYCLE_V2")
                        && receipt.operation().equals("ACTIVATE")
                        && c.s("operation").equals("ACTIVATE")
                        && a.s("source").equals("MANUAL")
                        && a.n("actor_user_id") == c.n("actor_user_id")
                        && c.s("command_fingerprint").equals(digest)
                        && receipt.fingerprint().equals(digest)
                        && receipt.commandId().equals(c.s("command_id"))
                        && receipt.auditId().equals(Long.toString(a.n("id")))
                        && receipt.seasonId().equals(Long.toString(season))
                        && receipt.sportId().equals(Long.toString(sport))
                        && receipt.status().equals("ACTIVE")
                        && receipt.version() == version
                        && receipt.occurredAt().equals(proof),
                "CORRUPT_START_ACTIVATION_RECEIPT");
    }

    private String intent(long actor, long tournament, Command c) {
        return SeasonRegistrationProtocol.digest(
                List.of(PROTOCOL, c.commandId(), actor, tournament, c.expectedVersion()));
    }

    private String generation(TournamentStartPlan.Plan plan) {
        return SeasonRegistrationProtocol.digest(
                List.of(TournamentStartPlan.ALGORITHM, encode(plan)));
    }

    private String encode(Object v) {
        try {
            return json.writeValueAsString(v);
        } catch (Exception e) {
            throw new IllegalStateException("START_SERIALIZATION_FAILED");
        }
    }

    private <T> T decode(String v, Class<T> type) {
        try {
            return json.readValue(v, type);
        } catch (Exception e) {
            throw new ConflictException("CORRUPT_START_RECEIPT");
        }
    }

    private record Row(Map<String, Object> values) {
        boolean has(String k) {
            return values.get(k) != null;
        }

        long n(String k) {
            if (values.get(k) instanceof Number n) return n.longValue();
            throw new ConflictException("INVALID_START_NUMBER");
        }

        String s(String k) {
            return Objects.toString(values.get(k), null);
        }

        boolean bool(String k) {
            Object v = values.get(k);
            if (v instanceof Boolean b) return b;
            if (v instanceof Number n && (n.intValue() == 0 || n.intValue() == 1))
                return n.intValue() == 1;
            throw new ConflictException("INVALID_START_BOOLEAN");
        }

        String json(String k) {
            Object v = values.get(k);
            return v instanceof byte[] b
                    ? new String(b, java.nio.charset.StandardCharsets.UTF_8)
                    : Objects.toString(v, null);
        }

        Instant time(String k) {
            Object v = values.get(k);
            if (v instanceof Timestamp t) return t.toInstant();
            if (v instanceof LocalDateTime t) return t.toInstant(ZoneOffset.UTC);
            throw new ConflictException("INVALID_START_TIME");
        }
    }

    private List<Row> rows(String sql, Object... p) {
        Query q = em.createNativeQuery(sql, Tuple.class);
        for (int i = 0; i < p.length; i += 2) q.setParameter((String) p[i], p[i + 1]);
        @SuppressWarnings("unchecked")
        List<Tuple> result = q.getResultList();
        return result.stream()
                .map(
                        t -> {
                            Map<String, Object> m = new HashMap<>();
                            for (var e : t.getElements())
                                m.put(e.getAlias().toLowerCase(Locale.ROOT), t.get(e));
                            return new Row(m);
                        })
                .toList();
    }

    private Row one(String sql, Object... p) {
        var rows = rows(sql, p);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Tournament evidence not found");
        require(rows.size() == 1, "AMBIGUOUS_START_EVIDENCE");
        return rows.getFirst();
    }

    private long number(String sql, Object... p) {
        Row row = one(sql, p);
        return ((Number) row.values().values().iterator().next()).longValue();
    }

    private int update(String sql, Object... p) {
        Query q = em.createNativeQuery(sql);
        for (int i = 0; i < p.length; i += 2) q.setParameter((String) p[i], p[i + 1]);
        int result = q.executeUpdate();
        require(result == 1, "START_WRITE_FAILED");
        return result;
    }

    private Result persist(
            Tournament tournament,
            Command command,
            TournamentStartPlan.Plan plan,
            String fingerprint,
            String generation,
            Instant at) {
        long id = tournament.getId();
        for (var e : plan.entrants())
            update(
                    "INSERT INTO tournament_start_entrants(tournament_id,entry_id,seed_number,draw_lot,roster_fingerprint,materialization_command_id) VALUES(:t,:e,:s,:d,:f,:c)",
                    "t",
                    id,
                    "e",
                    e.id(),
                    "s",
                    e.seed(),
                    "d",
                    e.drawLot(),
                    "f",
                    e.rosterFingerprint(),
                    "c",
                    e.materializationCommandId());
        for (var g : plan.groups()) {
            update(
                    "INSERT INTO tournament_start_groups(tournament_id,group_number,name) VALUES(:t,:n,:name)",
                    "t",
                    id,
                    "n",
                    g.number(),
                    "name",
                    g.name());
            for (long entry : g.entries())
                update(
                        "INSERT INTO tournament_start_group_members(tournament_id,group_number,entry_id) VALUES(:t,:g,:e)",
                        "t",
                        id,
                        "g",
                        g.number(),
                        "e",
                        entry);
        }
        for (var q : plan.qualifiers())
            update(
                    "INSERT INTO tournament_start_qualifiers(tournament_id,qualifier_number,kind,group_number,placement,algorithm_slot) VALUES(:t,:n,:k,:g,:p,:a)",
                    "t",
                    id,
                    "n",
                    q.number(),
                    "k",
                    q.kind(),
                    "g",
                    q.group(),
                    "p",
                    q.placement(),
                    "a",
                    q.algorithmSlot());
        var rounds = new TreeMap<Integer, TournamentRound>();
        for (int number :
                plan.fixtures().stream()
                        .map(TournamentStartPlan.Fixture::round)
                        .distinct()
                        .sorted()
                        .toList()) {
            var round = new TournamentRound();
            round.setTournament(tournament);
            round.setRoundNumber(number);
            round.setName("Round " + number);
            round.setMatchDurationMinutes(tournament.getMatchDurationMinutes());
            round.setStatus("PENDING");
            em.persist(round);
            em.flush();
            require(round.getId() != null, "GENERATED_ROUND_REQUIRED");
            rounds.put(number, round);
            update(
                    "INSERT INTO tournament_start_rounds(tournament_id,round_number,round_id) VALUES(:t,:n,:id)",
                    "t",
                    id,
                    "n",
                    number,
                    "id",
                    round.getId());
        }
        var matches = new TreeMap<Integer, Match>();
        for (var f : plan.fixtures()) {
            var m = new Match();
            m.setTournament(tournament);
            m.setRound(rounds.get(f.round()));
            m.setMatchNumber(f.matchNumber());
            m.setStatus("CREATED");
            m.setTeam1Score(null);
            m.setTeam2Score(null);
            if (f.home().kind().equals("Entrant"))
                m.setTeam1TournamentTeam(
                        em.getReference(TournamentTeam.class, f.home().reference()));
            if (f.away().kind().equals("Entrant"))
                m.setTeam2TournamentTeam(
                        em.getReference(TournamentTeam.class, f.away().reference()));
            em.persist(m);
            em.flush();
            require(m.getId() != null, "GENERATED_MATCH_REQUIRED");
            matches.put(f.number(), m);
            update(
                    "INSERT INTO tournament_start_fixtures(tournament_id,fixture_number,round_number,round_id,match_number,match_id,group_number,stage,third_place) VALUES(:t,:n,:r,:rid,:m,:id,:g,:stage,:third)",
                    "t",
                    id,
                    "n",
                    f.number(),
                    "r",
                    f.round(),
                    "rid",
                    rounds.get(f.round()).getId(),
                    "m",
                    f.matchNumber(),
                    "id",
                    m.getId(),
                    "g",
                    f.group(),
                    "stage",
                    f.group() == null ? "KNOCKOUT" : "GROUP",
                    "third",
                    f.thirdPlace());
        }
        var sources = new ArrayList<SourceRow>();
        var fixturesById = new HashMap<Integer, TournamentStartPlan.Fixture>();
        plan.fixtures().forEach(f -> fixturesById.put(f.number(), f));
        for (var f : plan.fixtures())
            for (int index = 0; index < 2; index++) {
                var slot = index == 0 ? f.home() : f.away();
                String target = index == 0 ? "TEAM1" : "TEAM2";
                Long entry = slot.kind().equals("Entrant") ? slot.reference() : null;
                Integer source =
                        Set.of("Winner", "Loser").contains(slot.kind())
                                ? Math.toIntExact(slot.reference())
                                : null;
                Integer qualifier =
                        slot.kind().equals("Qualification")
                                ? Math.toIntExact(slot.reference())
                                : null;
                if (slot.kind().equals("Winner")) {
                    var parent = matches.get(source);
                    require(parent.getNextMatch() == null, "DUPLICATE_WINNER_DESTINATION");
                    parent.setNextMatch(matches.get(f.number()));
                    parent.setNextMatchSlot(target);
                }
                update(
                        "INSERT INTO tournament_start_sources(tournament_id,fixture_number,round_number,slot,kind,entry_id,source_fixture,source_round,qualifier_number) VALUES(:t,:n,:r,:s,:k,:e,:f,:fr,:q)",
                        "t",
                        id,
                        "n",
                        f.number(),
                        "r",
                        f.round(),
                        "s",
                        target,
                        "k",
                        slot.kind(),
                        "e",
                        entry,
                        "f",
                        source,
                        "fr",
                        source == null ? null : fixturesById.get(source).round(),
                        "q",
                        qualifier);
                sources.add(
                        new SourceRow(
                                f.number(),
                                target,
                                slot.kind(),
                                entry == null ? null : entry.toString(),
                                source,
                                qualifier));
            }
        em.flush();
        return new Result(
                PROTOCOL,
                command.commandId(),
                Long.toString(id),
                Long.toString(Math.addExact(command.expectedVersion(), 1)),
                fingerprint,
                generation,
                at,
                plan.options(),
                plan.entrants().stream()
                        .map(
                                e ->
                                        new EntrantRow(
                                                Long.toString(e.id()),
                                                e.seed(),
                                                e.drawLot(),
                                                e.rosterFingerprint(),
                                                e.materializationCommandId()))
                        .toList(),
                plan.groups().stream()
                        .map(
                                g ->
                                        new GroupRow(
                                                g.number(),
                                                g.name(),
                                                g.entries().stream()
                                                        .map(Object::toString)
                                                        .toList()))
                        .toList(),
                rounds.entrySet().stream()
                        .map(e -> new RoundRow(e.getValue().getId().toString(), e.getKey()))
                        .toList(),
                plan.fixtures().stream()
                        .map(
                                f ->
                                        new FixtureRow(
                                                matches.get(f.number()).getId().toString(),
                                                f.number(),
                                                f.round(),
                                                f.matchNumber(),
                                                f.group(),
                                                f.thirdPlace()))
                        .toList(),
                plan.qualifiers(),
                sources);
    }

    private StructureView readback(
            Row header, Tournament tournament, WorkflowTransaction.Locked scope) {
        require(
                header.s("capture_state").equals("FROZEN")
                        && header.s("protocol").equals(PROTOCOL)
                        && header.s("algorithm").equals(TournamentStartPlan.ALGORITHM)
                        && header.n("structure_version") == 1
                        && tournament.getId() == header.n("tournament_id")
                        && scope.sport().getId() == header.n("sport_id")
                        && Set.of("ONGOING", "COMPLETED").contains(tournament.getStatus()),
                "UNRECONCILED_START_HEADER");
        Row stored =
                one(
                        "SELECT command_id,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json FROM tournament_start_receipts WHERE tournament_id=:t",
                        "t",
                        tournament.getId());
        Result result = decode(stored.s("receipt_json"), Result.class);
        require(
                result.protocol().equals(PROTOCOL)
                        && result.commandId().equals(header.s("command_id"))
                        && stored.s("command_id").equals(result.commandId())
                        && result.tournamentId().equals(tournament.getId().toString())
                        && result.version().equals(Long.toString(header.n("resulting_version")))
                        && result.fingerprint().equals(header.s("request_fingerprint"))
                        && result.startedAt().equals(header.time("started_at")),
                "CORRUPT_START_RECEIPT");
        var entries =
                rows(
                                "SELECT * FROM tournament_start_entrants WHERE tournament_id=:t ORDER BY seed_number,entry_id",
                                "t",
                                tournament.getId())
                        .stream()
                        .map(
                                r ->
                                        new EntrantRow(
                                                Long.toString(r.n("entry_id")),
                                                Math.toIntExact(r.n("seed_number")),
                                                Math.toIntExact(r.n("draw_lot")),
                                                r.s("roster_fingerprint"),
                                                r.s("materialization_command_id")))
                        .toList();
        require(
                entries.equals(result.entrants()) && entries.size() == header.n("entrant_count"),
                "CORRUPT_START_ENTRANTS");
        new OfficialEntryMaterializer(em).inventory(tournament.getId(), registrations);
        for (var e : entries) {
            var proof =
                    new WorkflowRosterReader(em, registrations).entry(Long.parseLong(e.entryId()));
            require(
                    proof.receipt().rosterFingerprint().equals(e.rosterFingerprint())
                            && proof.receipt().commandId().equals(e.materializationCommandId()),
                    "START_FROZEN_PROVENANCE_CHANGED");
        }
        Options options = decode(header.json("options_json"), Options.class);
        var plan =
                TournamentStartPlan.create(
                        entries.stream()
                                .map(
                                        e ->
                                                new TournamentStartPlan.Entry(
                                                        Long.parseLong(e.entryId()),
                                                        e.seed(),
                                                        e.drawLot(),
                                                        e.rosterFingerprint(),
                                                        e.materializationCommandId()))
                                .toList(),
                        options);
        require(
                options.equals(result.options())
                        && generation(plan).equals(header.s("generation_fingerprint"))
                        && result.generationFingerprint()
                                .equals(header.s("generation_fingerprint")),
                "CORRUPT_START_GENERATION");
        var groups =
                rows(
                                "SELECT * FROM tournament_start_groups WHERE tournament_id=:t ORDER BY group_number",
                                "t",
                                tournament.getId())
                        .stream()
                        .map(
                                r ->
                                        new GroupRow(
                                                (int) r.n("group_number"),
                                                r.s("name"),
                                                rows(
                                                                "SELECT entry_id FROM tournament_start_group_members WHERE tournament_id=:t AND group_number=:g ORDER BY entry_id",
                                                                "t",
                                                                tournament.getId(),
                                                                "g",
                                                                r.n("group_number"))
                                                        .stream()
                                                        .map(m -> Long.toString(m.n("entry_id")))
                                                        .toList()))
                        .toList();
        require(groups.size() == header.n("group_count"), "START_GROUP_COUNT");
        for (var g : groups) {
            var expected =
                    result.groups().stream()
                            .filter(v -> v.number() == g.number())
                            .findFirst()
                            .orElseThrow();
            require(
                    g.name().equals(expected.name())
                            && new HashSet<>(g.entries()).equals(new HashSet<>(expected.entries())),
                    "START_GROUP_MEMBERS_CHANGED");
        }
        require(result.groups().size() == groups.size(), "START_GROUP_INVENTORY");
        require(
                rows(
                                "SELECT * FROM tournament_start_rounds WHERE tournament_id=:t ORDER BY round_number",
                                "t",
                                tournament.getId())
                        .stream()
                        .map(
                                r ->
                                        new RoundRow(
                                                Long.toString(r.n("round_id")),
                                                (int) r.n("round_number")))
                        .toList()
                        .equals(result.rounds()),
                "START_ROUNDS_CHANGED");
        var actualFixtures =
                rows(
                        "SELECT f.*,m.tournament_id AS actual_tournament,m.round_id AS actual_round,m.match_number AS actual_number,m.tournament_team1_id,m.tournament_team2_id,m.next_match_id,m.next_match_slot,m.status AS match_status,m.winner_tournament_team_id,m.result_recorded_at,m.rating_processed_at FROM tournament_start_fixtures f JOIN matches m ON m.id=f.match_id WHERE f.tournament_id=:t ORDER BY f.fixture_number",
                        "t",
                        tournament.getId());
        require(
                actualFixtures.size() == header.n("fixture_count")
                        && actualFixtures.size() == result.fixtures().size()
                        && result.rounds().size() == header.n("round_count"),
                "START_FIXTURE_COUNT");
        for (int i = 0; i < actualFixtures.size(); i++) {
            var r = actualFixtures.get(i);
            var expected = result.fixtures().get(i);
            require(
                    new FixtureRow(
                                            Long.toString(r.n("match_id")),
                                            (int) r.n("fixture_number"),
                                            (int) r.n("round_number"),
                                            (int) r.n("match_number"),
                                            r.has("group_number")
                                                    ? (int) r.n("group_number")
                                                    : null,
                                            r.bool("third_place"))
                                    .equals(expected)
                            && r.n("actual_tournament") == tournament.getId()
                            && r.n("actual_round") == r.n("round_id")
                            && r.n("actual_number") == r.n("match_number"),
                    "START_MATCH_IDENTITY_CHANGED");
        }
        var sources =
                rows(
                                "SELECT * FROM tournament_start_sources WHERE tournament_id=:t ORDER BY fixture_number,slot",
                                "t",
                                tournament.getId())
                        .stream()
                        .map(
                                r ->
                                        new SourceRow(
                                                (int) r.n("fixture_number"),
                                                r.s("slot"),
                                                r.s("kind"),
                                                r.has("entry_id")
                                                        ? Long.toString(r.n("entry_id"))
                                                        : null,
                                                r.has("source_fixture")
                                                        ? (int) r.n("source_fixture")
                                                        : null,
                                                r.has("qualifier_number")
                                                        ? (int) r.n("qualifier_number")
                                                        : null))
                        .toList();
        require(
                sources.equals(result.sources()) && sources.size() == 2 * result.fixtures().size(),
                "START_SLOT_PROVENANCE_CHANGED");
        var qualifiers =
                rows(
                                "SELECT * FROM tournament_start_qualifiers WHERE tournament_id=:t ORDER BY qualifier_number",
                                "t",
                                tournament.getId())
                        .stream()
                        .map(
                                r ->
                                        new TournamentStartPlan.Qualifier(
                                                (int) r.n("qualifier_number"),
                                                r.s("kind"),
                                                r.has("group_number")
                                                        ? (int) r.n("group_number")
                                                        : null,
                                                r.has("placement") ? (int) r.n("placement") : null,
                                                r.has("algorithm_slot")
                                                        ? (int) r.n("algorithm_slot")
                                                        : null))
                        .toList();
        require(
                qualifiers.equals(result.qualifiers())
                        && qualifiers.size() == header.n("qualifier_count"),
                "START_QUALIFICATION_CHANGED");

        require(
                plan.groups().stream()
                                .map(
                                        g ->
                                                new GroupRow(
                                                        g.number(),
                                                        g.name(),
                                                        g.entries().stream()
                                                                .map(Object::toString)
                                                                .toList()))
                                .toList()
                                .equals(result.groups())
                        && plan.qualifiers().equals(qualifiers),
                "START_PLAN_CHANGED");
        for (var f : plan.fixtures()) {
            var r =
                    result.fixtures().stream()
                            .filter(x -> x.number() == f.number())
                            .findFirst()
                            .orElseThrow();
            require(
                    r.round() == f.round()
                            && r.matchNumber() == f.matchNumber()
                            && Objects.equals(r.group(), f.group())
                            && r.thirdPlace() == f.thirdPlace(),
                    "START_PLAN_FIXTURE_CHANGED");
            for (int side = 0; side < 2; side++) {
                var slot = side == 0 ? f.home() : f.away();
                String name = side == 0 ? "TEAM1" : "TEAM2";
                var source =
                        sources.stream()
                                .filter(x -> x.fixture() == f.number() && x.slot().equals(name))
                                .findFirst()
                                .orElseThrow();
                require(
                        source.kind().equals(slot.kind())
                                && Objects.equals(
                                        source.entryId(),
                                        slot.kind().equals("Entrant")
                                                ? Long.toString(slot.reference())
                                                : null)
                                && Objects.equals(
                                        source.sourceFixture(),
                                        Set.of("Winner", "Loser").contains(slot.kind())
                                                ? Math.toIntExact(slot.reference())
                                                : null)
                                && Objects.equals(
                                        source.qualifier(),
                                        slot.kind().equals("Qualification")
                                                ? Math.toIntExact(slot.reference())
                                                : null),
                        "START_PLAN_SOURCE_CHANGED");
            }
        }
        boolean progressed =
                actualFixtures.stream()
                        .anyMatch(
                                r ->
                                        !Set.of("CREATED", "SCHEDULED")
                                                        .contains(r.s("match_status"))
                                                || r.has("winner_tournament_team_id")
                                                || r.has("result_recorded_at")
                                                || r.has("rating_processed_at")
                                                || sources.stream()
                                                        .filter(
                                                                source ->
                                                                        source.fixture()
                                                                                == (int)
                                                                                        r.n(
                                                                                                "fixture_number"))
                                                        .anyMatch(
                                                                source -> {
                                                                    String key =
                                                                            source.slot()
                                                                                            .equals(
                                                                                                    "TEAM1")
                                                                                    ? "tournament_team1_id"
                                                                                    : "tournament_team2_id";
                                                                    return !Objects.equals(
                                                                            r.has(key)
                                                                                    ? Long.toString(
                                                                                            r.n(
                                                                                                    key))
                                                                                    : null,
                                                                            source.entryId());
                                                                }));
        com.sporthub.service.TournamentResultWorkflow.View competition = null;
        if (progressed) {
            require(currentStructureVerifier != null, "RESULT_STRUCTURE_VERIFIER_REQUIRED");
            competition = currentStructureVerifier.apply(tournament.getId());
            require(
                    competition != null
                            && competition.tournamentId().equals(result.tournamentId())
                            && competition.startCommandId().equals(result.commandId())
                            && competition
                                    .generationFingerprint()
                                    .equals(result.generationFingerprint()),
                    "RESULT_STRUCTURE_SCOPE_CHANGED");
        }
        for (var r : actualFixtures) {
            int local = (int) r.n("fixture_number");
            if (!progressed) {
                require(
                        Set.of("CREATED", "SCHEDULED").contains(r.s("match_status"))
                                && !r.has("winner_tournament_team_id")
                                && !r.has("result_recorded_at")
                                && !r.has("rating_processed_at"),
                        "START_RESULT_BOUNDARY_CHANGED");
                for (var source : sources.stream().filter(x -> x.fixture() == local).toList()) {
                    String key =
                            source.slot().equals("TEAM1")
                                    ? "tournament_team1_id"
                                    : "tournament_team2_id";
                    require(
                            Objects.equals(
                                    r.has(key) ? Long.toString(r.n(key)) : null, source.entryId()),
                            "START_MATCH_SLOT_CHANGED");
                }
            }
            var next =
                    sources.stream()
                            .filter(
                                    x ->
                                            x.kind().equals("Winner")
                                                    && Objects.equals(x.sourceFixture(), local))
                            .toList();
            require(next.size() <= 1, "START_DUPLICATE_PROGRESSION");
            if (next.isEmpty())
                require(
                        !r.has("next_match_id") && !r.has("next_match_slot"),
                        "START_UNEXPECTED_PROGRESSION");
            else {
                var dest =
                        result.fixtures().stream()
                                .filter(x -> x.number() == next.getFirst().fixture())
                                .findFirst()
                                .orElseThrow();
                require(
                        r.has("next_match_id")
                                && Long.toString(r.n("next_match_id")).equals(dest.id())
                                && next.getFirst().slot().equals(r.s("next_match_slot")),
                        "START_PROGRESSION_CHANGED");
            }
        }
        return new StructureView(result, competition);
    }
}
