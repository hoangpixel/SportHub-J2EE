package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.service.RankSeasonQueryService.SeasonView;
import jakarta.persistence.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Internal lifecycle commands only. No scheduler, HTTP endpoint or legacy activation/backfill. */
@Service @RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED, timeout = 60, rollbackFor = Exception.class)
public class RankSeasonService {
    private final RankSeasonRepository seasons;
    private final UserSportRankRepository ranks;
    private final UserSeasonRankResultRepository results;
    private final UserRepository users;
    private final MatchRepository matches;
    private final RankService rankService;
    private final EloService elo;
    private final SeasonSnapshotWriter snapshots;
    private final EntityManager em;
    private final ObjectProvider<Clock> clocks;
    private final ObjectProvider<SeasonRankProvenance> provenance;
    @Value("${sporthub.season.max-atomic-players:5000}") private int maxAtomicPlayers = 5000;

    public record Finalization(SeasonView season, boolean alreadyFinalized, long archivedPlayers) {}

    public SeasonView createSeason(Long sportId,int number,String name,Instant start,Instant end) {
        requireIsolation();
        if(number<1||name==null||name.isBlank()||name.strip().length()>150||start==null||end==null
                ||!start.isBefore(end)||!now().isBefore(utc(end)))throw new IllegalArgumentException("Valid name, number and non-expired UTC interval required");
        if(start.getNano()%1000!=0||end.getNano()%1000!=0)throw new IllegalArgumentException("Season timestamps support microsecond precision");
        Sport sport=rankService.lockSport(sportId);
        if(seasons.findBySport_IdAndSeasonNumber(sportId,number).isPresent())throw new ConflictException("Season number already exists for sport");
        if(!seasons.findOverlappingForUpdate(sportId,utc(start),utc(end),null).isEmpty())throw new ConflictException("Season schedules must not overlap for sport");
        var s=new RankSeason();s.setSport(sport);s.setSeasonNumber(number);s.setName(name.strip());s.setStartAt(utc(start));s.setEndAt(utc(end));
        return SeasonView.of(seasons.saveAndFlush(s));
    }

    public SeasonView activateSeason(Long id) {
        requireIsolation();var s=lockedSeason(id);
        if(s.getStatus()==RankSeasonStatus.ACTIVE)return SeasonView.of(s);
        requireState(s,RankSeasonStatus.UPCOMING);LocalDateTime now=now();
        if(now.isBefore(s.getStartAt())||!now.isBefore(s.getEndAt()))throw new ConflictException("Activation requires start_at <= UTC now < end_at");
        var managed=seasons.findManagedForUpdate(s.getSport().getId());
        if(managed.stream().anyMatch(x->x.getStatus()!=RankSeasonStatus.CLOSED))throw new ConflictException("Sport already has an ACTIVE/CLOSING season");
        if(!seasons.findOverlappingForUpdate(s.getSport().getId(),s.getStartAt(),s.getEndAt(),s.getId()).isEmpty())throw new ConflictException("Season schedules overlap");
        long count=ranks.countBySport_Id(s.getSport().getId());
        if(managed.isEmpty()&&count!=0)throw new ConflictException("Legacy rank activation is not implemented; no existing rank may enter Season 1 automatically");
        requireSafeMatches(s,true);
        if(count!=0){var current=lockedRanks(s);verifyProvenance(s,current,SeasonRankProvenance.Operation.ACTIVATE);for(var r:current)r.setRankSeason(s);}
        else if(provenance.getIfAvailable()!=null)verifyProvenance(s,List.of(),SeasonRankProvenance.Operation.ACTIVATE);
        s.setStatus(RankSeasonStatus.ACTIVE);em.flush();return SeasonView.of(s);
    }

    public SeasonView beginClosingSeason(Long id) {
        requireIsolation();var s=lockedSeason(id);
        if(s.getStatus()==RankSeasonStatus.CLOSING)return SeasonView.of(s);
        requireState(s,RankSeasonStatus.ACTIVE);
        if(now().isBefore(s.getEndAt()))throw new ConflictException("Season has not reached its UTC end_at");
        s.setStatus(RankSeasonStatus.CLOSING);em.flush();return SeasonView.of(s);
    }

