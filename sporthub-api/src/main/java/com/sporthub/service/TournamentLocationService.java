package com.sporthub.service;

import com.sporthub.config.TournamentSchemaVerifier;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TournamentLocationService {
    @PersistenceContext private EntityManager em;
    private final JdbcTemplate jdbc;
    private final TournamentSchemaVerifier schema;
    private final ContractScope contracts;

    public TournamentLocationService(
            JdbcTemplate jdbc, TournamentSchemaVerifier schema, ContractScope contracts) {
        this.jdbc = jdbc;
        this.schema = schema;
        this.contracts = contracts;
    }

    public record Selection(Long venueId, Long defaultCourtId) {
        public Selection {
            if (venueId != null && venueId <= 0
                    || defaultCourtId != null && (defaultCourtId <= 0 || venueId == null))
                throw new IllegalArgumentException("INVALID_TOURNAMENT_LOCATION");
        }
    }

    public record Location(
            Long venueId,
            String venueName,
            Long defaultCourtId,
            String defaultCourtName,
            boolean defaultCourtSupported) {}

    public record Capabilities(
            boolean venueSupported,
            boolean defaultCourtSupported,
            String reason,
            boolean venueRequired) {}

    public record VenueOption(Long id, String name, String status) {}

    public record VenueOptions(
            List<VenueOption> content, int number, long totalElements, int totalPages) {}

    public Capabilities capabilities(long actor) {
        boolean supported = version() == 7;
        return new Capabilities(
                true,
                supported,
                supported ? null : "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT",
                !role(actor).equals("ADMIN"));
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public VenueOptions venues(long actor, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("INVALID_TOURNAMENT_LOCATION_PAGE");
        String role = role(actor);
        boolean admin = role.equals("ADMIN");
        Set<Long> ownerIds = admin ? Set.of() : ownerIds(role, actor, false);
        if (!admin && ownerIds.isEmpty()) return new VenueOptions(List.of(), page, 0, 0);

        String where =
                " from Venue v where v.status='ACTIVE'"
                        + (admin ? "" : " and v.owner.id in :owners");
        var count = em.createQuery("select count(v)" + where, Long.class);
        var venues = em.createQuery("select v" + where + " order by v.name, v.id", Venue.class);
        if (!admin) {
            count.setParameter("owners", ownerIds);
            venues.setParameter("owners", ownerIds);
        }
        var rows = venues.setFirstResult(page * size).setMaxResults(size).getResultList();
        long total = count.getSingleResult();
        return new VenueOptions(
                rows.stream()
                        .map(v -> new VenueOption(v.getId(), v.getName(), v.getStatus()))
                        .toList(),
                page,
                total,
                Math.toIntExact((total + size - 1) / size));
    }

    public void requireVenueScope(long actor, Tournament existing, Venue selected) {
        String role = role(actor);
        if (role.equals("ADMIN")) return;
        if (selected == null) throw new IllegalArgumentException("TOURNAMENT_VENUE_REQUIRED");
        Set<Long> allowedOwners = ownerIds(role, actor, true);
        requireAllowedVenue(selected, allowedOwners);
        if (!"ACTIVE".equals(selected.getStatus()))
            throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");

        if (existing == null) return;
        Venue previous = existing.getVenue();
        if (previous != null) {
            if (!previous.getId().equals(selected.getId()))
                requireAllowedVenue(previous, allowedOwners);
        } else if (existing.getCreatedBy() == null
                || !Objects.equals(existing.getCreatedBy().getId(), actor)) {
            throw new ForbiddenException("TOURNAMENT_VENUE_FORBIDDEN");
        }
    }

    public void requireVenueScope(long actor, Tournament tournament) {
        requireVenueScope(actor, tournament, tournament.getVenue());
    }

    private void requireAllowedVenue(Venue venue, Set<Long> allowedOwners) {
        em.refresh(venue, LockModeType.PESSIMISTIC_READ);
        if (!allowedOwners.contains(venue.getOwner().getId())) {
            throw new ForbiddenException("TOURNAMENT_VENUE_FORBIDDEN");
        }
    }

    private Set<Long> ownerIds(String role, long actor, boolean lock) {
        return role.equals("OWNER")
                ? Set.of(actor)
                : Set.copyOf(contracts.activeEmployers(actor, lock));
    }

    private String role(long actor) {
        var roles =
                jdbc.queryForList(
                        """
                SELECT r.name FROM roles r JOIN user_roles ur ON ur.role_id=r.id
                JOIN users u ON u.id=ur.user_id AND u.status='ACTIVE'
                WHERE ur.user_id=?
                """,
                        String.class,
                        actor);
        for (String role : List.of("ADMIN", "OWNER", "STAFF")) {
            if (roles.contains(role)) return role;
        }
        throw new ForbiddenException("TOURNAMENT_VENUE_FORBIDDEN");
    }

    private int version() {
        try {
            return schema.version();
        } catch (IllegalStateException | org.springframework.dao.DataAccessException invalid) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "TOURNAMENT_SCHEMA_NOT_READY");
        }
    }

    public Venue validateAndLock(long sportId, Selection selection) {
        if (selection.venueId() == null) return null;
        var venue = em.find(Venue.class, selection.venueId(), LockModeType.PESSIMISTIC_READ);
        if (venue == null) throw new ResourceNotFoundException("Venue not found");
        em.refresh(venue, LockModeType.PESSIMISTIC_READ);
        if (!"ACTIVE".equals(venue.getStatus()))
            throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
        if (selection.defaultCourtId() != null) {
            var court =
                    em.find(Court.class, selection.defaultCourtId(), LockModeType.PESSIMISTIC_READ);
            if (court == null) throw new ResourceNotFoundException("Court not found");
            em.refresh(court, LockModeType.PESSIMISTIC_READ);
            if (!"AVAILABLE".equals(court.getStatus())
                    || court.getVenue() == null
                    || !venue.getId().equals(court.getVenue().getId())
                    || court.getSport() == null
                    || court.getSport().getId() != sportId)
                throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
            if (version() != 7)
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");
        }
        return venue;
    }

    private void owningTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("Owning writable Tournament transaction required");
    }

    public void beforeVenueChange(Tournament tournament) {
        owningTransaction();
        if (version() == 7)
            jdbc.update(
                    "DELETE FROM tournament_default_courts WHERE tournament_id=?",
                    tournament.getId());
    }

    public void afterFlush(Tournament tournament, Selection selection) {
        owningTransaction();
        if (selection.defaultCourtId() == null) return;
        if (version() != 7)
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");
        if (tournament.getVenue() == null
                || !selection.venueId().equals(tournament.getVenue().getId()))
            throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
        if (jdbc.update(
                        "INSERT INTO tournament_default_courts(tournament_id,venue_id,sport_id,court_id) VALUES (?,?,?,?)",
                        tournament.getId(),
                        selection.venueId(),
                        tournament.getSport().getId(),
                        selection.defaultCourtId())
                != 1) throw new IllegalStateException("Default Court persistence failed");
    }

    public Location describe(Tournament tournament) {
        boolean supported = version() == 7;
        if (!supported) return location(tournament, null, false);
        var rows = jdbc.queryForList("""
                SELECT d.court_id,c.name,d.venue_id,d.sport_id FROM tournament_default_courts d
                LEFT JOIN courts c ON c.id=d.court_id AND c.venue_id=d.venue_id AND c.sport_id=d.sport_id
                WHERE d.tournament_id=?
                """, tournament.getId());
        if (rows.size() > 1) throw new ConflictException("INVALID_PERSISTED_LOCATION");
        return location(tournament, rows.isEmpty() ? null : rows.getFirst(), true);
    }

    Map<Long, Location> describeAll(List<Tournament> tournaments) {
        if (tournaments.isEmpty()) return Map.of();
        boolean supported = version() == 7;
        Map<Long, Map<String, Object>> courts = new HashMap<>();
        if (supported) {
            var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc);
            for (var court : named.queryForList("""
                    SELECT d.tournament_id,d.court_id,c.name,d.venue_id,d.sport_id
                    FROM tournament_default_courts d
                    LEFT JOIN courts c ON c.id=d.court_id AND c.venue_id=d.venue_id AND c.sport_id=d.sport_id
                    WHERE d.tournament_id IN (:ids)
                    """, Map.of("ids", tournaments.stream().map(Tournament::getId).toList()))) {
                if (courts.put(((Number) court.get("tournament_id")).longValue(), court) != null)
                    throw new ConflictException("INVALID_PERSISTED_LOCATION");
            }
        }
        Map<Long, Location> result = new HashMap<>();
        for (var tournament : tournaments)
            result.put(tournament.getId(), location(tournament, courts.get(tournament.getId()), supported));
        return result;
    }

    private Location location(Tournament tournament, Map<String, Object> court, boolean supported) {
        var venue = tournament.getVenue();
        if (court != null && (court.get("name") == null
                || venue == null
                || ((Number) court.get("venue_id")).longValue() != venue.getId()
                || ((Number) court.get("sport_id")).longValue() != tournament.getSport().getId()))
            throw new ConflictException("INVALID_PERSISTED_LOCATION");
        return new Location(
                venue == null ? null : venue.getId(),
                venue == null ? null : venue.getName(),
                court == null ? null : ((Number) court.get("court_id")).longValue(),
                court == null ? null : (String) court.get("name"),
                supported);
    }
}
