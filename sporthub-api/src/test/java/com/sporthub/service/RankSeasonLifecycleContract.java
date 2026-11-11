package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.exception.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

abstract class RankSeasonLifecycleContract extends RankSeasonLifecycleTestSupport {
    @Test void lifecycleAndEmptySeasonAreIdempotentAndReadViewsAreExplicit(){
        Long id=upcoming();assertTrue(queries.currentSeason(sport.getId()).isEmpty());
        assertThrows(ConflictException.class,()->lifecycle.beginClosingSeason(id));assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));
        lifecycle.activateSeason(id);assertEquals(id,queries.activeSeason(sport.getId()).orElseThrow().id());lifecycle.activateSeason(id);
        assertThrows(ConflictException.class,()->queries.finalLeaderboard(id,0,10));assertThrows(ConflictException.class,()->lifecycle.beginClosingSeason(id));
        clock.value.set(END);lifecycle.beginClosingSeason(id);lifecycle.beginClosingSeason(id);
        assertTrue(queries.activeSeason(sport.getId()).isEmpty());assertEquals(id,queries.currentSeason(sport.getId()).orElseThrow().id());
        var done=lifecycle.finalizeSeason(id);assertFalse(done.alreadyFinalized());assertEquals(0,done.archivedPlayers());
        assertTrue(lifecycle.finalizeSeason(id).alreadyFinalized());assertTrue(queries.finalLeaderboard(id,0,10).isEmpty());
        assertTrue(queries.currentSeason(sport.getId()).isEmpty());assertEquals(1,queries.seasonHistory(sport.getId()).size());
        assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));assertThrows(ConflictException.class,()->lifecycle.beginClosingSeason(id));
    }
    @Test void activationUsesUtcHalfOpenWindowAndMicroseconds(){
        Long id=upcoming();clock.value.set(START.minusNanos(1000));assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));
        clock.value.set(END);assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));
        clock.value.set(START);lifecycle.activateSeason(id);assertEquals(RankSeasonStatus.ACTIVE,state(id));
        assertThrows(IllegalArgumentException.class,()->lifecycle.createSeason(otherSport.getId(),1,"bad",START,START));
        assertThrows(IllegalArgumentException.class,()->lifecycle.createSeason(otherSport.getId(),1,"bad",START.plusNanos(1),END));
        assertThrows(IllegalArgumentException.class,()->lifecycle.createSeason(otherSport.getId(),0,"bad",START,END));
    }
    @Test void scheduleOverlapNumbersAndAdjacentIntervalsAreSportScoped(){
        upcoming();assertThrows(ConflictException.class,()->lifecycle.createSeason(sport.getId(),2,"overlap",START.plusSeconds(1),END.plusSeconds(1)));
        assertThrows(ConflictException.class,()->lifecycle.createSeason(sport.getId(),1,"duplicate",END,END.plusSeconds(3600)));
        lifecycle.createSeason(sport.getId(),2,"adjacent",END,END.plusSeconds(3600));
        var other=lifecycle.createSeason(otherSport.getId(),1,"independent",START,END);lifecycle.activateSeason(other.id());
        assertEquals(2,queries.seasonHistory(sport.getId()).size());
    }
    @Test void concurrentOverlappingCreatesHaveOnlyOneWinner()throws Exception {
        var outcomes=concurrently(()->tryCreate(1),()->tryCreate(2));assertEquals(1,outcomes.stream().filter(Boolean::booleanValue).count());assertEquals(1,queries.seasonHistory(sport.getId()).size());
    }
    boolean tryCreate(int number){try{lifecycle.createSeason(sport.getId(),number,prefix,START,END);return true;}catch(ConflictException e){return false;}}
    @Test void cannotActivateAnotherSeasonWhileClosingEvenAtAdjacentBoundary(){
        Long first=active();var second=lifecycle.createSeason(sport.getId(),2,prefix,END,END.plusSeconds(3600));clock.value.set(END);lifecycle.beginClosingSeason(first);
        assertThrows(ConflictException.class,()->lifecycle.activateSeason(second.id()));lifecycle.finalizeSeason(first);lifecycle.activateSeason(second.id());
        assertEquals(second.id(),queries.currentSeason(sport.getId()).orElseThrow().id());
    }
    @Test void firstActivationNeverAdoptsExistingRanksEvenIfZero(){
        Long id=upcoming();rank(user,sport,0,0,0,0);assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));assertEquals(RankSeasonStatus.UPCOMING,state(id));assertEquals(0,snapshotCount(id));
    }
    @Test void legacyRankAndUnboundMatchesAreNeverSilentlyAdopted(){
        Long id=upcoming();rank(user,sport,350,2,1,0);assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));assertEquals(350,rank(user,sport).getRatingPoints());
        Long clean=lifecycle.createSeason(otherSport.getId(),1,prefix,START,END).id();lifecycle.activateSeason(clean);assertEquals(RankSeasonStatus.ACTIVE,state(clean));
    }
    @Test void unboundRankedMatchBlocksFirstActivation(){Long id=upcoming();newMatch(null,"COMPLETED",true);assertThrows(ConflictException.class,()->lifecycle.activateSeason(id));}
    @Test void reset350351AndZeroArchivesBeforeResetAndOtherSportRemainsUntouched(){
        Long id=active();var odd=newUser();var zero=newUser();rank(user,sport,350,2,1,0);rank(odd,sport,351,3,1,1);rank(zero,sport,0,0,0,0);rank(user,otherSport,700,8,2,1);
        clock.value.set(END);lifecycle.beginClosingSeason(id);assertEquals(3,lifecycle.finalizeSeason(id).archivedPlayers());
        var page=queries.finalLeaderboard(id,0,2);assertEquals(3,page.getTotalElements());assertEquals(2,page.getTotalPages());assertEquals(odd.getId(),page.getContent().get(0).userId());
        assertEquals(351,page.getContent().get(0).rating());assertEquals("GOLD",page.getContent().get(0).tier());assertEquals(5,page.getContent().get(0).rankedMatches());assertEquals(175,page.getContent().get(0).nextRating());
        assertEquals(LocalDateTime.ofInstant(END,ZoneOffset.UTC),page.getContent().get(0).archivedAt());
        assertEquals(0,queries.finalLeaderboard(id,1,2).getContent().get(0).nextRating());
        for(var u:List.of(user,odd,zero)){var r=rank(u,sport);assertEquals(u==zero?0:175,r.getRatingPoints());assertEquals(u==zero?"IRON":"BRONZE",r.getRankTier());assertEquals(0,r.getRankedMatches());assertEquals(0,r.getWins());assertEquals(0,r.getLosses());assertEquals(0,r.getDraws());}
        assertEquals(700,rank(user,otherSport).getRatingPoints());assertEquals(11,rank(user,otherSport).getRankedMatches());
        rank(user,sport,900,1,0,0);assertTrue(lifecycle.finalizeSeason(id).alreadyFinalized());assertEquals(900,rank(user,sport).getRatingPoints());
        assertEquals(350,queries.finalLeaderboard(id,0,10).getContent().get(1).rating());
    }
    @Test void approvedTieBreakIsDeterministicAndNoRankPlayersAreNotInvented(){
        Long id=active();var second=newUser();newUser();rank(second,sport,351,1,0,0);rank(user,sport,351,0,1,0);clock.value.set(END);lifecycle.beginClosingSeason(id);lifecycle.finalizeSeason(id);
        var rows=queries.finalLeaderboard(id,0,10).getContent();assertEquals(List.of(user.getId(),second.getId()),rows.stream().map(RankSeasonQueryService.FinalRankView::userId).toList());assertEquals(List.of(1,2),rows.stream().map(RankSeasonQueryService.FinalRankView::position).toList());
    }
    @Test void twoSportsHaveIndependentActiveSeasonsAndOnlySelectedSportCloses(){
        Long a=active();Long b=lifecycle.createSeason(otherSport.getId(),1,prefix,START,END).id();lifecycle.activateSeason(b);rank(user,sport,350,1,0,0);rank(user,otherSport,600,0,1,0);
        clock.value.set(END);lifecycle.beginClosingSeason(a);lifecycle.finalizeSeason(a);assertEquals(RankSeasonStatus.ACTIVE,state(b));assertEquals(600,rank(user,otherSport).getRatingPoints());
    }
    @Test void simultaneousFinalizersResetExactlyOnce()throws Exception {
        Long id=closing();rank(user,sport,351,2,1,0);var values=concurrently(()->lifecycle.finalizeSeason(id),()->lifecycle.finalizeSeason(id));
        assertEquals(1,values.stream().filter(x->!x.alreadyFinalized()).count());assertEquals(175,rank(user,sport).getRatingPoints());assertEquals(1,snapshotCount(id));assertEquals(RankSeasonStatus.CLOSED,state(id));
    }
    @Test void exceptionAfterPartialSnapshotInsertsRollsBackEverythingAndRetryWorks(){
        Long id=closing();var other=newUser();rank(user,sport,350,1,0,0);rank(other,sport,351,0,1,0);failAfterSecondInsert();
        assertThrows(InjectedFailure.class,()->lifecycle.finalizeSeason(id));assertEquals(0,snapshotCount(id));assertEquals(RankSeasonStatus.CLOSING,state(id));assertEquals(350,rank(user,sport).getRatingPoints());assertEquals(351,rank(other,sport).getRatingPoints());
        reset(writerTarget());assertFalse(lifecycle.finalizeSeason(id).alreadyFinalized());assertEquals(2,snapshotCount(id));assertEquals(175,rank(user,sport).getRatingPoints());
    }
    @Test void failureAfterResetFlushBeforeCommitCannotReportClosedOrLoseSnapshotAtomicity(){
        Long id=closing();rank(user,sport,351,2,1,0);var observedReset=new AtomicBoolean();
        doAnswer(call->{call.callRealMethod();TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){public void beforeCommit(boolean readOnly){observedReset.set(rankRows.findByUser_IdAndSport_Id(user.getId(),sport.getId()).orElseThrow().getRatingPoints()==175&&seasons.findById(id).orElseThrow().getStatus()==RankSeasonStatus.CLOSED);throw new InjectedFailure();}});return null;}).when(writerTarget()).append(any());
        assertThrows(InjectedFailure.class,()->lifecycle.finalizeSeason(id));assertTrue(observedReset.get());assertEquals(0,snapshotCount(id));assertEquals(351,rank(user,sport).getRatingPoints());assertEquals(3,rank(user,sport).getRankedMatches());assertEquals(RankSeasonStatus.CLOSING,state(id));
        reset(writerTarget());lifecycle.finalizeSeason(id);assertEquals(175,rank(user,sport).getRatingPoints());
    }
    @Test void preexistingSnapshotOnUnclosedSeasonIsNotOverwritten(){
        Long id=closing();rank(user,sport,350,1,0,0);tx(()->{em.persist(new com.sporthub.entity.UserSeasonRankResult(em.getReference(com.sporthub.entity.RankSeason.class,id),em.getReference(com.sporthub.entity.User.class,user.getId()),350,"GOLD",1,1,1,0,0,175));return null;});
        assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(1,snapshotCount(id));assertEquals(350,rank(user,sport).getRatingPoints());assertEquals(RankSeasonStatus.CLOSING,state(id));
    }
    @Test void inProgressCompletedUnprocessedAndUnboundRankedMatchesFailClosed(){
        for(String status:List.of("IN_PROGRESS","COMPLETED","CREATED","SCHEDULED")){
            Long id=closing();newMatch(id,status,false);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(RankSeasonStatus.CLOSING,state(id));
            // Each next case uses another owned sport; all setup is synthetic.
            sport=newSport();clock.value.set(START);
        }
        Long id=closing();newMatch(null,"IN_PROGRESS",false);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));
    }
    @Test void completedProcessedFixtureMatchHistoryMarkersAreNotMutated(){
        Long id=closing();var m=newMatch(id,"COMPLETED",true);rank(user,sport,351,1,0,0);historyFixture(m);
        var before=history.getMyMatchHistory(user.getUsername(),0,10,sport.getId(),com.sporthub.enums.MatchResult.WIN).getContent();assertEquals(1,before.size());assertEquals(351,before.get(0).getRatingAfter());lifecycle.finalizeSeason(id);
        var after=history.getMyMatchHistory(user.getUsername(),0,10,sport.getId(),com.sporthub.enums.MatchResult.WIN).getContent();assertEquals(1,after.size());assertEquals(351,after.get(0).getRatingAfter());assertEquals(before.get(0).getRatingBefore(),after.get(0).getRatingBefore());assertEquals(before.get(0).getRatingChange(),after.get(0).getRatingChange());assertEquals(before.get(0).getRankTierAfter(),after.get(0).getRankTierAfter());assertEquals(175,rank(user,sport).getRatingPoints());
        tx(()->{var savedMatch=em.find(com.sporthub.entity.Match.class,m.getId());assertEquals("COMPLETED",savedMatch.getStatus());assertEquals(m.getRatingProcessedAt(),savedMatch.getRatingProcessedAt());assertEquals(m.getResultEnteredAt(),savedMatch.getResultEnteredAt());return null;});
    }
    @Test void waitingFinalizerCanSucceedAfterFirstFinalizerRollsBack()throws Exception {
        Long id=closing();rank(user,sport,351,2,1,0);var failOnce=new AtomicBoolean(true);
        doAnswer(call->{call.callRealMethod();if(failOnce.compareAndSet(true,false))throw new InjectedFailure();return null;}).when(writerTarget()).append(any());
        Callable<Boolean> attempt=()->{try{return !lifecycle.finalizeSeason(id).alreadyFinalized();}catch(InjectedFailure e){return false;}};
        var outcomes=concurrently(attempt,attempt);assertEquals(1,outcomes.stream().filter(Boolean::booleanValue).count());assertEquals(1,snapshotCount(id));assertEquals(175,rank(user,sport).getRatingPoints());assertEquals(RankSeasonStatus.CLOSED,state(id));
    }
    @Test void rankInsertWaitsForSportMutexAndCannotBeMissedDuringRollover()throws Exception {
        Long id=closing();rank(user,sport,350,1,0,0);var fresh=newUser();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var finalize=pool.submit(()->tx(()->{ranks.lockSport(sport.getId());entered.countDown();await(release);return lifecycle.finalizeSeason(id);}));assertTrue(entered.await(5,TimeUnit.SECONDS));
            var insertStarted=new CountDownLatch(1);var insert=pool.submit(()->{insertStarted.countDown();return ranks.getOrCreateRank(fresh.getId(),sport.getId());});assertTrue(insertStarted.await(5,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->insert.get(150,TimeUnit.MILLISECONDS));release.countDown();finalize.get(15,TimeUnit.SECONDS);assertEquals(0,insert.get(15,TimeUnit.SECONDS).ratingPoints());assertEquals(1,snapshotCount(id));assertEquals(0,rank(fresh,sport).getRatingPoints());
        }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void legacyResultRacingFinalizeIsSerializedAndBothFailClosed()throws Exception {
        Long id=closing();var match=newMatch(null,"IN_PROGRESS",false);var held=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var finish=pool.submit(()->assertThrows(ConflictException.class,()->tx(()->{ranks.lockSport(sport.getId());held.countDown();await(release);return lifecycle.finalizeSeason(id);})));assertTrue(held.await(5,TimeUnit.SECONDS));
            var started=new CountDownLatch(1);var result=pool.submit(()->{authenticate();started.countDown();try{return assertThrows(ConflictException.class,()->matchService.complete(match.getId(),new MatchResultRequest(11,7,List.of(user.getId()),List.of()),user.getUsername()));}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
            assertTrue(started.await(5,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->result.get(150,TimeUnit.MILLISECONDS));release.countDown();finish.get(15,TimeUnit.SECONDS);result.get(15,TimeUnit.SECONDS);
            assertEquals(RankSeasonStatus.CLOSING,state(id));assertEquals(0,snapshotCount(id));tx(()->{var m=em.find(com.sporthub.entity.Match.class,match.getId());assertEquals("IN_PROGRESS",m.getStatus());assertNull(m.getRatingProcessedAt());return null;});
        }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void atomicLimitAndInvalidStatisticsFailWithoutPartialChanges(){
        Long id=closing();rank(user,sport,350,1,0,0);var second=newUser();rank(second,sport,351,0,1,0);ReflectionTestUtils.setField(lifecycle,"maxAtomicPlayers",1);
        try{assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(0,snapshotCount(id));assertEquals(350,rank(user,sport).getRatingPoints());}finally{ReflectionTestUtils.setField(lifecycle,"maxAtomicPlayers",5000);}
        tx(()->{rankRows.findByUser_IdAndSport_Id(user.getId(),sport.getId()).orElseThrow().setWins(-1);return null;});assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(0,snapshotCount(id));
    }
    @Test void callerTransactionRollbackUndoesFinalizationAndSnapshot(){
        Long id=closing();rank(user,sport,351,1,0,0);assertThrows(InjectedFailure.class,()->tx(()->{lifecycle.finalizeSeason(id);throw new InjectedFailure();}));assertEquals(351,rank(user,sport).getRatingPoints());assertEquals(0,snapshotCount(id));assertEquals(RankSeasonStatus.CLOSING,state(id));
    }
    @Test void repeatableReadOuterTransactionIsRejectedBeforeAnyMutation(){
        Long id=upcoming();var template=new TransactionTemplate(manager);template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThrows(ConflictException.class,()->template.execute(status->{lifecycle.activateSeason(id);return null;}));assertEquals(RankSeasonStatus.UPCOMING,state(id));
    }
    private static void await(CountDownLatch latch){try{if(!latch.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Barrier timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}
}