    public Finalization finalizeSeason(Long id) {
        requireIsolation();var s=lockedSeason(id);
        if(s.getStatus()==RankSeasonStatus.CLOSED)return new Finalization(SeasonView.of(s),true,results.countBySeason_Id(id));
        requireState(s,RankSeasonStatus.CLOSING);LocalDateTime now=now();
        if(now.isBefore(s.getEndAt()))throw new ConflictException("Season has not reached its UTC end_at");
        boolean hasBoundMatches=requireSafeMatches(s,false);
        if(results.countBySeason_Id(id)!=0)throw new ConflictException("Unclosed season already has snapshots; manual consistency review required");
        var current=lockedRanks(s);
        if(!current.isEmpty()||hasBoundMatches||provenance.getIfAvailable()!=null)verifyProvenance(s,current,SeasonRankProvenance.Operation.FINALIZE);
        for(var r:current)validateRank(r);
        // Approved by project owner for NEW Seasons: ordinal positions, rating DESC then user ID ASC.
        var ordered=current.stream().sorted(Comparator.comparingInt(UserSportRank::getRatingPoints).reversed()
            .thenComparing(r->r.getUser().getId())).toList();
        int position=0;
        for(var r:ordered)snapshots.append(new UserSeasonRankResult(s,r.getUser(),r.getRatingPoints(),r.getRankTier(),++position,
            r.getRankedMatches(),r.getWins(),r.getLosses(),r.getDraws(),r.getRatingPoints()/2,now));
        // All inserts/constraints have succeeded. This reset and CLOSED still share their transaction.
        for(var r:current){int next=r.getRatingPoints()/2;r.setRatingPoints(next);r.setRankTier(elo.tier(next));
            r.setRankedMatches(0);r.setWins(0);r.setLosses(0);r.setDraws(0);}
        s.setStatus(RankSeasonStatus.CLOSED);s.setClosedAt(now);em.flush();
        return new Finalization(SeasonView.of(s),false,ordered.size());
    }

    private RankSeason lockedSeason(Long id) {
        Long sportId=seasons.findSportId(id).orElseThrow(()->new ResourceNotFoundException("Season not found"));
        rankService.lockSport(sportId);
        var s=seasons.findLockedById(id).orElseThrow(()->new ResourceNotFoundException("Season not found"));
        em.refresh(s,LockModeType.PESSIMISTIC_WRITE); // Replace outer-context state after waiting for another finalizer.
        if(!sportId.equals(s.getSport().getId()))throw new ConflictException("Season sport changed; retry");return s;
    }
    private List<UserSportRank> lockedRanks(RankSeason s) {
        Long sport=s.getSport().getId();long count=ranks.countBySport_Id(sport);
        if(maxAtomicPlayers<1||count>maxAtomicPlayers)throw new ConflictException("Atomic rollover player limit exceeded; reviewed batching is required");
        // READ_COMMITTED + Sport mutex prevent a stale RR view or phantom rank insertion here.
        var ids=ranks.findUserIdsBySport(sport);
        for(Long user:ids)users.findLockedById(user).orElseThrow(()->new ConflictException("Rank user disappeared"));
        var locked=new ArrayList<UserSportRank>();
        for(Long user:ids){var r=ranks.findLockedByUserAndSport(user,sport).orElseThrow(()->new ConflictException("Rank disappeared"));
            em.refresh(r,LockModeType.PESSIMISTIC_WRITE);locked.add(r);}
        return locked;
    }
    private void verifyProvenance(RankSeason s,List<UserSportRank> current,SeasonRankProvenance.Operation op) {
        var verifier=provenance.getIfAvailable();
        if(verifier==null)throw new ConflictException("Season-aware rank provenance is not integrated (Phase 3B); refusing legacy/ambiguous reset");
        verifier.verify(s,List.copyOf(current),op);
    }
    private boolean requireSafeMatches(RankSeason s,boolean activation) {
        Long sport=s.getSport().getId();
        if(matches.countUnboundRankedForSport(sport)!=0)throw new ConflictException("Unbound ranked Match requires legacy/binding review");
        boolean hasBoundMatches=matches.countByRankSeason_Id(s.getId())!=0;
        if(activation&&hasBoundMatches)throw new ConflictException("UPCOMING season already has Match bindings; review required");
        if(matches.countUnsafeForSeason(sport,s.getId())!=0)throw new ConflictException("Season has unfinished/unprocessed or invalid ranked Match bindings");
        return hasBoundMatches;
    }
    private void validateRank(UserSportRank r) {
        long matches=(long)r.getWins()+r.getLosses()+r.getDraws();
        if(r.getRatingPoints()<0||r.getRankedMatches()<0||r.getWins()<0||r.getLosses()<0||r.getDraws()<0
            ||matches!=r.getRankedMatches()||!elo.tier(r.getRatingPoints()).equals(r.getRankTier()))throw new ConflictException("Invalid season rank statistics/tier; no automatic repair");
    }
    private void requireState(RankSeason s,RankSeasonStatus expected) { if(s.getStatus()!=expected)throw new ConflictException("Expected "+expected+", got "+s.getStatus()); }
    private void requireIsolation() {
        if(!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),TransactionDefinition.ISOLATION_READ_COMMITTED))
            throw new ConflictException("Season commands require a READ_COMMITTED transaction; cannot join a stale/default-isolation outer transaction");
    }
    private LocalDateTime now() { return utc(clocks.getIfAvailable(Clock::systemUTC).instant().truncatedTo(ChronoUnit.MICROS)); }
    private static LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant,ZoneOffset.UTC); }
}
