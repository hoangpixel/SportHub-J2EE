package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Admission and immutable result receipt; caller already holds Sport/Season/Tournament/Match. */
@Service @RequiredArgsConstructor @Transactional(propagation=Propagation.MANDATORY)
public class SeasonMatchIntegration {
    private final ObjectProvider<Clock> clocks;
    private final ProductionSeasonRankProvenance provenance;
    private final EntityManager em;

    static void requireIsolation(){if(!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),TransactionDefinition.ISOLATION_READ_COMMITTED))throw new ConflictException("Season Match/Rank writes require READ_COMMITTED; outer transaction isolation is unsupported");}
    public LocalDateTime now(){return LocalDateTime.ofInstant(clocks.getIfAvailable(Clock::systemUTC).instant().truncatedTo(ChronoUnit.MICROS),ZoneOffset.UTC);}
    public LocalDateTime start(Match m,List<RankSeason> managed){
        if(m.getRankSeason()!=null||m.getStartSport()!=null||m.getRankedAtStart()!=null)throw new ConflictException("START admission already exists; binding cannot change");
        boolean ranked=Boolean.TRUE.equals(m.getTournament().getRanked());
        LocalDateTime admittedAt=null;
        if(ranked&&!managed.isEmpty()){
            requireIsolation();var live=managed.stream().filter(s->s.getStatus()==RankSeasonStatus.ACTIVE).toList();
            if(live.size()!=1)throw new ConflictException("No ACTIVE season for new ranked START");
            var s=live.get(0);var now=now();if(now.isBefore(s.getStartAt())||!now.isBefore(s.getEndAt()))throw new ConflictException("Ranked START is outside ACTIVE season window");
            m.setRankSeason(s);admittedAt=now;
        }
        m.setStartSport(m.getTournament().getSport());m.setRankedAtStart(ranked);
        return admittedAt;
    }
    public RankSeason prepareResult(Match m,List<RankSeason> managed){
        if(m.getStartSport()!=null||m.getRankedAtStart()!=null){
            if(m.getStartSport()==null||m.getRankedAtStart()==null||!m.getStartSport().getId().equals(m.getTournament().getSport().getId())||!m.getRankedAtStart().equals(m.getTournament().getRanked()))throw new ConflictException("Tournament sport/ranked changed after START");
        }
        if(m.getRankSeason()==null){if(Boolean.TRUE.equals(m.getTournament().getRanked())&&!managed.isEmpty())throw new ConflictException("Legacy/unbound ranked result cannot enter Season");return null;}
        requireIsolation();var s=managed.stream().filter(x->x.getId().equals(m.getRankSeason().getId())).findFirst().orElseThrow(()->new ConflictException("Binding is not in this sport"));
        if(s.getStatus()!=RankSeasonStatus.ACTIVE&&s.getStatus()!=RankSeasonStatus.CLOSING)throw new ConflictException("Cannot write result after Season CLOSED");
        ProductionSeasonRankProvenance.requireBinding(s,m);
        provenance.verifyBeforeResult(s);return s;
    }
    public void receipt(Match m,RankSeason s,List<Long> a,List<Long> b,LocalDateTime at){
        em.persist(new RankSeasonMatchResult(m,s,m.getTeam1Score(),m.getTeam2Score(),a,b,at));em.flush();
    }
}
