package com.sporthub.service;

import com.sporthub.entity.Tournament;
import com.sporthub.exception.ResourceNotFoundException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TournamentDiscoveryService {
    public record CompetitionFormat(
            com.sporthub.domain.tournament.TournamentPlanner.Options options,
            com.sporthub.domain.tournament.TournamentFormatSummary atCapacity,
            com.sporthub.domain.tournament.TournamentFormatSummary withApprovedTeams) {}

    @PersistenceContext private EntityManager em;
    @org.springframework.beans.factory.annotation.Autowired private TournamentImageService images;

    public record View(
            String id,
            String name,
            String sportId,
            String sportName,
            String status,
            boolean ranked,
            LocalDate registrationStart,
            LocalDate registrationEnd,
            LocalDate startDate,
            LocalDate endDate,
            Integer maxTeams,
            long registeredTeams,
            String venueName,
            boolean registrationAvailable,
            String description,
            String format,
            java.math.BigDecimal entryFee,
            int minPlayersPerTeam,
            int maxPlayersPerTeam,
            CompetitionFormat competitionFormat,
            Integer minRatingPoints,
            Integer maxRatingPoints,
            String bannerUrl,
            String venueImageUrl,
            String imageUrl) {
        public View(
                String id,
                String name,
                String sportId,
                String sportName,
                String status,
                boolean ranked,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                Integer maxTeams,
                long registeredTeams,
                String venueName,
                boolean registrationAvailable,
                String description,
                String format,
                java.math.BigDecimal entryFee,
                int minPlayersPerTeam,
                int maxPlayersPerTeam,
                CompetitionFormat competitionFormat,
                Integer minRatingPoints,
                Integer maxRatingPoints) {
            this(
                    id,
                    name,
                    sportId,
                    sportName,
                    status,
                    ranked,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    registeredTeams,
                    venueName,
                    registrationAvailable,
                    description,
                    format,
                    entryFee,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    competitionFormat,
                    minRatingPoints,
                    maxRatingPoints,
                    null,
                    null,
                    null);
        }

        public View(
                String id,
                String name,
                String sportId,
                String sportName,
                String status,
                boolean ranked,
                LocalDate registrationStart,
                LocalDate registrationEnd,
                LocalDate startDate,
                LocalDate endDate,
                Integer maxTeams,
                long registeredTeams,
                String venueName,
                boolean registrationAvailable,
                String description,
                String format,
                java.math.BigDecimal entryFee,
                int minPlayersPerTeam,
                int maxPlayersPerTeam,
                CompetitionFormat competitionFormat) {
            this(
                    id,
                    name,
                    sportId,
                    sportName,
                    status,
                    ranked,
                    registrationStart,
                    registrationEnd,
                    startDate,
                    endDate,
                    maxTeams,
                    registeredTeams,
                    venueName,
                    registrationAvailable,
                    description,
                    format,
                    entryFee,
                    minPlayersPerTeam,
                    maxPlayersPerTeam,
                    competitionFormat,
                    null,
                    null);
        }
    }

    public record Listing(List<View> content, int number, long totalElements, int totalPages) {
        public Listing {
            content = List.copyOf(content);
        }
    }

    public Listing list(long actor, String keyword, int page, int size) {
        return list(actor, keyword, null, null, page, size);
    }

    public Listing list(
            long actor, String keyword, Long sportId, String status, int page, int size) {
        active(actor);
        if (keyword == null
                || keyword.length() > 200
                || page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("INVALID_TOURNAMENT_PAGE");
        String text =
                keyword.strip()
                        .toLowerCase(Locale.ROOT)
                        .replace("!", "!!")
                        .replace("%", "!%")
                        .replace("_", "!_");
        if (sportId != null && sportId <= 0
                || status != null
                        && !Set.of("UPCOMING", "ONGOING", "COMPLETED", "CANCELLED")
                                .contains(status))
            throw new IllegalArgumentException("INVALID_TOURNAMENT_FILTER");
        String where =
                " WHERE (:keyword='' OR lower(t.name) LIKE :keyword ESCAPE '!')"
                        + (sportId == null ? "" : " AND t.sport.id=:sport")
                        + (status == null ? "" : " AND t.status=:status");
        String filter = text.isEmpty() ? "" : "%" + text + "%";
        var countQuery =
                em.createQuery("SELECT COUNT(t) FROM Tournament t" + where, Long.class)
                        .setParameter("keyword", filter);
        var rowQuery =
                em.createQuery(
                                "SELECT t FROM Tournament t JOIN FETCH t.sport LEFT JOIN FETCH t.venue"
                                        + where
                                        + " ORDER BY t.id DESC",
                                Tournament.class)
                        .setParameter("keyword", filter);
        if (sportId != null) {
            countQuery.setParameter("sport", sportId);
            rowQuery.setParameter("sport", sportId);
        }
        if (status != null) {
            countQuery.setParameter("status", status);
            rowQuery.setParameter("status", status);
        }
        long total = countQuery.getSingleResult();
        var rows = rowQuery.setFirstResult(page * size).setMaxResults(size).getResultList();

        Map<Long, Long> counts = new HashMap<>();
        if (!rows.isEmpty())
            for (Object[] r :
                    em.createQuery(
                                    "SELECT e.tournament.id,COUNT(e) FROM TournamentTeam e WHERE e.tournament.id IN :ids AND e.registrationStatus='APPROVED' GROUP BY e.tournament.id",
                                    Object[].class)
                            .setParameter("ids", rows.stream().map(Tournament::getId).toList())
                            .getResultList()) counts.put((Long) r[0], (Long) r[1]);
        long pages = total / size + (total % size == 0 ? 0 : 1);
        if (pages > Integer.MAX_VALUE) throw new IllegalStateException("TOURNAMENT_PAGE_LIMIT");
        var banners =
                images == null
                        ? Map.<Long, String>of()
                        : images.banners(rows.stream().map(Tournament::getId).toList());
        return new Listing(
                rows.stream()
                        .map(
                                t ->
                                        view(
                                                t,
                                                counts.getOrDefault(t.getId(), 0L),
                                                null,
                                                banners.get(t.getId())))
                        .toList(),
                page,
                total,
                (int) pages);
    }

    public View detail(long actor, long id) {
        active(actor);
        if (id <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT_ID");
        var rows =
                em.createQuery(
                                "SELECT t FROM Tournament t JOIN FETCH t.sport LEFT JOIN FETCH t.venue WHERE t.id=:id",
                                Tournament.class)
                        .setParameter("id", id)
                        .getResultList();
        if (rows.isEmpty()) throw new ResourceNotFoundException("Tournament not found");
        long count =
                em.createQuery(
                                "SELECT COUNT(e) FROM TournamentTeam e WHERE e.tournament.id=:id AND e.registrationStatus='APPROVED'",
                                Long.class)
                        .setParameter("id", id)
                        .getSingleResult();
        var t = rows.getFirst();
        return view(
                t,
                count,
                competitionFormat(t, count),
                images == null ? null : images.banners(List.of(id)).get(id));
    }

    private void active(long actor) {
        if (actor <= 0) throw new SecurityException("ACTIVE_ACTOR_REQUIRED");
        var user = em.find(com.sporthub.entity.User.class, actor);
        if (user == null || user.getStatus() != com.sporthub.enums.UserStatus.ACTIVE)
            throw new SecurityException("ACTIVE_ACTOR_REQUIRED");
    }

    private View view(Tournament t, long count) {
        return view(t, count, null);
    }

    private View view(Tournament t, long count, CompetitionFormat competitionFormat) {
        return view(t, count, competitionFormat, null);
    }

    private View view(
            Tournament t, long count, CompetitionFormat competitionFormat, String banner) {
        String venueImage = t.getVenue() == null ? null : t.getVenue().getImageUrl();
        return new View(
                t.getId().toString(),
                t.getName(),
                t.getSport().getId().toString(),
                t.getSport().getName(),
                t.getStatus(),
                Boolean.TRUE.equals(t.getRanked()),
                t.getRegistrationStart(),
                t.getRegistrationEnd(),
                t.getStartDate(),
                t.getEndDate(),
                t.getMaxTeams(),
                count,
                t.getVenue() == null ? null : t.getVenue().getName(),
                false,
                t.getDescription(),
                t.getBracketType(),
                t.getEntryFee(),
                t.getMinPlayersPerTeam() == null ? 1 : t.getMinPlayersPerTeam(),
                t.getMaxPlayersPerTeam() == null ? 100 : t.getMaxPlayersPerTeam(),
                competitionFormat,
                t.getMinRatingPoints(),
                t.getMaxRatingPoints(),
                banner,
                venueImage,
                banner != null ? banner : venueImage);
    }

    private CompetitionFormat competitionFormat(Tournament t, long approved) {

        var rows =
                em.createNativeQuery(
                                "SELECT four_team_mode,twelve_team_mode,has_final,has_third_place,tie_breaker FROM tournament_management_state WHERE tournament_id=:id")
                        .setParameter("id", t.getId())
                        .getResultList();
        if (rows.isEmpty()) return null;
        if (rows.size() != 1
                || !com.sporthub.domain.tournament.TournamentPlanner.supports(
                        t.getMaxTeams() == null ? 0 : t.getMaxTeams())
                || approved < 0
                || approved > t.getMaxTeams())
            throw new IllegalStateException("INVALID_COMPETITION_CONFIGURATION");
        Object[] r = (Object[]) rows.getFirst();
        var options =
                new com.sporthub.domain.tournament.TournamentPlanner.Options(
                        com.sporthub.domain.tournament.TournamentPlanner.FourTeams.valueOf(
                                (String) r[0]),
                        com.sporthub.domain.tournament.TournamentPlanner.TwelveTeams.valueOf(
                                (String) r[1]),
                        flag(r[2]),
                        flag(r[3]),
                        com.sporthub.domain.tournament.TournamentPlanner.TieBreaker.valueOf(
                                (String) r[4]));
        var capacity =
                com.sporthub.domain.tournament.TournamentFormatSummary.describe(
                        t.getMaxTeams(), options);
        var current =
                com.sporthub.domain.tournament.TournamentPlanner.supports((int) approved)
                        ? com.sporthub.domain.tournament.TournamentFormatSummary.describe(
                                (int) approved, options)
                        : null;
        return new CompetitionFormat(options, capacity, current);
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n && (n.intValue() == 0 || n.intValue() == 1))
            return n.intValue() == 1;
        throw new IllegalStateException("INVALID_COMPETITION_OPTION");
    }
}
