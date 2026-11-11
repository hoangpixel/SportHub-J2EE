package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.List;
import lombok.*;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable result receipt; identity order is the serialized committed Elo replay order per sport.
 * Receipt, Match, Rank and participant history are written in ONE transaction under the Sport mutex.
 * Auto-increment gaps after rollback are valid; timestamps/Match IDs are not replay ordering keys.
 */
@Entity @Immutable @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
@Table(name="rank_season_match_results",uniqueConstraints=@UniqueConstraint(name="uk_season_match_receipt",columnNames="match_id"),
    indexes={@Index(name="idx_season_match_replay",columnList="season_id,id"),
        @Index(name="idx_season_receipt_team1",columnList="team1_tournament_team_id"),
        @Index(name="idx_season_receipt_team2",columnList="team2_tournament_team_id")})
@Check(name="ck_season_match_score",constraints="team1_tournament_team_id <> team2_tournament_team_id AND team1_score >= 0 AND team2_score >= 0 AND team1_score <> team2_score")
public class RankSeasonMatchResult {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="match_id",nullable=false,updatable=false,foreignKey=@ForeignKey(name="fk_season_receipt_match")) private Match match;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="season_id",nullable=false,updatable=false,foreignKey=@ForeignKey(name="fk_season_receipt_season")) private RankSeason season;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="team1_tournament_team_id",nullable=false,updatable=false,foreignKey=@ForeignKey(name="fk_season_receipt_team1")) private TournamentTeam team1;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="team2_tournament_team_id",nullable=false,updatable=false,foreignKey=@ForeignKey(name="fk_season_receipt_team2")) private TournamentTeam team2;
    @Column(name="team1_score",nullable=false,updatable=false) private int team1Score;
    @Column(name="team2_score",nullable=false,updatable=false) private int team2Score;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="team1_player_ids",nullable=false,updatable=false,columnDefinition="json") private List<Long> team1PlayerIds;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="team2_player_ids",nullable=false,updatable=false,columnDefinition="json") private List<Long> team2PlayerIds;
    @Column(name="recorded_at",nullable=false,updatable=false,columnDefinition="datetime(6)") private LocalDateTime recordedAt;

    public RankSeasonMatchResult(Match match,RankSeason season,int a,int b,List<Long> playersA,List<Long> playersB,LocalDateTime at){
        this.match=match;this.season=season;team1=match.getTeam1TournamentTeam();team2=match.getTeam2TournamentTeam();team1Score=a;team2Score=b;recordedAt=at;
        team1PlayerIds=playersA.stream().sorted().toList();team2PlayerIds=playersB.stream().sorted().toList();
    }
}
