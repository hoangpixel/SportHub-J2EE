package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Replays committed receipts and EVERY actual participant from immutable carry-in/zero.
 * No data repair, no new locks, no trust in processed flags alone. Caller holds Sport + Season.
 */
@Service @RequiredArgsConstructor @Transactional(propagation=Propagation.MANDATORY)
public class ProductionSeasonRankProvenance implements SeasonRankProvenance {
    private final RankSeasonRepository seasons;
    private final UserSeasonRankResultRepository archives;
    private final UserSportRankRepository ranks;
    private final MatchRepository matches;
    private final MatchParticipantRepository participants;
    private final RankSeasonMatchResultRepository receipts;
    private final EloService elo;
    private final EntityManager em;

    static void require(boolean valid,String reason){if(!valid)throw new ConflictException("Season provenance: "+reason);}
    Optional<RankSeason> previous(RankSeason s){
        var definitions=seasons.findBySport_IdOrderBySeasonNumberDesc(s.getSport().getId());for(var p:definitions)if(!p.getId().equals(s.getId()))em.refresh(p);
        return definitions.stream()
            .filter(p->!p.getId().equals(s.getId())&&p.getStatus()==RankSeasonStatus.CLOSED&&!p.getEndAt().isAfter(s.getStartAt()))
            .max(Comparator.comparing(RankSeason::getEndAt).thenComparing(RankSeason::getId));
    }
    Map<Long,UserSeasonRankResult> carry(RankSeason s){
        var result=new HashMap<Long,UserSeasonRankResult>();previous(s).ifPresent(p->archives.findBySeason_IdOrderByUser_IdAsc(p.getId()).forEach(r->{em.refresh(r);result.put(r.getUser().getId(),r);}));return result;
    }
    @Override public void verify(RankSeason s,List<UserSportRank> current,Operation op){
        if(op==Operation.ACTIVATE)verifyActivation(s,current);else replay(s,current,false);
    }
    public void verifyBeforeResult(RankSeason s){
        require(ranks.countBySport_Id(s.getSport().getId())<=5000,"rank replay limit exceeded");
        var current=em.createQuery("select r from UserSportRank r where r.sport.id=:sport order by r.user.id",UserSportRank.class).setParameter("sport",s.getSport().getId()).getResultList();
        for(var r:current)em.refresh(r);replay(s,current,true);
    }
    private void verifyActivation(RankSeason s,List<UserSportRank> current){
        var prior=previous(s);var source=carry(s);var ids=new HashSet<Long>();
        for(var r:current){Long user=r.getUser().getId();require(ids.add(user),"duplicate current rank");var archive=source.get(user);
            require(r.getRankedMatches()==0&&r.getWins()==0&&r.getLosses()==0&&r.getDraws()==0,"carry-in counters are not zero");
            if(archive!=null){require(prior.isPresent()&&r.getRankSeason()!=null&&r.getRankSeason().getId().equals(prior.get().getId()),"carry-in season mismatch");require(r.getRatingPoints()==archive.getNextSeasonInitialRating(),"carry-in rating differs from archive");}
            else{require(r.getRankSeason()==null&&r.getRatingPoints()==0&&!archives.existsByUser_IdAndSeason_Sport_Id(user,s.getSport().getId()),"unproven/missing archived carry-in");}
            require(elo.tier(r.getRatingPoints()).equals(r.getRankTier()),"carry-in tier mismatch");
        }
        require(ids.containsAll(source.keySet()),"archived player rank is missing; no automatic reconstruction");
    }
    static class Standing {int rating,wins,losses,draws;Standing(int rating){this.rating=rating;}}
    private void replay(RankSeason s,List<UserSportRank> current,boolean allowPending){
        require(receipts.countBySeason_Id(s.getId())<=10000&&participants.countByMatch_RankSeason_Id(s.getId())<=100000&&matches.countByRankSeason_Id(s.getId())<=10000,"atomic replay capacity exceeded");
        var opening=carry(s);var state=new HashMap<Long,Standing>();var actual=new HashMap<Long,UserSportRank>();
        for(var r:current){Long u=r.getUser().getId();require(r.getSport().getId().equals(s.getSport().getId())&&r.getRankSeason()!=null&&r.getRankSeason().getId().equals(s.getId()),"current rank has wrong/missing season");require(actual.put(u,r)==null,"duplicate rank");state.put(u,new Standing(opening.containsKey(u)?opening.get(u).getNextSeasonInitialRating():0));}
        require(actual.keySet().containsAll(opening.keySet()),"carry-in rank disappeared");
        var history=new HashMap<Long,List<MatchParticipant>>();for(var p:participants.findByMatch_RankSeason_IdOrderByIdAsc(s.getId())){em.refresh(p);history.computeIfAbsent(p.getMatchId(),k->new ArrayList<>()).add(p);}
        var events=receipts.findBySeason_IdOrderByIdAsc(s.getId());require(events.size()<=10000&&history.values().stream().mapToLong(List::size).sum()<=100000,"receipt/history replay limit exceeded");
        var byMatch=new HashMap<Long,RankSeasonMatchResult>();for(var event:events){em.refresh(event);require(byMatch.put(event.getMatch().getId(),event)==null,"duplicate receipt");}
        var bound=matches.findByRankSeason_IdOrderByIdAsc(s.getId());var boundIds=new HashSet<Long>();
        for(var m:bound){em.refresh(m);em.refresh(m.getTournament());boundIds.add(m.getId());requireBinding(s,m);
            if("COMPLETED".equals(m.getStatus()))require(m.getRatingProcessedAt()!=null&&m.getResultEnteredAt()!=null&&byMatch.containsKey(m.getId()),"completed match is missing receipt/processing evidence");
            else {require(!byMatch.containsKey(m.getId())&&!history.containsKey(m.getId())&&m.getRatingProcessedAt()==null&&m.getResultEnteredAt()==null,"unprocessed/cancelled match already has result data");require("CANCELLED".equals(m.getStatus())||allowPending&&"IN_PROGRESS".equals(m.getStatus()),"unfinished match still affects season");}
        }
        require(boundIds.containsAll(byMatch.keySet())&&byMatch.keySet().containsAll(history.keySet()),"orphan receipt/history or history without receipt");
        for(var e:events){var m=e.getMatch();require("COMPLETED".equals(m.getStatus())&&e.getSeason().getId().equals(s.getId()),"invalid receipt season/state");
            require(m.getTeam1TournamentTeam()!=null&&m.getTeam2TournamentTeam()!=null&&e.getTeam1().getId().equals(m.getTeam1TournamentTeam().getId())&&e.getTeam2().getId().equals(m.getTeam2TournamentTeam().getId()),"teams changed after receipt");
            require(e.getTeam1().getTournament().getId().equals(m.getTournament().getId())&&e.getTeam2().getTournament().getId().equals(m.getTournament().getId()),"receipt teams belong to another tournament");
            require(e.getTeam1().getTeam().getSport().getId().equals(s.getSport().getId())&&e.getTeam2().getTeam().getSport().getId().equals(s.getSport().getId()),"team sport changed after admission");
            require(Objects.equals(m.getTeam1Score(),e.getTeam1Score())&&Objects.equals(m.getTeam2Score(),e.getTeam2Score())&&e.getTeam1Score()>=0&&e.getTeam2Score()>=0&&e.getTeam1Score()!=e.getTeam2Score(),"scores changed/invalid");
            boolean aWins=e.getTeam1Score()>e.getTeam2Score();require(m.getWinnerTournamentTeam()!=null&&m.getWinnerTournamentTeam().getId().equals(aWins?e.getTeam1().getId():e.getTeam2().getId()),"winner mismatch");
            require(e.getRecordedAt()!=null&&m.getActualEndAt()!=null&&e.getRecordedAt().equals(m.getResultEnteredAt())&&e.getRecordedAt().equals(m.getRatingProcessedAt())&&e.getRecordedAt().equals(m.getActualEndAt())&&!e.getRecordedAt().isBefore(m.getActualStartAt()),"result timestamp mismatch");
            var a=players(e.getTeam1PlayerIds());var b=players(e.getTeam2PlayerIds());require(Collections.disjoint(a,b)&&!e.getTeam1().getId().equals(e.getTeam2().getId()),"duplicate teams/actual players");
            var expected=new HashSet<Long>(a);expected.addAll(b);require(actual.keySet().containsAll(expected),"actual participant rank missing");
            var rows=history.getOrDefault(m.getId(),List.of());require(rows.size()==expected.size(),"participant count differs from receipt");var indexed=new HashMap<Long,MatchParticipant>();for(var p:rows)require(indexed.put(p.getUser().getId(),p)==null,"duplicate participant history");require(indexed.keySet().equals(expected),"actual players/history differ");
            double avgA=a.stream().mapToInt(u->state.get(u).rating).average().orElseThrow(),avgB=b.stream().mapToInt(u->state.get(u).rating).average().orElseThrow();
            int deltaA=elo.delta(avgA,avgB,aWins),deltaB=elo.delta(avgB,avgA,!aWins);
            for(Long u:expected){var before=state.get(u);var p=indexed.get(u);boolean sideA=a.contains(u),won=sideA==aWins;int after=Math.max(0,Math.addExact(before.rating,sideA?deltaA:deltaB));
                require(p.getTournamentTeamId().equals(sideA?e.getTeam1().getId():e.getTeam2().getId())&&p.getResult()==(won?MatchResult.WIN:MatchResult.LOSS),"history side/result mismatch");
                require(Objects.equals(p.getRatingBefore(),before.rating)&&Objects.equals(p.getRatingAfter(),after)&&Objects.equals(p.getRatingChange(),after-before.rating)&&elo.tier(before.rating).equals(p.getRankTierBefore())&&elo.tier(after).equals(p.getRankTierAfter()),"history Elo/tier cannot be replayed");
                before.rating=after;if(won)before.wins=Math.addExact(before.wins,1);else before.losses=Math.addExact(before.losses,1);
            }
        }
        for(var entry:actual.entrySet()){var r=entry.getValue();var expected=state.get(entry.getKey());require(r.getRatingPoints()==expected.rating&&elo.tier(expected.rating).equals(r.getRankTier())&&r.getWins()==expected.wins&&r.getLosses()==expected.losses&&r.getDraws()==expected.draws&&r.getRankedMatches()==Math.addExact(expected.wins,expected.losses),"current rating/counters differ from season replay");}
    }
    static Set<Long> players(List<Long> ids){require(ids!=null&&!ids.isEmpty()&&ids.size()<=100,"invalid receipt player list");var set=new HashSet<Long>();for(Long id:ids)require(id!=null&&id>0&&set.add(id),"duplicate/invalid receipt user");return set;}
    static void requireBinding(RankSeason s,Match m){
        require(m.getRankSeason()!=null&&m.getRankSeason().getId().equals(s.getId())&&m.getStartSport()!=null&&m.getStartSport().getId().equals(s.getSport().getId())&&Boolean.TRUE.equals(m.getRankedAtStart()),"invalid/missing START admission evidence");
        require(m.getTournament().getSport().getId().equals(s.getSport().getId())&&Boolean.TRUE.equals(m.getTournament().getRanked()),"tournament sport/ranked changed");
        require(m.getActualStartAt()!=null&&!m.getActualStartAt().isBefore(s.getStartAt())&&m.getActualStartAt().isBefore(s.getEndAt()),"match did not START within season window");
    }
}
