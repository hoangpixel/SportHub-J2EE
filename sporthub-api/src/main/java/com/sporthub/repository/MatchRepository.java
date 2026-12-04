package com.sporthub.repository;

import com.sporthub.entity.Match;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface MatchRepository extends JpaRepository<Match, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id = :id")
    Optional<Match> findLockedById(@Param("id") Long id);

    @Query("select m.tournament.id from Match m where m.id = :id")
    Optional<Long> findTournamentId(@Param("id") Long id);

    @Query("select m.tournament.sport.id from Match m where m.id = :id")
    Optional<Long> findSportId(@Param("id") Long id);

    @Query(
            """
        select m from Match m
        left join m.court scopedCourt left join m.tournament.venue scopedVenue
        left join m.team1TournamentTeam e1 left join e1.team t1
        left join m.team2TournamentTeam e2 left join e2.team t2
        where (:tournamentId is null or m.tournament.id=:tournamentId)
          and (:status is null or (case when m.tournament.status='CANCELLED' and m.status in ('CREATED','SCHEDULED') then 'CANCELLED' else m.status end)=:status)
          and (:dayStart is null or m.scheduledStartAt>=:dayStart)
          and (:dayEnd is null or m.scheduledStartAt<:dayEnd)
          and (:keyword is null or lower(t1.name) like :keyword escape '!'
               or lower(t2.name) like :keyword escape '!')
        order by case when m.tournament.status='CANCELLED' and m.status in ('CREATED','SCHEDULED') then 4 else case m.status when 'IN_PROGRESS' then 0 when 'SCHEDULED' then 1
                    when 'CREATED' then 2 when 'COMPLETED' then 3 when 'CANCELLED' then 4 else 5 end end,
                 case when m.status='SCHEDULED' then
                    case when m.scheduledStartAt>=:todayStart and m.scheduledStartAt<:todayEnd then 0
                         when m.scheduledStartAt>=:todayEnd then 1 else 2 end
                    else 0 end,
                 case when m.scheduledStartAt is null then 1 else 0 end,
                 m.scheduledStartAt asc,m.id asc
        """)
    Page<Match> searchManagement(
            @Param("tournamentId") Long tournamentId,
            @Param("status") String status,
            @Param("dayStart") java.time.LocalDateTime dayStart,
            @Param("dayEnd") java.time.LocalDateTime dayEnd,
            @Param("keyword") String keyword,
            @Param("todayStart") java.time.LocalDateTime todayStart,
            @Param("todayEnd") java.time.LocalDateTime todayEnd,
            Pageable pageable);

    @Query(
            """
        select m from Match m
        left join m.court scopedCourt left join m.tournament.venue scopedVenue
        left join m.team1TournamentTeam e1 left join e1.team t1
        left join m.team2TournamentTeam e2 left join e2.team t2
        where coalesce(scopedCourt.venue.id,scopedVenue.id) in :venues
          and (:tournamentId is null or m.tournament.id=:tournamentId)
          and (:status is null or (case when m.tournament.status='CANCELLED' and m.status in ('CREATED','SCHEDULED') then 'CANCELLED' else m.status end)=:status)
          and (:dayStart is null or m.scheduledStartAt>=:dayStart)
          and (:dayEnd is null or m.scheduledStartAt<:dayEnd)
          and (:keyword is null or lower(t1.name) like :keyword escape '!'
               or lower(t2.name) like :keyword escape '!')
        order by case when m.tournament.status='CANCELLED' and m.status in ('CREATED','SCHEDULED') then 4 else case m.status when 'IN_PROGRESS' then 0 when 'SCHEDULED' then 1
                    when 'CREATED' then 2 when 'COMPLETED' then 3 when 'CANCELLED' then 4 else 5 end end,
                 case when m.status='SCHEDULED' then
                    case when m.scheduledStartAt>=:todayStart and m.scheduledStartAt<:todayEnd then 0
                         when m.scheduledStartAt>=:todayEnd then 1 else 2 end
                    else 0 end,
                 case when m.scheduledStartAt is null then 1 else 0 end,
                 m.scheduledStartAt asc,m.id asc
        """)
    Page<Match> searchManagementScoped(
            @Param("venues") java.util.List<Long> venues,
            @Param("tournamentId") Long tournamentId,
            @Param("status") String status,
            @Param("dayStart") java.time.LocalDateTime dayStart,
            @Param("dayEnd") java.time.LocalDateTime dayEnd,
            @Param("keyword") String keyword,
            @Param("todayStart") java.time.LocalDateTime todayStart,
            @Param("todayEnd") java.time.LocalDateTime todayEnd,
            Pageable pageable);

    @Query(
            "select distinct m.tournament.id,m.tournament.name from Match m order by m.tournament.name,m.tournament.id")
    java.util.List<Object[]> tournamentOptions();

    @Query(
            "select distinct m.tournament.id,m.tournament.name from Match m left join m.court scopedCourt left join m.tournament.venue scopedVenue where coalesce(scopedCourt.venue.id,scopedVenue.id) in :venues order by m.tournament.name,m.tournament.id")
    java.util.List<Object[]> tournamentOptionsScoped(@Param("venues") java.util.List<Long> venues);

    Page<Match> findByTournament_Id(Long tournamentId, Pageable pageable);
}
