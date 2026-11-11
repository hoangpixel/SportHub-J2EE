package com.sporthub.repository;

import com.sporthub.dto.projection.MatchHistoryProjection;
import com.sporthub.entity.MatchParticipant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MatchParticipantRepository extends JpaRepository<MatchParticipant, Long> {

    boolean existsByMatchIdAndUser_Id(Long matchId, Long userId);
    java.util.List<MatchParticipant> findByMatch_RankSeason_IdOrderByIdAsc(Long seasonId);
    boolean existsByMatch_RankSeason_IdAndUser_Id(Long seasonId,Long userId);
    long countByMatch_RankSeason_Id(Long seasonId);

    Page<MatchParticipant> findByUser_IdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @Query(
        value = """
            SELECT
                mp.match_id AS matchId,
                s.name AS sportName,
                t.name AS tournamentName,
                tr.name AS roundName,

                CASE
                    WHEN COALESCE(receipt.team1_tournament_team_id,m.tournament_team1_id) = mp.tournament_team_id THEN team2.name
                    ELSE team1.name
                END AS opponentName,

                CASE
                    WHEN COALESCE(receipt.team1_tournament_team_id,m.tournament_team1_id) = mp.tournament_team_id
                        THEN CONCAT(COALESCE(receipt.team1_score,m.team1_score,0), ' - ', COALESCE(receipt.team2_score,m.team2_score,0))
                    ELSE CONCAT(COALESCE(receipt.team2_score,m.team2_score,0), ' - ', COALESCE(receipt.team1_score,m.team1_score,0))
                END AS score,

                mp.result AS result,
                mp.rating_before AS ratingBefore,
                mp.rating_change AS ratingChange,
                mp.rating_after AS ratingAfter,
                mp.rank_tier_before AS rankTierBefore,
                mp.rank_tier_after AS rankTierAfter,

                COALESCE(m.actual_end_at, m.scheduled_end_at, mp.created_at) AS playedAt

            FROM match_participants mp
            JOIN matches m ON m.id = mp.match_id
            JOIN tournaments t ON t.id = m.tournament_id
            JOIN sports s ON s.id = COALESCE(m.start_sport_id,t.sport_id)
            LEFT JOIN rank_season_match_results receipt ON receipt.match_id=m.id

            LEFT JOIN tournament_rounds tr ON tr.id = m.round_id

            LEFT JOIN tournament_teams tt1 ON tt1.id = COALESCE(receipt.team1_tournament_team_id,m.tournament_team1_id)
            LEFT JOIN teams team1 ON team1.id = tt1.team_id

            LEFT JOIN tournament_teams tt2 ON tt2.id = COALESCE(receipt.team2_tournament_team_id,m.tournament_team2_id)
            LEFT JOIN teams team2 ON team2.id = tt2.team_id

            WHERE mp.user_id = :userId
              AND (:sportId IS NULL OR COALESCE(m.start_sport_id,t.sport_id) = :sportId)
              AND (:result IS NULL OR mp.result = :result)
            ORDER BY mp.created_at DESC, mp.id DESC
            """,
        countQuery = """
            SELECT COUNT(*)
            FROM match_participants mp
            JOIN matches m ON m.id = mp.match_id
            JOIN tournaments t ON t.id = m.tournament_id
            WHERE mp.user_id = :userId
              AND (:sportId IS NULL OR COALESCE(m.start_sport_id,t.sport_id) = :sportId)
              AND (:result IS NULL OR mp.result = :result)
            """,
        nativeQuery = true
    )
    Page<MatchHistoryProjection> findMatchHistoryByUserId(@Param("userId") Long userId,
        @Param("sportId") Long sportId, @Param("result") String result, Pageable pageable);
}
