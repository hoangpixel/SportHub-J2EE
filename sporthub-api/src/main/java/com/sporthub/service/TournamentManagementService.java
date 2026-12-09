package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.TournamentPlanner;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.dao.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class TournamentManagementService {
    @PersistenceContext private EntityManager em;
    private final com.sporthub.config.TournamentSchemaVerifier schema;
    private final TournamentLocationService locations;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private com.sporthubrank.persistence.TournamentSeasonBinding workflowBinding;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void workflowBinding(com.sporthubrank.persistence.TournamentSeasonBinding binding) {
        this.workflowBinding = binding;
    }

    public TournamentManagementService(
            JdbcTemplate jdbc,
            ObjectMapper json,
            com.sporthub.config.TournamentSchemaVerifier schema,
            TournamentLocationService locations) {
        this.locations = locations;
        this.schema = schema;
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Input(
            String name,
            String description,
            long sportId,
            LocalDate registrationStart,
            LocalDate registrationEnd,
            LocalDate startDate,
            LocalDate endDate,
            int maxTeams,
            String bracketType,
            Options options,
            boolean ranked,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = IntegerField.class)
                    Integer minPlayersPerTeam,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = IntegerField.class)
                    Integer maxPlayersPerTeam,
            int breakDurationMinutes,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    TournamentLocationService.Selection location,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
                            using = IntegerField.class)
                    Integer minRatingPoints,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
                            using = IntegerField.class)
                    Integer maxRatingPoints) {
        public Input(
                String name,
                String description,
                long sportId,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                int maxTeams,
                String bracketType,
                Options options,
                boolean ranked,
                Integer minPlayersPerTeam,
                Integer maxPlayersPerTeam,
                int breakDurationMinutes) {
            this(
                    name,
                    description,
                    sportId,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    bracketType,
                    options,
                    ranked,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    breakDurationMinutes,
                    null);
        }

        public Input(
                String name,
                String description,
                long sportId,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                int maxTeams,
                String bracketType,
                Options options,
                boolean ranked,
                Integer minPlayersPerTeam,
                Integer maxPlayersPerTeam,
                int breakDurationMinutes,
                TournamentLocationService.Selection location) {
            this(
                    name,
                    description,
                    sportId,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    bracketType,
                    options,
                    ranked,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    breakDurationMinutes,
                    location,
                    null,
                    null);
        }

        public Input {
            if (minRatingPoints != null && minRatingPoints < 0
                    || maxRatingPoints != null && maxRatingPoints < 0
                    || minRatingPoints != null
                            && maxRatingPoints != null
                            && minRatingPoints > maxRatingPoints
                    || !ranked && (minRatingPoints != null || maxRatingPoints != null))
                throw new IllegalArgumentException("INVALID_RATING_BOUNDS");
            if (name == null
                    || name.isBlank()
                    || name.length() > 200
                    || description != null && description.length() > 10000
                    || sportId <= 0
                    || registrationStart == null
                    || registrationEnd == null
                    || startDate == null
                    || endDate == null
                    || registrationStart.isAfter(registrationEnd)
                    || registrationEnd.isAfter(startDate)
                    || startDate.isAfter(endDate)
                    || !TournamentPlanner.supports(maxTeams)
                    || !"SINGLE_ELIMINATION".equals(bracketType)
                    || options == null
                    || minPlayersPerTeam != null
                            && (minPlayersPerTeam < 1 || minPlayersPerTeam > 100)
                    || maxPlayersPerTeam != null
                            && (maxPlayersPerTeam < 1 || maxPlayersPerTeam > 100)
                    || (minPlayersPerTeam == null ? 1 : minPlayersPerTeam)
                            > (maxPlayersPerTeam == null ? 100 : maxPlayersPerTeam)
                    || breakDurationMinutes < 0
                    || breakDurationMinutes > 1440)
                throw new IllegalArgumentException("INVALID_TOURNAMENT_FIELDS");
        }
    }

    public record Write(String commandId, Long expectedVersion, Input tournament) {
        public Write {
            command(commandId);
            if (tournament == null || expectedVersion != null && expectedVersion <= 0)
                throw new IllegalArgumentException("INVALID_TOURNAMENT_REQUEST");
        }
    }

    public static final class IntegerField
            extends com.fasterxml.jackson.databind.JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(
                com.fasterxml.jackson.core.JsonParser parser,
                com.fasterxml.jackson.databind.DeserializationContext context)
                throws java.io.IOException {
            if (!parser.hasToken(com.fasterxml.jackson.core.JsonToken.VALUE_NUMBER_INT))
                throw com.fasterxml.jackson.databind.JsonMappingException.from(
                        parser, "INTEGER_ROSTER_SIZE_REQUIRED");
            return parser.getIntValue();
        }
    }

    public record Cancel(String commandId, long expectedVersion, String reason) {
        public Cancel {
            command(commandId);
            if (expectedVersion <= 0 || reason == null || reason.isBlank() || reason.length() > 500)
                throw new IllegalArgumentException("CANCELLATION_REASON_REQUIRED");
        }
    }

    public record View(
            long id,
            String name,
            String description,
            long sportId,
            String sportName,
            String status,
            LocalDate registrationStart,
            LocalDate registrationEnd,
            LocalDate startDate,
            LocalDate endDate,
            Integer maxTeams,
            String bracketType,
            Options options,
            boolean ranked,
            Integer minPlayersPerTeam,
            Integer maxPlayersPerTeam,
            Integer matchDurationMinutes,
            int breakDurationMinutes,
            Long version,
            String cancellationReason,
            long registeredTeams,
            long approvedTeams,
            long matches,
            boolean editable,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    TournamentLocationService.Location location,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    Integer minRatingPoints,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    Integer maxRatingPoints) {
        public View(
                long id,
                String name,
                String description,
                long sportId,
                String sportName,
                String status,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                Integer maxTeams,
                String bracketType,
                Options options,
                boolean ranked,
                Integer minPlayersPerTeam,
                Integer maxPlayersPerTeam,
                Integer matchDurationMinutes,
                int breakDurationMinutes,
                Long version,
                String cancellationReason,
                long registeredTeams,
                long approvedTeams,
                long matches,
                boolean editable) {
            this(
                    id,
                    name,
                    description,
                    sportId,
                    sportName,
                    status,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    bracketType,
                    options,
                    ranked,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    matchDurationMinutes,
                    breakDurationMinutes,
                    version,
                    cancellationReason,
                    registeredTeams,
                    approvedTeams,
                    matches,
                    editable,
                    null);
        }

        public View(
                long id,
                String name,
                String description,
                long sportId,
                String sportName,
                String status,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                Integer maxTeams,
                String bracketType,
                Options options,
                boolean ranked,
                Integer minPlayersPerTeam,
                Integer maxPlayersPerTeam,
                Integer matchDurationMinutes,
                int breakDurationMinutes,
                Long version,
                String cancellationReason,
                long registeredTeams,
                long approvedTeams,
                long matches,
                boolean editable,
                TournamentLocationService.Location location) {
            this(
                    id,
                    name,
                    description,
                    sportId,
                    sportName,
                    status,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    bracketType,
                    options,
                    ranked,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    matchDurationMinutes,
                    breakDurationMinutes,
                    version,
                    cancellationReason,
                    registeredTeams,
                    approvedTeams,
                    matches,
                    editable,
                    location,
                    null,
                    null);
        }
    }

    public record Listing(List<View> content, int number, long totalElements, int totalPages) {}

    public record PreviewRequest(
            Long tournamentId,
            long sportId,
            int maxTeams,
            LocalDate startDate,
            LocalDate endDate,
            int breakDurationMinutes,
            Options options,
            List<Entrant> entrants) {
        public PreviewRequest {
            if (tournamentId != null && tournamentId <= 0
                    || sportId <= 0
                    || !TournamentPlanner.supports(maxTeams)
                    || startDate == null
                    || endDate == null
                    || startDate.isAfter(endDate)
                    || breakDurationMinutes < 0
                    || breakDurationMinutes > 1440
                    || entrants == null
                    || entrants.size() > maxTeams)
                throw new IllegalArgumentException("INVALID_PREVIEW");
            entrants = List.copyOf(entrants);
        }
    }

    public record Preview(
            String source,
            int actualTeamCount,
            int capacity,
            int matchDurationMinutes,
            long groupMatches,
            long knockoutMatches,
            long totalMatches,
            long sequentialMinutes,
            List<String> warnings,
            Plan plan,
            List<Node> qualificationExample) {}

    private record State(long version, Options options, String reason) {}

    @Transactional(readOnly = true)
    public TournamentLocationService.Capabilities locationCapabilities(long actor) {
        authorize(actor, false);
        return locations.capabilities(actor);
    }

    @Transactional(readOnly = true)
    public TournamentLocationService.VenueOptions locationVenues(long actor, int page, int size) {
        authorize(actor, false);
        return locations.venues(actor, page, size);
    }

    @Transactional(readOnly = true)
    public Listing list(long actor, String query, Long sport, String status, int page, int size) {
        authorize(actor, false);
        if (page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size
                || query != null && query.length() > 200
                || sport != null && sport <= 0
                || status != null
                        && !Set.of("UPCOMING", "ONGOING", "COMPLETED", "CANCELLED")
                                .contains(status))
            throw new IllegalArgumentException("INVALID_TOURNAMENT_FILTER");
        String where =
                " where (:q='' or lower(t.name) like :q escape '!') and (:sport is null or t.sport.id=:sport) and (:status is null or t.status=:status)";
        String keyword =
                query == null || query.isBlank()
                        ? ""
                        : "%"
                                + query.strip()
                                        .toLowerCase(Locale.ROOT)
                                        .replace("!", "!!")
                                        .replace("%", "!%")
                                        .replace("_", "!_")
                                + "%";
        var count =
                em.createQuery("select count(t) from Tournament t" + where, Long.class)
                        .setParameter("q", keyword)
                        .setParameter("sport", sport)
                        .setParameter("status", status)
                        .getSingleResult();
        var rows =
                em.createQuery(
                                "select t from Tournament t join fetch t.sport left join fetch t.venue"
                                        + where
                                        + " order by case t.status when 'ONGOING' then 0 when 'UPCOMING' then 1 when 'COMPLETED' then 2 when 'CANCELLED' then 3 else 4 end, t.id desc",
                                Tournament.class)
                        .setParameter("q", keyword)
                        .setParameter("sport", sport)
                        .setParameter("status", status)
                        .setFirstResult(page * size)
                        .setMaxResults(size)
                        .getResultList();
        var pageLocations = locations.describeAll(rows);
        var facts = pageFacts(rows);
        return new Listing(
                rows.stream().map(t -> view(t, pageLocations.get(t.getId()), facts.get(t.getId()))).toList(),
                page,
                count,
                (int) ((count + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public View detail(long actor, long id) {
        authorize(actor, false);
        return view(tournament(id, false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View create(long actor, Write request) {
        requireV6();
        if (request.expectedVersion() != null)
            throw new IllegalArgumentException("CREATE_VERSION_MUST_BE_ABSENT");
        var input = request.tournament();
        Sport sport = lockSport(input.sportId());
        var seasonBinding = workflowBinding == null ? null : workflowBinding.lock(sport);
        authorize(actor, true);
        String fingerprint = hash("CREATE", 0, actor, request);
        var previous = receipt(request.commandId(), fingerprint);
        if (previous != null) return previous;
        var venue =
                input.location() == null
                        ? null
                        : locations.validateAndLock(input.sportId(), input.location());
        locations.requireVenueScope(actor, null, venue);
        if (seasonBinding != null) seasonBinding.validate(input.startDate(), input.endDate(), null);
        duration(sport);
        var row = new Tournament();
        row.setSport(sport);
        row.setCreatedBy(em.getReference(User.class, actor));
        apply(row, input, sport);
        row.setVenue(venue);
        row.setStatus("UPCOMING");
        row.setAutoGenerateBracket(false);
        em.persist(row);
        em.flush();
        if (seasonBinding != null) seasonBinding.bind(row, actor, Instant.now());
        if (input.location() != null) locations.afterFlush(row, input.location());
        var options = input.options().forCapacity(input.maxTeams());
        jdbc.update(
                "INSERT INTO tournament_management_state(tournament_id,version,four_team_mode,twelve_team_mode,has_final,has_third_place,tie_breaker) VALUES (?,1,?,?,?,?,?)",
                row.getId(),
                options.fourTeams().name(),
                options.twelveTeams().name(),
                options.hasFinal(),
                options.hasThirdPlace(),
                options.tieBreaker().name());
        View result = view(row);
        record(request.commandId(), fingerprint, "CREATE", actor, 0, result, null);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View update(long actor, long id, Write request) {
        requireV6();
        if (request.expectedVersion() == null)
            throw new IllegalArgumentException("EXPECTED_VERSION_REQUIRED");
        var input = request.tournament();
        var lockedSport = lockSport(input.sportId());
        var seasonBinding = workflowBinding == null ? null : workflowBinding.lock(lockedSport);
        authorize(actor, true);
        String fingerprint = hash("UPDATE", id, actor, request);
        var previous = receipt(request.commandId(), fingerprint);
        if (previous != null) return previous;
        var row = tournament(id, true);
        if (row.getSport().getId() != input.sportId())
            throw new ConflictException("TOURNAMENT_SPORT_IMMUTABLE");
        if (seasonBinding != null) seasonBinding.validate(input.startDate(), input.endDate(), id);
        var state = state(id, true);
        unchanged(row, state, request.expectedVersion());
        var venue =
                input.location() == null
                        ? row.getVenue()
                        : locations.validateAndLock(input.sportId(), input.location());
        locations.requireVenueScope(actor, row, venue);
        if (input.location() != null) {
            locations.beforeVenueChange(row);
            row.setVenue(venue);
        }
        apply(row, input, row.getSport());
        em.flush();
        if (input.location() != null) locations.afterFlush(row, input.location());
        var options = input.options().forCapacity(input.maxTeams());
        int changed =
                jdbc.update(
                        "UPDATE tournament_management_state SET version=version+1,four_team_mode=?,twelve_team_mode=?,has_final=?,has_third_place=?,tie_breaker=? WHERE tournament_id=? AND version=?",
                        options.fourTeams().name(),
                        options.twelveTeams().name(),
                        options.hasFinal(),
                        options.hasThirdPlace(),
                        options.tieBreaker().name(),
                        id,
                        state.version());
        if (changed != 1) throw new ConflictException("STALE_TOURNAMENT_VERSION");
        View result = view(row);
        record(request.commandId(), fingerprint, "UPDATE", actor, state.version(), result, null);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public View cancel(long actor, long id, Cancel request) {
        requireV6();
        long sportId = tournament(id, false).getSport().getId();
        var lockedSport = lockSport(sportId);
        var seasonBinding = workflowBinding == null ? null : workflowBinding.lock(lockedSport);
        authorize(actor, true);
        String fingerprint = hash("CANCEL", id, actor, request);
        var previous = receipt(request.commandId(), fingerprint);
        if (previous != null) return previous;
        var row = tournament(id, true);
        if (row.getSport().getId() != sportId)
            throw new ConflictException("TOURNAMENT_SCOPE_CHANGED");
        locations.requireVenueScope(actor, row);
        if (seasonBinding != null) seasonBinding.requireNoRequests(id);
        var state = state(id, true);
        unchanged(row, state, request.expectedVersion());
        row.setStatus("CANCELLED");
        em.flush();
        if (jdbc.update(
                        "UPDATE tournament_management_state SET version=version+1,cancellation_reason=? WHERE tournament_id=? AND version=?",
                        request.reason(),
                        id,
                        state.version())
                != 1) throw new ConflictException("STALE_TOURNAMENT_VERSION");
        View result = view(row);
        record(
                request.commandId(),
                fingerprint,
                "CANCEL",
                actor,
                state.version(),
                result,
                request.reason());
        return result;
    }

    @Transactional(readOnly = true)
    public Preview preview(long actor, PreviewRequest request) {
        authorize(actor, false);
        var sport = em.find(Sport.class, request.sportId());
        if (sport == null) throw new ResourceNotFoundException("Sport not found");
        int duration = duration(sport);
        if (request.tournamentId() != null) {
            var existing = tournament(request.tournamentId(), false);
            if (existing.getSport().getId() != request.sportId())
                throw new ConflictException("TOURNAMENT_SPORT_IMMUTABLE");
            Integer snapshot = existing.getMatchDurationMinutes();
            if (snapshot == null || snapshot <= 0 || snapshot > 1440)
                throw new ConflictException("TOURNAMENT_DURATION_NOT_CONFIGURED");
            duration = snapshot;
        }
        var plan = TournamentPlanner.create(request.entrants(), request.options());
        var scores = new HashMap<Integer, Score>();
        plan.groups()
                .forEach(g -> g.matches().forEach(m -> scores.put(m.id(), new Score(0, 0, 0, 0))));
        var qualification = TournamentPlanner.advance(plan, scores);
        long groups = plan.groups().stream().mapToLong(g -> g.matches().size()).sum(),
                knockout = qualification.size(),
                total = groups + knockout;
        long minutes = total * duration + Math.max(0, total - 1) * request.breakDurationMinutes();
        var warnings = new ArrayList<String>();
        warnings.add("HYPOTHETICAL_EXPLICIT_ENTRANTS_NOT_APPROVED_ROSTERS");
        warnings.add("QUALIFICATION_EXAMPLE_USES_DRAWN_SCORES_AND_SUPPLIED_LOTS");
        warnings.add("NO_COURT_AVAILABILITY_OR_OPERATING_HOURS_CHECKED");
        long window =
                (java.time.temporal.ChronoUnit.DAYS.between(request.startDate(), request.endDate())
                                + 1)
                        * 1440;
        if (minutes > window) warnings.add("SEQUENTIAL_ESTIMATE_EXCEEDS_DATE_WINDOW");
        return new Preview(
                "HYPOTHETICAL",
                request.entrants().size(),
                request.maxTeams(),
                duration,
                groups,
                knockout,
                total,
                minutes,
                List.copyOf(warnings),
                plan,
                qualification);
    }

    private void apply(Tournament row, Input i, Sport sport) {
        row.setName(i.name().strip());
        row.setDescription(i.description());
        row.setRegistrationStart(i.registrationStart());
        row.setRegistrationEnd(i.registrationEnd());
        row.setStartDate(i.startDate());
        row.setEndDate(i.endDate());
        row.setMaxTeams(i.maxTeams());
        row.setBracketType(i.bracketType());
        row.setRanked(i.ranked());
        row.setMinRatingPoints(i.minRatingPoints());
        row.setMaxRatingPoints(i.maxRatingPoints());
        row.setMinPlayersPerTeam(i.minPlayersPerTeam());
        row.setMaxPlayersPerTeam(i.maxPlayersPerTeam());
        row.setBreakDurationMinutes(i.breakDurationMinutes());
        if (row.getMatchDurationMinutes() == null) row.setMatchDurationMinutes(duration(sport));
    }

    private void unchanged(Tournament t, State state, long expected) {
        if (state == null || state.version() != expected || expected == Long.MAX_VALUE)
            throw new ConflictException("STALE_OR_UNMANAGED_TOURNAMENT");
        if (!"UPCOMING".equals(t.getStatus())
                || count("tournament_teams", t.getId()) != 0
                || count("tournament_rounds", t.getId()) != 0
                || count("matches", t.getId()) != 0)
            throw new ConflictException("TOURNAMENT_HAS_ACTIVITY_OR_LIFECYCLE_LOCK");
        if (hasWorkflowRequests(t.getId()))
            throw new ConflictException("EXISTING_NOMINATION_REQUIRES_LIFECYCLE_REVIEW");
    }

    private boolean hasWorkflowRequests(long id) {
        return workflowRequestsAvailable() && count("tournament_registration_requests", id) != 0;
    }

    private boolean workflowRequestsAvailable() {
        long tables =
                ((Number)
                                em.createNativeQuery(
                                                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tournament_registration_requests'")
                                        .getSingleResult())
                        .longValue();
        if (tables < 0 || tables > 1) throw unavailable();
        return tables == 1;
    }

    private long count(String table, long id) {
        return ((Number)
                        em.createNativeQuery(
                                        "SELECT COUNT(*) FROM "
                                                + table
                                                + " WHERE tournament_id=:id")
                                .setParameter("id", id)
                                .getSingleResult())
                .longValue();
    }

    private Tournament tournament(long id, boolean lock) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT_ID");
        var row =
                em.find(
                        Tournament.class,
                        id,
                        lock ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE);
        if (row == null) throw new ResourceNotFoundException("Tournament not found");
        if (lock) em.refresh(row, LockModeType.PESSIMISTIC_WRITE);
        return row;
    }

    private Sport lockSport(long id) {
        var sport = em.find(Sport.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (sport == null) throw new ResourceNotFoundException("Sport not found");
        em.refresh(sport, LockModeType.PESSIMISTIC_WRITE);
        duration(sport);
        return sport;
    }

    private static int duration(Sport sport) {
        if (sport.getStatus() != SportStatus.ACTIVE) throw new ConflictException("SPORT_INACTIVE");
        Integer value = sport.getDefaultMatchDurationMinutes();
        if (value == null || value <= 0 || value > 1440)
            throw new ConflictException("SPORT_DURATION_NOT_CONFIGURED");
        return value;
    }

    private void authorize(long actor, boolean lock) {
        if (actor <= 0
                || em.createNativeQuery(
                                "SELECT id FROM users WHERE id=:actor AND status='ACTIVE'"
                                        + (lock ? " FOR UPDATE" : ""))
                        .setParameter("actor", actor)
                        .getResultList()
                        .isEmpty()) throw new SecurityException("ACTIVE_ACTOR_REQUIRED");
        if (em.createNativeQuery(
                        "SELECT r.id FROM roles r JOIN user_roles ur ON ur.role_id=r.id LEFT JOIN role_permissions rp ON rp.role_id=r.id LEFT JOIN permissions p ON p.id=rp.permission_id WHERE ur.user_id=:actor AND (BINARY r.name='ADMIN' OR BINARY p.code='MANAGE_TOURNAMENTS'"
                                + (lock ? "" : " OR BINARY p.code='VIEW_TOURNAMENTS'")
                                + ")"
                                + (lock ? " FOR SHARE" : ""))
                .setParameter("actor", actor)
                .getResultList()
                .isEmpty()) throw new SecurityException("MANAGE_TOURNAMENTS_REQUIRED");
    }

    void requireOperationalWrite(long actor) {
        requireV6();
        authorize(actor, true);
    }

    void requireOperationalVenue(long actor, Tournament tournament) {
        locations.requireVenueScope(actor, tournament);
    }

    private void requireV6() {
        try {
            schema.verify();
        } catch (IllegalStateException | DataAccessException rejected) {
            throw unavailable();
        }
    }

    private State state(long id, boolean lock) {
        try {
            var rows =
                    jdbc.queryForList(
                            "SELECT version,four_team_mode,twelve_team_mode,has_final,has_third_place,tie_breaker,cancellation_reason FROM tournament_management_state WHERE tournament_id=?"
                                    + (lock ? " FOR UPDATE" : ""),
                            id);
            if (rows.isEmpty()) return null;
            return state(rows.getFirst());
        } catch (BadSqlGrammarException absent) {
            if (lock) throw unavailable();
            return null;
        }
    }

    private static State state(Map<String, Object> row) {
        return new State(
                ((Number) row.get("version")).longValue(),
                new Options(
                        FourTeams.valueOf((String) row.get("four_team_mode")),
                        TwelveTeams.valueOf((String) row.get("twelve_team_mode")),
                        bool(row.get("has_final")),
                        bool(row.get("has_third_place")),
                        TieBreaker.valueOf((String) row.get("tie_breaker"))),
                (String) row.get("cancellation_reason"));
    }

    private record ReadFacts(State state, long registered, long approved, long matches, boolean editable) {}

    private Map<Long, ReadFacts> pageFacts(List<Tournament> tournaments) {
        if (tournaments.isEmpty()) return Map.of();
        var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc);
        var ids = Map.of("ids", tournaments.stream().map(Tournament::getId).toList());
        Map<Long, State> states = new HashMap<>();
        try {
            for (var row : named.queryForList("""
                    SELECT tournament_id,version,four_team_mode,twelve_team_mode,has_final,
                           has_third_place,tie_breaker,cancellation_reason
                    FROM tournament_management_state WHERE tournament_id IN (:ids)
                    """, ids)) {
                states.put(((Number) row.get("tournament_id")).longValue(), state(row));
            }
        } catch (BadSqlGrammarException absent) {
            // Older lineages can be read without V6 management state.
            states.clear();
        }
        var totals = named.query("""
                SELECT t.id,
                       (SELECT COUNT(*) FROM tournament_teams e WHERE e.tournament_id=t.id) AS registered,
                       (SELECT COUNT(*) FROM tournament_teams e WHERE e.tournament_id=t.id
                           AND e.registration_status='APPROVED') AS approved,
                       (SELECT COUNT(*) FROM matches m WHERE m.tournament_id=t.id) AS matches,
                       EXISTS(SELECT 1 FROM tournament_rounds r WHERE r.tournament_id=t.id) AS has_round
                FROM tournaments t WHERE t.id IN (:ids)
                """, ids, (rs, index) -> new long[] {rs.getLong("id"), rs.getLong("registered"),
                        rs.getLong("approved"), rs.getLong("matches"), rs.getLong("has_round")});
        var byId = new HashMap<Long, ReadFacts>();
        var statusById = new HashMap<Long, String>();
        tournaments.forEach(t -> statusById.put(t.getId(), t.getStatus()));
        for (var row : totals) {
            long id = row[0];
            var state = states.get(id);
            boolean editable = state != null && "UPCOMING".equals(statusById.get(id))
                    && row[1] == 0 && row[3] == 0 && row[4] == 0;
            byId.put(id, new ReadFacts(state, row[1], row[2], row[3], editable));
        }
        var candidates = byId.entrySet().stream().filter(e -> e.getValue().editable())
                .map(Map.Entry::getKey).toList();
        if (!candidates.isEmpty() && workflowRequestsAvailable()) {
            for (var id : named.queryForList("""
                    SELECT DISTINCT tournament_id FROM tournament_registration_requests
                    WHERE tournament_id IN (:ids)
                    """, Map.of("ids", candidates), Long.class)) {
                var row = byId.get(id);
                byId.put(id, new ReadFacts(row.state(), row.registered(), row.approved(), row.matches(), false));
            }
        }
        return byId;
    }

    private static boolean bool(Object v) {
        return Boolean.TRUE.equals(v) || v instanceof Number n && n.intValue() == 1;
    }

    private View view(Tournament t) {
        var s = state(t.getId(), false);
        long registered = count("tournament_teams", t.getId()),
                matches = count("matches", t.getId());
        long approved =
                ((Number)
                                em.createNativeQuery(
                                                "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id=:id AND registration_status='APPROVED'")
                                        .setParameter("id", t.getId())
                                        .getSingleResult())
                        .longValue();
        boolean editable =
                s != null
                        && "UPCOMING".equals(t.getStatus())
                        && registered == 0
                        && matches == 0
                        && count("tournament_rounds", t.getId()) == 0;

        if (editable) editable = !hasWorkflowRequests(t.getId());
        return view(t, locations.describe(t), new ReadFacts(s, registered, approved, matches, editable));
    }

    private View view(Tournament t, TournamentLocationService.Location location, ReadFacts facts) {
        var s = facts.state();
        return new View(
                t.getId(),
                t.getName(),
                t.getDescription(),
                t.getSport().getId(),
                t.getSport().getName(),
                t.getStatus(),
                t.getRegistrationStart(),
                t.getRegistrationEnd(),
                t.getStartDate(),
                t.getEndDate(),
                t.getMaxTeams(),
                t.getBracketType(),
                s == null ? null : s.options(),
                Boolean.TRUE.equals(t.getRanked()),
                t.getMinPlayersPerTeam(),
                t.getMaxPlayersPerTeam(),
                t.getMatchDurationMinutes(),
                t.getBreakDurationMinutes(),
                s == null ? null : s.version(),
                s == null ? null : s.reason(),
                facts.registered(),
                facts.approved(),
                facts.matches(),
                facts.editable(),
                location,
                t.getMinRatingPoints(),
                t.getMaxRatingPoints());
    }

    private View receipt(String command, String fingerprint) {
        var rows =
                jdbc.queryForList(
                        "SELECT fingerprint,receipt_json FROM tournament_management_commands WHERE command_id=?",
                        command);
        if (rows.isEmpty()) return null;
        if (!fingerprint.equals(rows.getFirst().get("fingerprint")))
            throw new ConflictException("COMMAND_ID_PAYLOAD_CONFLICT");
        try {
            return json.readValue(String.valueOf(rows.getFirst().get("receipt_json")), View.class);
        } catch (Exception corrupt) {
            throw new ConflictException("INVALID_PERSISTED_RECEIPT");
        }
    }

    private void record(
            String command,
            String fingerprint,
            String operation,
            long actor,
            long previous,
            View result,
            String reason) {
        try {
            jdbc.update(
                    "INSERT INTO tournament_management_commands(command_id,tournament_id,actor_user_id,operation,fingerprint,expected_version,resulting_version,reason,occurred_at,receipt_json) VALUES (?,?,?,?,?,?,?,?,?,?)",
                    command,
                    result.id(),
                    actor,
                    operation,
                    fingerprint,
                    previous,
                    result.version(),
                    reason,
                    java.sql.Timestamp.from(
                            Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS)),
                    json.writeValueAsString(result));
        } catch (com.fasterxml.jackson.core.JsonProcessingException bad) {
            throw new IllegalStateException("RECEIPT_ENCODING_FAILED");
        }
    }

    private String hash(String operation, long id, long actor, Object request) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            json.writeValueAsString(
                                                            List.of(
                                                                    "TOURNAMENT_MANAGEMENT_V1",
                                                                    operation,
                                                                    id,
                                                                    actor,
                                                                    request))
                                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("COMMAND_ENCODING_FAILED");
        }
    }

    private static void command(String value) {
        try {
            if (value == null || !UUID.fromString(value).toString().equals(value))
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("CANONICAL_COMMAND_UUID_REQUIRED");
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "TOURNAMENT_V6_NOT_DEPLOYED");
    }

    static boolean supports(long count) {
        return (count >= 3 && count <= 12) || count == 16 || count == 24 || count == 32;
    }
}
