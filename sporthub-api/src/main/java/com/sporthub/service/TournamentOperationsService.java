package com.sporthub.service;

import com.sporthub.config.CloudRuntime;
import com.sporthub.config.TournamentOperationsMigration;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import com.sporthubrank.persistence.RankSeasonEntity;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;

@Service
public class TournamentOperationsService {
    @PersistenceContext private EntityManager em;
    private final JdbcTemplate jdbc;
    private final TournamentManagementService management;
    private final Environment environment;

    public TournamentOperationsService(
            JdbcTemplate jdbc, TournamentManagementService management, Environment environment) {
        this.jdbc = jdbc;
        this.management = management;
        this.environment = environment;
    }

    public record Command(
            String commandId, long expectedRevision, LocalDate endDate, String reason) {
        public Command {
            if (commandId == null
                    || !UUID.fromString(commandId).toString().equals(commandId)
                    || expectedRevision < 0
                    || expectedRevision == Long.MAX_VALUE
                    || reason == null
                    || reason.isBlank()
                    || reason.length() > 500)
                throw new IllegalArgumentException("INVALID_TOURNAMENT_OPERATION");
            reason = reason.strip();
        }
    }

    public record Event(
            String commandId,
            long revision,
            String operation,
            long actorId,
            String actorName,
            String reason,
            LocalDate previousEndDate,
            LocalDate endDate,
            LocalDateTime occurredAt) {}

    public record SeasonWindow(
            String name,
            String status,
            Instant startAt,
            Instant endAt,
            LocalDate latestTournamentEndDate,
            boolean expired) {}

    public record Overview(
            long revision,
            String status,
            LocalDate endDate,
            long pendingMatches,
            long liveMatches,
            long completedMatches,
            List<Event> history,
            SeasonWindow season) {}

    void verifyInstalled() {
        TournamentOperationsMigration.verify(jdbc, CloudRuntime.active(environment));
    }

    @Transactional(readOnly = true)
    public Overview overview(long actor, long id) {
        management.detail(actor, id);
        verifyInstalled();
        return overview(id);
    }

    private Overview overview(long id) {
        var t = required(id, false);
        var events =
                jdbc.query(
                        "SELECT e.*,u.username FROM tournament_operation_events e JOIN users u ON u.id=e.actor_user_id WHERE tournament_id=? ORDER BY revision DESC",
                        (r, n) ->
                                new Event(
                                        r.getString("command_id"),
                                        r.getLong("revision"),
                                        r.getString("operation"),
                                        r.getLong("actor_user_id"),
                                        r.getString("username"),
                                        r.getString("reason"),
                                        r.getDate("previous_end_date").toLocalDate(),
                                        r.getDate("resulting_end_date").toLocalDate(),
                                        r.getTimestamp("occurred_at").toLocalDateTime()),
                        id);
        var counts =
                jdbc.queryForMap(
                        "SELECT COUNT(CASE WHEN status IN ('CREATED','SCHEDULED') THEN 1 END) pending,COUNT(CASE WHEN status='IN_PROGRESS' THEN 1 END) live,COUNT(CASE WHEN status='COMPLETED' THEN 1 END) completed FROM matches WHERE tournament_id=?",
                        id);
        return new Overview(
                events.isEmpty() ? 0 : events.getFirst().revision(),
                t.getStatus(),
                t.getEndDate(),
                ((Number) counts.get("pending")).longValue(),
                ((Number) counts.get("live")).longValue(),
                ((Number) counts.get("completed")).longValue(),
                events,
                seasonWindow(id));
    }

