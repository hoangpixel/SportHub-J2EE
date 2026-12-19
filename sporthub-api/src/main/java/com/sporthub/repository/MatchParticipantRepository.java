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

    Page<MatchParticipant> findByUser_IdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    String HISTORY_ROWS =
            """

 SELECT CASE WHEN m.tournament_team1_id=mp.tournament_team_id THEN team1.name WHEN m.tournament_team2_id=mp.tournament_team_id THEN team2.name END ownTeamName,'LEGACY_PARTICIPANT' evidenceStatus,mp.user_id userId,t.sport_id sportId,mp.match_id matchId,s.name sportName,t.name tournamentName,tr.name roundName,
 CASE WHEN m.tournament_team1_id=mp.tournament_team_id THEN team2.name ELSE team1.name END opponentName,
 CASE WHEN m.tournament_team1_id=mp.tournament_team_id THEN CONCAT(m.team1_score,' - ',m.team2_score) ELSE CONCAT(m.team2_score,' - ',m.team1_score) END score,
 mp.result result,mp.rating_before ratingBefore,mp.rating_change ratingChange,mp.rating_after ratingAfter,mp.rank_tier_before rankTierBefore,mp.rank_tier_after rankTierAfter,
 DATE_FORMAT(COALESCE(m.actual_end_at,m.scheduled_end_at,mp.created_at),'%Y-%m-%dT%H:%i:%s.%f') playedAtText,m.rank_season_id seasonId,t.is_ranked ranked,
 (SELECT GROUP_CONCAT(COALESCE(NULLIF(TRIM(up.full_name),''),'Chưa cập nhật họ tên') ORDER BY p.user_id SEPARATOR ', ') FROM match_participants p JOIN users u ON u.id=p.user_id LEFT JOIN user_profiles up ON up.user_id=u.id WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team1_id) homePlayers,
 (SELECT GROUP_CONCAT(COALESCE(NULLIF(TRIM(up.full_name),''),'Chưa cập nhật họ tên') ORDER BY p.user_id SEPARATOR ', ') FROM match_participants p JOIN users u ON u.id=p.user_id LEFT JOIN user_profiles up ON up.user_id=u.id WHERE p.match_id=m.id AND p.tournament_team_id=m.tournament_team2_id) awayPlayers,
 (SELECT rs.name FROM rank_seasons rs WHERE rs.id=m.rank_season_id) seasonName,
 CONCAT(COALESCE(team1.name,'Chờ đội'),' – ',COALESCE(team2.name,'Chờ đội')) matchName
 FROM match_participants mp JOIN matches m ON m.id=mp.match_id JOIN tournaments t ON t.id=m.tournament_id JOIN sports s ON s.id=t.sport_id
 LEFT JOIN tournament_rounds tr ON tr.id=m.round_id LEFT JOIN tournament_teams tt1 ON tt1.id=m.tournament_team1_id LEFT JOIN teams team1 ON team1.id=tt1.team_id
 LEFT JOIN tournament_teams tt2 ON tt2.id=m.tournament_team2_id LEFT JOIN teams team2 ON team2.id=tt2.team_id
 UNION ALL
 SELECT CASE WHEN a.side='TEAM1' THEN team1.name ELSE team2.name END,'PERSISTED_UNRANKED_RESULT',a.user_id,t.sport_id,m.id,s.name,t.name,tr.name,
 CASE WHEN a.side='TEAM1' THEN team2.name ELSE team1.name END,
 CASE WHEN a.side='TEAM1' THEN CONCAT(m.team1_score,' - ',m.team2_score) ELSE CONCAT(m.team2_score,' - ',m.team1_score) END,
 CASE WHEN c.home_score=c.away_score THEN 'DRAW' WHEN a.entry_id=c.winner_entry_id THEN 'WIN' ELSE 'LOSS' END,
 NULL,NULL,NULL,NULL,NULL,DATE_FORMAT(m.actual_end_at,'%Y-%m-%dT%H:%i:%s.%f'),c.season_id,t.is_ranked,
 (SELECT GROUP_CONCAT(COALESCE(NULLIF(TRIM(up.full_name),''),'Chưa cập nhật họ tên') ORDER BY p.user_id SEPARATOR ', ') FROM tournament_match_actual_players p JOIN users u ON u.id=p.user_id LEFT JOIN user_profiles up ON up.user_id=u.id WHERE p.command_id=c.command_id AND p.side='TEAM1'),
 (SELECT GROUP_CONCAT(COALESCE(NULLIF(TRIM(up.full_name),''),'Chưa cập nhật họ tên') ORDER BY p.user_id SEPARATOR ', ') FROM tournament_match_actual_players p JOIN users u ON u.id=p.user_id LEFT JOIN user_profiles up ON up.user_id=u.id WHERE p.command_id=c.command_id AND p.side='TEAM2'),
 (SELECT rs.name FROM rank_seasons rs WHERE rs.id=c.season_id),
 CONCAT(COALESCE(team1.name,'Chờ đội'),' – ',COALESCE(team2.name,'Chờ đội'))
 FROM tournament_match_actual_players a JOIN tournament_match_commands c ON c.command_id=a.command_id AND c.operation='RESULT'
 JOIN tournament_match_receipts r ON r.command_id=c.command_id AND r.match_id=c.match_id
 JOIN tournament_match_states st ON st.match_id=c.match_id AND st.last_command_id=c.command_id AND st.version=c.resulting_version
 JOIN matches m ON m.id=c.match_id AND m.status='COMPLETED' AND m.team1_score=c.home_score AND m.team2_score=c.away_score
 JOIN tournaments t ON t.id=m.tournament_id AND t.is_ranked=0 JOIN sports s ON s.id=t.sport_id
 LEFT JOIN tournament_rounds tr ON tr.id=m.round_id LEFT JOIN tournament_teams tt1 ON tt1.id=m.tournament_team1_id LEFT JOIN teams team1 ON team1.id=tt1.team_id
 LEFT JOIN tournament_teams tt2 ON tt2.id=m.tournament_team2_id LEFT JOIN teams team2 ON team2.id=tt2.team_id
 WHERE m.rating_processed_at IS NULL AND m.result_sequence IS NULL AND NOT EXISTS(SELECT 1 FROM match_participants p WHERE p.match_id=m.id)
    """;
    String HISTORY_FILTER =
            " WHERE userId=:userId AND (:sportId IS NULL OR sportId=:sportId) AND (:result IS NULL OR result=:result)";

    @Query(
            value =
                    """
            SELECT
                CASE WHEN m.tournament_team1_id=mp.tournament_team_id THEN team1.name WHEN m.tournament_team2_id=mp.tournament_team_id THEN team2.name END AS ownTeamName,
                'LEGACY_PARTICIPANT' AS evidenceStatus,
                NULL AS seasonName,
                CONCAT(COALESCE(team1.name,'Chờ đội'),' – ',COALESCE(team2.name,'Chờ đội')) AS matchName,
                mp.match_id AS matchId,
                s.name AS sportName,
                t.name AS tournamentName,
                tr.name AS roundName,

                CASE
                    WHEN m.tournament_team1_id = mp.tournament_team_id THEN team2.name
                    ELSE team1.name
                END AS opponentName,

                CASE
                    WHEN m.tournament_team1_id = mp.tournament_team_id
                        THEN CONCAT(m.team1_score, ' - ', m.team2_score)
                    ELSE CONCAT(m.team2_score, ' - ', m.team1_score)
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
            JOIN sports s ON s.id = t.sport_id

            LEFT JOIN tournament_rounds tr ON tr.id = m.round_id

            LEFT JOIN tournament_teams tt1 ON tt1.id = m.tournament_team1_id
            LEFT JOIN teams team1 ON team1.id = tt1.team_id

            LEFT JOIN tournament_teams tt2 ON tt2.id = m.tournament_team2_id
            LEFT JOIN teams team2 ON team2.id = tt2.team_id

            WHERE mp.user_id = :userId
              AND (:sportId IS NULL OR t.sport_id = :sportId)
              AND (:result IS NULL OR mp.result = :result)
            ORDER BY mp.created_at DESC, mp.id DESC
            """,
            countQuery =
                    """
            SELECT COUNT(*)
            FROM match_participants mp
            JOIN matches m ON m.id = mp.match_id
            JOIN tournaments t ON t.id = m.tournament_id
            WHERE mp.user_id = :userId
              AND (:sportId IS NULL OR t.sport_id = :sportId)
              AND (:result IS NULL OR mp.result = :result)
            """,
            nativeQuery = true)
    Page<MatchHistoryProjection> findMatchHistoryByUserId(
            @Param("userId") Long userId,
            @Param("sportId") Long sportId,
            @Param("result") String result,
            Pageable pageable);

    @Query(
            value =
                    "SELECT * FROM ("
                            + HISTORY_ROWS
                            + ") h"
                            + HISTORY_FILTER
                            + " ORDER BY playedAtText DESC,matchId DESC",
            countQuery = "SELECT COUNT(*) FROM (" + HISTORY_ROWS + ") h" + HISTORY_FILTER,
            nativeQuery = true)
    Page<MatchHistoryProjection> findV12MatchHistoryByUserId(
            @Param("userId") Long userId,
            @Param("sportId") Long sportId,
            @Param("result") String result,
            Pageable pageable);

    @Query(
            value =
                    "SELECT * FROM ("
                            + HISTORY_ROWS
                            + ") h"
                            + HISTORY_FILTER
                            + " AND seasonId=:seasonId ORDER BY playedAtText DESC,matchId DESC",
            countQuery =
                    "SELECT COUNT(*) FROM ("
                            + HISTORY_ROWS
                            + ") h"
                            + HISTORY_FILTER
                            + " AND seasonId=:seasonId",
            nativeQuery = true)
    Page<MatchHistoryProjection> findV12SeasonHistory(
            @Param("userId") Long userId,
            @Param("sportId") Long sportId,
            @Param("result") String result,
            @Param("seasonId") Long seasonId,
            Pageable pageable);
}
