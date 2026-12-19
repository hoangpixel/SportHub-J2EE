package com.sporthubrank.persistence;

import com.sporthub.domain.tournament.SeasonRegistrationPolicy;
import com.sporthub.entity.*;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.require;

public final class TournamentSeasonBinding {
    private final EntityManager em;

    public TournamentSeasonBinding(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    public Locked lock(Sport sport) {
        require(
                TransactionSynchronizationManager.isActualTransactionActive()
                        && em.isJoinedToTransaction()
                        && em.contains(sport)
                        && em.getLockMode(sport) == LockModeType.PESSIMISTIC_WRITE,
                "OWNING_SPORT_LOCK_REQUIRED");
        var rows =
                em.createQuery(
                                "select s from RankSeasonEntity s where s.sportId=:sport order by s.id",
                                RankSeasonEntity.class)
                        .setParameter("sport", sport.getId())
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .getResultList();
        rows.forEach(s -> em.refresh(s, LockModeType.PESSIMISTIC_WRITE));
        return new Locked(
                sport.getId(),
                List.copyOf(rows),
                TransactionSynchronizationManager.getResource(em.getEntityManagerFactory()));
    }

    public final class Locked {
        private final long sport;
        private final List<RankSeasonEntity> seasons;
        private final Object resource;
        private final Thread owner = Thread.currentThread();
        private Long selected;
        private LocalDate start, end;

        private Locked(long sport, List<RankSeasonEntity> seasons, Object resource) {
            this.sport = sport;
            this.seasons = seasons;
            this.resource = resource;
        }

        private void scope() {
            require(
                    resource != null
                            && resource
                                    == TransactionSynchronizationManager.getResource(
                                            em.getEntityManagerFactory())
                            && owner == Thread.currentThread()
                            && TransactionSynchronizationManager.isActualTransactionActive(),
                    "ENDED_BINDING_SCOPE");
        }

        public void validate(LocalDate start, LocalDate end, Long existing) {
            scope();
            var active =
                    SeasonRegistrationPolicy.active(
                            sport, seasons.stream().map(RankSeasonEntity::snapshot).toList());
            SeasonRegistrationPolicy.coverage(sport, active, start, end);
            if (existing != null) {
                var rows =
                        em.createNativeQuery(
                                        "SELECT season_id,sport_id FROM tournament_season_bindings WHERE tournament_id=:id FOR UPDATE")
                                .setParameter("id", existing)
                                .getResultList();
                require(rows.size() == 1, "EXISTING_TOURNAMENT_BINDING_REQUIRED");
                var row = (Object[]) rows.getFirst();
                require(
                        ((Number) row[0]).longValue() == active.id()
                                && ((Number) row[1]).longValue() == sport,
                        "IMMUTABLE_SEASON_BINDING");
                requireNoRequests(existing);
            }
            this.selected = active.id();
            this.start = start;
            this.end = end;
        }

        public void requireNoRequests(long tournament) {
            scope();
            Number count =
                    (Number)
                            em.createNativeQuery(
                                            "SELECT COUNT(*) FROM tournament_registration_requests WHERE tournament_id=:id")
                                    .setParameter("id", tournament)
                                    .getSingleResult();
            require(count.longValue() == 0, "EXISTING_NOMINATION_REQUIRES_LIFECYCLE_REVIEW");
        }

        public void bind(Tournament tournament, long actor, Instant now) {
            scope();
            require(
                    selected != null
                            && tournament.getId() != null
                            && em.contains(tournament)
                            && tournament.getSport().getId() == sport
                            && tournament.getCreatedBy().getId() == actor
                            && Objects.equals(start, tournament.getStartDate())
                            && Objects.equals(end, tournament.getEndDate()),
                    "BINDING_SCOPE_CHANGED");
            em.createNativeQuery(
                            "INSERT INTO tournament_season_bindings(tournament_id,season_id,sport_id,created_by,bound_at,close_version) VALUES(:id,:season,:sport,:actor,:now,1)")
                    .setParameter("id", tournament.getId())
                    .setParameter("season", selected)
                    .setParameter("sport", sport)
                    .setParameter("actor", actor)
                    .setParameter(
                            "now",
                            Timestamp.from(now.truncatedTo(java.time.temporal.ChronoUnit.MICROS)))
                    .executeUpdate();
        }
    }
}
