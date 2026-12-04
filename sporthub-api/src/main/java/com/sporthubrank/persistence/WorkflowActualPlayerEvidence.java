package com.sporthubrank.persistence;

import com.sporthub.domain.tournament.ActualMatchPlayers;
import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;

public final class WorkflowActualPlayerEvidence {
    public record Before(
            long rank, int rating, String tier, int matches, int wins, int losses, int draws) {}

    public record Evidence(
            long match,
            long tournament,
            long sport,
            long season,
            long firstEntry,
            long secondEntry,
            ActualMatchPlayers.Selection players,
            Map<Long, Before> before) {
        public Evidence {
            before = Map.copyOf(before);
        }
    }

    private final EntityManager em;
    private final WorkflowRosterReader rosters;
    private final MatchCompletionParticipant transaction;

    WorkflowActualPlayerEvidence(
            EntityManager em,
            WorkflowRosterReader rosters,
            MatchCompletionParticipant transaction) {
        this.em = Objects.requireNonNull(em);
        this.rosters = Objects.requireNonNull(rosters);
        this.transaction = Objects.requireNonNull(transaction);
    }

    public Evidence validate(
            long id,
            List<Long> first,
            List<Long> second,
            Map<Long, UserSportRank> ranks,
            Instant occurred) {
        return transaction.run(
                () -> {
                    Match m = em.find(Match.class, id, LockModeType.PESSIMISTIC_WRITE);
                    require(
                            m != null
                                    && m.getTournament() != null
                                    && m.getTournament().getSport() != null,
                            "WORKFLOW_MATCH_REQUIRED");
                    var t = m.getTournament();
                    boolean ranked = Boolean.TRUE.equals(t.getRanked());
                    var a = m.getTeam1TournamentTeam();
                    var b = m.getTeam2TournamentTeam();
                    require(
                            a != null
                                    && b != null
                                    && !a.getId().equals(b.getId())
                                    && a.getTournament().getId().equals(t.getId())
                                    && b.getTournament().getId().equals(t.getId())
                                    && "APPROVED".equals(a.getRegistrationStatus())
                                    && "APPROVED".equals(b.getRegistrationStatus()),
                            "MATCH_ENTRY_SCOPE_REQUIRED");
                    require(
                            "IN_PROGRESS".equals(m.getStatus())
                                    && m.getResultEnteredAt() == null
                                    && m.getRatingProcessedAt() == null
                                    && m.getWinnerTournamentTeam() == null
                                    && history(id).isEmpty(),
                            "RESULT_ALREADY_RECORDED_OR_NOT_STARTED");
                    var left = rosters.entry(a.getId());
                    var right = rosters.entry(b.getId());
                    var x = left.receipt();
                    var y = right.receipt();
                    require(
                            x.tournamentId().equals(t.getId().toString())
                                    && y.tournamentId().equals(x.tournamentId())
                                    && x.sportId().equals(t.getSport().getId().toString())
                                    && y.sportId().equals(x.sportId())
                                    && x.seasonId().equals(y.seasonId())
                                    && x.tournamentTeamId().equals(a.getId().toString())
                                    && y.tournamentTeamId().equals(b.getId().toString())
                                    && !x.teamId().equals(y.teamId()),
                            "FROZEN_IDENTITY_MISMATCH");
                    var selection =
                            ActualMatchPlayers.select(
                                    first,
                                    second,
                                    left.players().stream().map(p -> p.userId()).toList(),
                                    right.players().stream().map(p -> p.userId()).toList(),
                                    t.getMinPlayersPerTeam(),
                                    t.getMaxPlayersPerTeam());
                    require(
                            ranks != null
                                    && (ranked
                                            ? ranks.keySet().equals(selection.all())
                                            : ranks.isEmpty()),
                            "EXACT_LOCKED_ACTUAL_RANKS_REQUIRED");
                    var route =
                            em.createNativeQuery(
                                            "SELECT rank_season_id,start_version,policy_id FROM matches WHERE id=:id")
                                    .setParameter("id", id)
                                    .getResultList();
                    require(
                            route.size() == 1
                                    && route.getFirst() instanceof Object[]
                                    && ((Object[]) route.getFirst()).length == 3,
                            "MATCH_PROVENANCE_REQUIRED");
                    Object[] row = (Object[]) route.getFirst();
                    long seasonId = Long.parseLong(x.seasonId());
                    require(
                            row[0] instanceof Number s
                                    && s.longValue() == seasonId
                                    && row[1] instanceof Number
                                    && JpaMatchSeasonCoordinator.policy(ranked).equals(row[2]),
                            "MATCH_SEASON_PROVENANCE_MISMATCH");
                    var season = em.find(RankSeasonEntity.class, seasonId);
                    require(
                            season != null
                                    && season.getSportId() == t.getSport().getId()
                                    && ((Number) row[1]).intValue() == season.getVersion(),
                            "MATCH_SEASON_MISMATCH");
                    JpaMatchSeasonCoordinator.requireActive(season, occurred, true);
                    require(
                            t.getStartDate() != null
                                    && t.getEndDate() != null
                                    && !occurred.atOffset(java.time.ZoneOffset.UTC)
                                            .toLocalDate()
                                            .isBefore(t.getStartDate())
                                    && !occurred.atOffset(java.time.ZoneOffset.UTC)
                                            .toLocalDate()
                                            .isAfter(t.getEndDate()),
                            "OUTSIDE_TOURNAMENT_DATES");
                    require(
                            m.getActualStartAt() != null
                                    && !m.getActualStartAt()
                                            .toInstant(java.time.ZoneOffset.UTC)
                                            .isBefore(season.getEnrollmentActivatedAt())
                                    && !m.getActualStartAt()
                                            .toInstant(java.time.ZoneOffset.UTC)
                                            .isBefore(x.occurredAt())
                                    && !m.getActualStartAt()
                                            .toInstant(java.time.ZoneOffset.UTC)
                                            .isBefore(y.occurredAt())
                                    && !m.getActualStartAt()
                                            .toInstant(java.time.ZoneOffset.UTC)
                                            .isAfter(occurred),
                            "MATCH_START_PROOF_REQUIRED");
                    var snapshots = new HashMap<Long, Before>();
                    var frozen =
                            new HashMap<
                                    Long,
                                    com.sporthub.domain.tournament.SeasonRegistrationPolicy
                                            .FrozenPlayer>();
                    left.players().forEach(p -> frozen.put(p.userId(), p));
                    right.players().forEach(p -> frozen.put(p.userId(), p));
                    for (long user : selection.all()) {
                        User account = em.find(User.class, user);
                        var r = ranks.get(user);
                        var proof = frozen.get(user);
                        if (!ranked) {
                            require(
                                    account != null
                                            && account.getStatus() == UserStatus.ACTIVE
                                            && proof != null
                                            && !proof.ranked()
                                            && proof.rankId() == null
                                            && proof.enrollmentId() == null
                                            && proof.rating() == null
                                            && proof.tier() == null,
                                    "UNRANKED_FROZEN_PLAYER_REQUIRED");
                            continue;
                        }
                        require(
                                account != null
                                        && account.getStatus() == UserStatus.ACTIVE
                                        && r != null
                                        && r.getId() != null
                                        && r.getUser().getId() == user
                                        && r.getSport().getId().equals(t.getSport().getId())
                                        && proof.ranked()
                                        && Objects.equals(proof.rankId(), r.getId())
                                        && proof.enrollmentId() != null,
                                "ACTIVE_ACTUAL_PLAYER_RANK_REQUIRED");
                        var enrolled =
                                em.createQuery(
                                                "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                                UserSeasonEnrollmentEntity.class)
                                        .setParameter("season", seasonId)
                                        .setParameter("user", user)
                                        .getResultList();
                        require(
                                enrolled.size() == 1
                                        && Objects.equals(
                                                enrolled.getFirst().getId(), proof.enrollmentId()),
                                "ORIGINAL_ENROLLMENT_REQUIRED");
                        RankCreationPolicy.requireMatchingEnrollment(
                                season.snapshot(),
                                new RankCreationPolicy.Rank(
                                        r.getId(),
                                        user,
                                        t.getSport().getId(),
                                        r.getRatingPoints(),
                                        r.getRankTier(),
                                        r.getRankedMatches(),
                                        r.getWins(),
                                        r.getLosses(),
                                        r.getDraws()),
                                enrolled.getFirst().snapshot());
                        snapshots.put(
                                user,
                                new Before(
                                        r.getId(),
                                        r.getRatingPoints(),
                                        r.getRankTier(),
                                        r.getRankedMatches(),
                                        r.getWins(),
                                        r.getLosses(),
                                        r.getDraws()));
                    }
                    return new Evidence(
                            id,
                            t.getId(),
                            t.getSport().getId(),
                            seasonId,
                            a.getId(),
                            b.getId(),
                            selection,
                            snapshots);
                });
    }

    public void verifyRecorded(Evidence expected, Map<Long, UserSportRank> ranks) {
        verifyRecorded(expected, ranks, null);
    }

    public void verifyRecorded(
            Evidence expected, Map<Long, UserSportRank> ranks, GroupMatchEvidence.Proof group) {
        transaction.run(
                () -> {
                    Match m =
                            em.find(Match.class, expected.match(), LockModeType.PESSIMISTIC_WRITE);
                    require(
                            m != null
                                    && "COMPLETED".equals(m.getStatus())
                                    && m.getResultEnteredAt() != null
                                    && (Boolean.TRUE.equals(m.getTournament().getRanked())
                                            ? m.getRatingProcessedAt() != null
                                            : m.getRatingProcessedAt() == null),
                            "COMPLETED_HISTORY_REQUIRED");
                    require(
                            m.getTournament().getId() == expected.tournament()
                                    && m.getTournament().getSport().getId() == expected.sport()
                                    && m.getTeam1TournamentTeam().getId() == expected.firstEntry()
                                    && m.getTeam2TournamentTeam().getId() == expected.secondEntry(),
                            "RECORDED_SCOPE_CHANGED");
                    require(
                            m.getTeam1Score() != null
                                    && m.getTeam2Score() != null
                                    && m.getTeam1Score() >= 0
                                    && m.getTeam2Score() >= 0,
                            "SCORES_REQUIRED");
                    boolean draw = m.getTeam1Score().equals(m.getTeam2Score());
                    long winner =
                            m.getWinnerTournamentTeam() == null
                                    ? 0
                                    : m.getWinnerTournamentTeam().getId();
                    if (draw) {
                        require(
                                group != null
                                        && m.getWinnerTournamentTeam() == null
                                        && group.matches(
                                                expected.match(),
                                                expected.sport(),
                                                expected.season(),
                                                expected.firstEntry(),
                                                expected.secondEntry()),
                                "GROUP_DRAW_PROOF_REQUIRED");
                        group.recheck(
                                expected.match(),
                                expected.sport(),
                                expected.firstEntry(),
                                expected.secondEntry());
                    } else
                        require(
                                winner
                                        == (m.getTeam1Score() > m.getTeam2Score()
                                                ? expected.firstEntry()
                                                : expected.secondEntry()),
                                "INVALID_WINNER");
                    if (!Boolean.TRUE.equals(m.getTournament().getRanked())) {
                        require(
                                expected.before().isEmpty()
                                        && ranks.isEmpty()
                                        && history(expected.match()).isEmpty(),
                                "UNRANKED_MUST_NOT_HAVE_RATING_HISTORY");
                        return null;
                    }
                    Set<Long> seen = new HashSet<>();
                    for (var p : history(expected.match())) {
                        require(
                                p.getId() != null
                                        && p.getId() > 0
                                        && p.getUser() != null
                                        && expected.players().all().contains(p.getUser().getId())
                                        && seen.add(p.getUser().getId())
                                        && Objects.equals(p.getMatchId(), expected.match()),
                                "HISTORY_ACTUAL_PLAYERS_MISMATCH");
                        long user = p.getUser().getId();
                        long entry =
                                expected.players().first().contains(user)
                                        ? expected.firstEntry()
                                        : expected.secondEntry();
                        boolean won = entry == winner;
                        Before before = expected.before().get(user);
                        var after = ranks.get(user);
                        require(
                                Objects.equals(p.getTournamentTeamId(), entry)
                                        && p.getResult()
                                                == (draw
                                                        ? MatchResult.DRAW
                                                        : won ? MatchResult.WIN : MatchResult.LOSS)
                                        && Objects.equals(p.getRatingBefore(), before.rating())
                                        && p.getRatingChange() != null
                                        && p.getRatingAfter() != null
                                        && (long) before.rating() + p.getRatingChange()
                                                == p.getRatingAfter()
                                        && Objects.equals(p.getRankTierBefore(), before.tier())
                                        && after != null
                                        && after.getId() == before.rank()
                                        && p.getRatingAfter() == after.getRatingPoints()
                                        && Objects.equals(p.getRankTierAfter(), after.getRankTier())
                                        && after.getRankedMatches()
                                                == Math.addExact(before.matches(), 1)
                                        && after.getWins()
                                                == Math.addExact(
                                                        before.wins(), !draw && won ? 1 : 0)
                                        && after.getLosses()
                                                == Math.addExact(
                                                        before.losses(), draw || won ? 0 : 1)
                                        && after.getDraws()
                                                == Math.addExact(before.draws(), draw ? 1 : 0),
                                "HISTORY_SETTLEMENT_MISMATCH");
                    }
                    require(seen.equals(expected.players().all()), "EXACT_ACTUAL_HISTORY_REQUIRED");
                    return null;
                });
    }

    private List<MatchParticipant> history(long id) {
        return em.createQuery(
                        "select p from MatchParticipant p where p.matchId=:match order by p.user.id",
                        MatchParticipant.class)
                .setParameter("match", id)
                .getResultList();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ConflictException(message);
    }
}