    private SeasonWindow seasonWindow(long id) {
        var rows =
                jdbc.query(
                        "SELECT s.name,s.status,s.start_at,s.end_at FROM tournament_season_bindings b JOIN rank_seasons s ON s.id=b.season_id AND s.sport_id=b.sport_id WHERE b.tournament_id=?",
                        (r, n) -> {
                            Instant
                                    start =
                                            r.getObject("start_at", LocalDateTime.class)
                                                    .toInstant(ZoneOffset.UTC),
                                    end =
                                            r.getObject("end_at", LocalDateTime.class)
                                                    .toInstant(ZoneOffset.UTC);

                            return new SeasonWindow(
                                    r.getString("name"),
                                    r.getString("status"),
                                    start,
                                    end,
                                    end.minusNanos(1).atOffset(ZoneOffset.UTC).toLocalDate(),
                                    !Instant.now().isBefore(end));
                        },
                        id);
        require(rows.size() <= 1, "IMMUTABLE_SEASON_BINDING");
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Overview execute(long actor, long id, String operation, Command command) {
        if (!Set.of("EXTEND", "STOP").contains(operation)
                || command == null
                || operation.equals("EXTEND") != (command.endDate() != null))
            throw new IllegalArgumentException("INVALID_TOURNAMENT_OPERATION");
        long sport = required(id, false).getSport().getId();
        var lockedSport = em.find(Sport.class, sport, LockModeType.PESSIMISTIC_WRITE);
        em.refresh(lockedSport, LockModeType.PESSIMISTIC_WRITE);
        var seasons =
                em.createQuery(
                                "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                RankSeasonEntity.class)
                        .setParameter("sport", sport)
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .getResultList();
        seasons.forEach(s -> em.refresh(s, LockModeType.PESSIMISTIC_WRITE));

        management.requireOperationalWrite(actor);
        verifyInstalled();
        if (em.createNativeQuery(
                        "SELECT id FROM users WHERE id=:actor AND status='ACTIVE' FOR UPDATE")
                .setParameter("actor", actor)
                .getResultList()
                .isEmpty()) throw new SecurityException("ACTIVE_ACTOR_REQUIRED");
        var t = required(id, true);
        if (t.getSport().getId() != sport) throw new ConflictException("TOURNAMENT_SCOPE_CHANGED");
        var before = overview(id);
        var original =
                jdbc.queryForList(
                        "SELECT * FROM tournament_operation_events WHERE command_id=?",
                        command.commandId());
        if (!original.isEmpty()) {
            var r = original.getFirst();
            if (((Number) r.get("tournament_id")).longValue() != id
                    || ((Number) r.get("actor_user_id")).longValue() != actor
                    || !operation.equals(r.get("operation"))
                    || !command.reason().equals(r.get("reason"))
                    || ((Number) r.get("revision")).longValue() != command.expectedRevision() + 1
                    || operation.equals("EXTEND")
                            && !command.endDate()
                                    .equals(
                                            ((java.sql.Date) r.get("resulting_end_date"))
                                                    .toLocalDate()))
                throw new ConflictException("COMMAND_ID_PAYLOAD_CONFLICT");
            return before;
        }
        require(before.revision() == command.expectedRevision(), "STALE_TOURNAMENT_OPERATION");
        require("ONGOING".equals(t.getStatus()), "TOURNAMENT_NOT_ONGOING");
        require(before.liveMatches() == 0, "LIVE_MATCHES_MUST_FINISH");
        LocalDate old = t.getEndDate();
        require(old != null, "TOURNAMENT_DATES_REQUIRED");
        require(
                jdbc.queryForObject(
                                "SELECT COUNT(*) FROM matches WHERE tournament_id=? AND status NOT IN ('CREATED','SCHEDULED','COMPLETED','CANCELLED')",
                                Long.class,
                                id)
                        == 0,
                "UNRESOLVED_MATCH_STATUS");
        if (operation.equals("EXTEND")) {
            management.requireOperationalVenue(actor, t);
            validateExtension(old, command.endDate(), LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")));
            var bindings =
                    jdbc.queryForList(
                            "SELECT season_id FROM tournament_season_bindings WHERE tournament_id=?",
                            id);
            require(bindings.size() == 1, "EXISTING_TOURNAMENT_BINDING_REQUIRED");
            long seasonId = ((Number) bindings.getFirst().get("season_id")).longValue();
            var season =
                    seasons.stream()
                            .filter(s -> s.getId() == seasonId)
                            .findFirst()
                            .orElseThrow(() -> new ConflictException("IMMUTABLE_SEASON_BINDING"));
            var active =
                    SeasonRegistrationPolicy.active(
                            sport, seasons.stream().map(RankSeasonEntity::snapshot).toList());
            require(active.id() == seasonId, "IMMUTABLE_SEASON_BINDING");
            SeasonRegistrationPolicy.coverage(sport, active, t.getStartDate(), command.endDate());
            require(Instant.now().isBefore(season.getEndAt()), "SEASON_WINDOW_EXPIRED");
            t.setEndDate(command.endDate());
        } else {

            t.setStatus("CANCELLED");
        }
        em.flush();
        jdbc.update(
                "INSERT INTO tournament_operation_events(command_id,tournament_id,revision,operation,actor_user_id,reason,previous_end_date,resulting_end_date,occurred_at) VALUES(?,?,?,?,?,?,?,?,?)",
                command.commandId(),
                id,
                before.revision() + 1,
                operation,
                actor,
                command.reason(),
                old,
                t.getEndDate(),
                java.sql.Timestamp.from(
                        Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS)));
        return overview(id);
    }

    static void validateExtension(LocalDate old, LocalDate next, LocalDate today) {
        require(
                old != null && next != null && next.isAfter(old) && !next.isBefore(today),
                "END_DATE_MUST_EXTEND_TO_TODAY_OR_LATER");
    }

    public static String effectiveMatchStatus(String tournament, String match) {
        return "CANCELLED".equals(tournament) && Set.of("CREATED", "SCHEDULED").contains(match)
                ? "CANCELLED"
                : match;
    }

    private Tournament required(long id, boolean lock) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT_ID");
        var t =
                em.find(
                        Tournament.class,
                        id,
                        lock ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE);
        if (t == null) throw new ResourceNotFoundException("Tournament not found");
        if (lock) em.refresh(t, LockModeType.PESSIMISTIC_WRITE);
        return t;
    }

    private static void require(boolean okay, String code) {
        if (!okay) throw new ConflictException(code);
    }
}
