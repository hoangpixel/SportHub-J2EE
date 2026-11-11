package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.RankSeasonMatchResultRepository;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.test.util.AopTestUtils;

/** End-to-end service tests using the PRODUCTION replay verifier, never FixtureProvenance. */
abstract class SeasonMatchIntegrationContract extends RankSeasonLifecycleTestSupport {
    @TestConfiguration static class TimeConfiguration {@Bean MutableClock clock(){return new MutableClock();}}
    @Autowired TournamentRosterGateway rosters;
    @Autowired RankSeasonMatchResultRepository receiptRows;
    @Autowired ProductionSeasonRankProvenance production;
    @SpyBean(proxyTargetAware=true) SeasonMatchIntegration integration;
    record Game(Match match,User a,User b) {}
    Game game(){return tx(()->{
        var b=newUser();var t=new Tournament();t.setName(prefix);t.setSport(em.getReference(Sport.class,sport.getId()));t.setCreatedBy(em.getReference(User.class,user.getId()));t.setStartDate(LocalDate.of(2030,1,1));t.setEndDate(t.getStartDate().plusDays(1));t.setMinPlayersPerTeam(1);t.setMaxPlayersPerTeam(2);em.persist(t);ownedTournaments.add(t.getId());
        var teams=new ArrayList<TournamentTeam>();for(var p:List.of(user,b)){var team=new Team();team.setName(p.getUsername());team.setSport(t.getSport());team.setOwnerUser(em.getReference(User.class,p.getId()));em.persist(team);ownedTeams.add(team.getId());var tt=new TournamentTeam();tt.setTeam(team);tt.setTournament(t);tt.setRegistrationStatus("APPROVED");em.persist(tt);teams.add(tt);when(rosters.rosterUserIds(tt.getId())).thenReturn(List.of(p.getId()));}
        var r=new TournamentRound();r.setTournament(t);r.setRoundNumber(1);r.setName(prefix);em.persist(r);
        var v=new Venue();v.setName(prefix);v.setAddress("Synthetic");v.setOwner(em.getReference(User.class,user.getId()));em.persist(v);ownedVenues.add(v.getId());var c=new Court();c.setName(prefix);c.setSport(t.getSport());c.setVenue(v);em.persist(c);ownedCourts.add(c.getId());
        var m=new Match();m.setTournament(t);m.setRound(r);m.setMatchNumber(1);m.setTeam1TournamentTeam(teams.get(0));m.setTeam2TournamentTeam(teams.get(1));m.setCourt(c);m.setScheduledStartAt(LocalDateTime.ofInstant(START,ZoneOffset.UTC));m.setScheduledEndAt(m.getScheduledStartAt().plusMinutes(15));m.setStatus("SCHEDULED");em.persist(m);return new Game(m,user,b);
    });}
    void start(Game g){authenticate();matchService.start(g.match.getId());}
    void complete(Game g){authenticate();matchService.complete(g.match.getId(),new MatchResultRequest(11,7,List.of(g.a.getId()),List.of(g.b.getId())),g.a.getUsername());}
    Match match(Game g){return tx(()->em.find(Match.class,g.match.getId()));}
    long receiptCount(Long id){return tx(()->(long)receiptRows.findBySeason_IdOrderByIdAsc(id).size());}
    void close(Long id){clock.value.set(END);lifecycle.beginClosingSeason(id);lifecycle.finalizeSeason(id);}

    @Test void realMatchCompletesSnapshotsAndResetsExactlyOnceWithProductionProof(){
        assertNull(provenance,"Fixture-only provenance must NOT be wired");Long id=active();var g=game();start(g);
        assertEquals(id,tx(()->match(g).getRankSeason().getId()));complete(g);assertEquals(16,rank(g.a,sport).getRatingPoints());assertEquals(0,rank(g.b,sport).getRatingPoints());assertEquals(1,rank(g.b,sport).getLosses());assertEquals(1,receiptCount(id));
        var before=history.getMyMatchHistory(g.a.getUsername(),0,10,sport.getId(),null).getContent().get(0);assertEquals(0,before.getRatingBefore());assertEquals(16,before.getRatingChange());assertEquals(16,before.getRatingAfter());
        close(id);assertEquals(8,rank(g.a,sport).getRatingPoints());assertEquals(0,rank(g.a,sport).getRankedMatches());assertEquals(2,snapshotCount(id));assertTrue(lifecycle.finalizeSeason(id).alreadyFinalized());assertEquals(8,rank(g.a,sport).getRatingPoints());
        assertEquals(16,history.getMyMatchHistory(g.a.getUsername(),0,10,sport.getId(),null).getContent().get(0).getRatingAfter());assertEquals(16,queries.finalLeaderboard(id,0,10).getContent().get(0).rating());
    }
    @Test void closingWaitsForBoundMatchThenAllowsCompleteAndFinalize(){
        Long id=active();var g=game();start(g);clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));complete(g);lifecycle.finalizeSeason(id);assertEquals(8,rank(g.a,sport).getRatingPoints());
    }
    @Test void startAtExpiryClosingOrClosedAndRebindAreRejected(){
        Long id=active();var g=game();clock.value.set(END);assertThrows(ConflictException.class,()->start(g));lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->start(g));
        tx(()->{var m=em.find(Match.class,g.match.getId());m.setStatus("CANCELLED");return null;});assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id)); // strict unresolved legacy scheduling policy
        tx(()->{em.find(Match.class,g.match.getId()).setRankSeason(em.getReference(RankSeason.class,id));return null;});assertThrows(ConflictException.class,()->start(g));
    }
    @Test void startJustBeforeEndCanCompleteWhileClosingAndBindingIsStable(){
        Long id=active();var g=game();clock.value.set(END.minusNanos(1000));start(g);clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->start(g));complete(g);assertEquals(id,tx(()->em.find(Match.class,g.match.getId()).getRankSeason().getId()));lifecycle.finalizeSeason(id);
    }
    @Test void closedSeasonRejectsNewResultAndKeepsSnapshot(){
        Long id=active();var g=game();start(g);complete(g);close(id);var rating=rank(g.a,sport).getRatingPoints();assertThrows(ConflictException.class,()->complete(g));
        tx(()->{em.find(Match.class,g.match.getId()).setStatus("IN_PROGRESS");return null;});assertThrows(ConflictException.class,()->complete(g));assertEquals(rating,rank(g.a,sport).getRatingPoints());assertEquals(2,snapshotCount(id));
    }
    @Test void duplicateResultAndTwoConcurrentRequestsCannotApplyTwice()throws Exception {
        Long id=active();var g=game();start(g);Callable<Boolean> job=()->{try{complete(g);return true;}catch(ConflictException e){return false;}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}};
        assertEquals(1,concurrently(job,job).stream().filter(Boolean::booleanValue).count());assertEquals(16,rank(g.a,sport).getRatingPoints());assertEquals(1,receiptCount(id));close(id);
    }
    @Test void twoConcurrentMatchResultsSerializeFirstRankCreationAndReplayOrder()throws Exception {
        Long id=active();var first=game();var second=game();start(first);start(second);
        concurrently(()->{complete(first);return true;},()->{complete(second);return true;});assertEquals(2,rank(user,sport).getWins());assertEquals(31,rank(user,sport).getRatingPoints());assertEquals(2,receiptCount(id));close(id);assertEquals(15,rank(user,sport).getRatingPoints());
    }
    @Test void finalizeRacingSuccessfulResultUsesSportMutexAndSeesCommittedResult()throws Exception {
        Long id=active();var g=game();start(g);clock.value.set(END);lifecycle.beginClosingSeason(id);
        var outcomes=concurrently(()->{complete(g);return true;},()->{try{lifecycle.finalizeSeason(id);return true;}catch(ConflictException e){return false;}});
        assertTrue(outcomes.get(0));if(state(id)!=RankSeasonStatus.CLOSED)lifecycle.finalizeSeason(id);assertEquals(8,rank(g.a,sport).getRatingPoints());assertEquals(2,snapshotCount(id));assertEquals(1,receiptCount(id));
    }
    @Test void resultRollbackAfterRealReceiptInsertLeavesNoPartialStateAndRetryWorks(){
        Long id=active();var g=game();start(g);var target=AopTestUtils.<SeasonMatchIntegration>getUltimateTargetObject(integration);
        doAnswer(call->{call.callRealMethod();throw new InjectedFailure();}).when(target).receipt(any(),any(),anyList(),anyList(),any());
        assertThrows(InjectedFailure.class,()->complete(g));assertEquals(0,receiptCount(id));assertEquals("IN_PROGRESS",match(g).getStatus());assertEquals(0,tx(()->rankRows.countBySport_Id(sport.getId())));assertTrue(history.getMyMatchHistory(user.getUsername(),0,10).isEmpty());
        reset(target);complete(g);close(id);assertEquals(8,rank(user,sport).getRatingPoints());
    }
    @Test void carryInAndCountersAreSeparatedAcrossTwoRealSeasons(){
        Long first=active();var g=game();start(g);complete(g);close(first);var second=lifecycle.createSeason(sport.getId(),2,prefix,END,END.plusSeconds(3600));lifecycle.activateSeason(second.id());
        var next=game();start(next);complete(next);assertEquals(24,rank(user,sport).getRatingPoints());assertEquals(1,rank(user,sport).getRankedMatches());clock.value.set(END.plusSeconds(3600));lifecycle.beginClosingSeason(second.id());lifecycle.finalizeSeason(second.id());assertEquals(12,rank(user,sport).getRatingPoints());assertEquals(16,queries.finalLeaderboard(first,0,10).getContent().get(0).rating());
    }
    @Test void twoSportsDoNotShareSeasonOrReset(){
        var a=sport;Long first=active();var ga=game();start(ga);complete(ga);sport=otherSport;Long second=active();var gb=game();start(gb);complete(gb);sport=a;close(first);assertEquals(8,rank(user,a).getRatingPoints());assertEquals(16,rank(user,otherSport).getRatingPoints());assertEquals(RankSeasonStatus.ACTIVE,state(second));
    }
    @Test void missingHistoryReceiptRankOrTamperedEloIsRejectedWithoutRepair(){
        Long id=active();var g=game();start(g);complete(g);clock.value.set(END);lifecycle.beginClosingSeason(id);
        tx(()->{em.createQuery("delete from MatchParticipant p where p.matchId=:id").setParameter("id",g.match.getId()).executeUpdate();return null;});assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(16,rank(user,sport).getRatingPoints());assertEquals(0,snapshotCount(id));
    }
    @Test void editedCurrentCountersOrUnprovenRankCannotBeFinalized(){
        Long id=active();var g=game();start(g);complete(g);tx(()->{rankRows.findByUser_IdAndSport_Id(user.getId(),sport.getId()).orElseThrow().setWins(5);return null;});clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(0,snapshotCount(id));
    }
    @Test void receiptPlayerListDetectsDeletedPlayerHistoryAndRank(){
        Long id=active();var g=game();start(g);complete(g);tx(()->{em.createQuery("delete from MatchParticipant p where p.user.id=:u").setParameter("u",g.b.getId()).executeUpdate();em.createQuery("delete from UserSportRank r where r.user.id=:u").setParameter("u",g.b.getId()).executeUpdate();return null;});assertThrows(ConflictException.class,()->ranks.getOrCreateRank(g.b.getId(),sport.getId()));clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));
    }
    @Test void mutableTournamentSportOrRankedCannotReclassifyStartedMatch(){
        Long id=active();var g=game();start(g);tx(()->{em.find(Match.class,g.match.getId()).getTournament().setRanked(false);return null;});assertThrows(ConflictException.class,()->complete(g));assertEquals(0,receiptCount(id));
        tx(()->{var t=em.find(Match.class,g.match.getId()).getTournament();t.setRanked(true);t.setSport(em.getReference(Sport.class,otherSport.getId()));return null;});assertThrows(ConflictException.class,()->complete(g));assertEquals(0,tx(()->rankRows.countBySport_Id(sport.getId())));
    }
    @Test void neverSeasonSportKeepsLegacyAndManagedSportNeverFallsBack(){
        var g=game();start(g);complete(g);assertNull(tx(()->em.find(Match.class,g.match.getId()).getRankSeason()));assertEquals(16,rank(user,sport).getRatingPoints());assertThrows(ConflictException.class,()->lifecycle.activateSeason(upcoming()));
        sport=otherSport;Long id=active();close(id);var pending=game();assertThrows(ConflictException.class,()->start(pending));
    }
    @Test void oneAdmissionInstantIsUsedEvenIfClockCrossesBoundaryDuringStart(){
        active();var g=game();var target=AopTestUtils.<SeasonMatchIntegration>getUltimateTargetObject(integration);
        var last=LocalDateTime.ofInstant(END.minusNanos(1000),ZoneOffset.UTC);doReturn(last,LocalDateTime.ofInstant(END,ZoneOffset.UTC)).when(target).now();start(g);assertEquals(last,match(g).getActualStartAt());
    }
    @Test void completeCommitsBeforeWaitingFinalizerCanSnapshotIt()throws Exception {
        Long id=active();var g=game();start(g);clock.value.set(END);lifecycle.beginClosingSeason(id);var inserted=new CountDownLatch(1);var release=new CountDownLatch(1);
        var target=AopTestUtils.<SeasonMatchIntegration>getUltimateTargetObject(integration);
        doAnswer(call->{call.callRealMethod();inserted.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Barrier timeout");return null;}).when(target).receipt(any(),any(),anyList(),anyList(),any());
        var pool=Executors.newFixedThreadPool(2);try{var result=pool.submit(()->{complete(g);return true;});assertTrue(inserted.await(5,TimeUnit.SECONDS));var started=new CountDownLatch(1);var finish=pool.submit(()->{started.countDown();return lifecycle.finalizeSeason(id);});assertTrue(started.await(5,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->finish.get(150,TimeUnit.MILLISECONDS));release.countDown();assertTrue(result.get(15,TimeUnit.SECONDS));assertFalse(finish.get(15,TimeUnit.SECONDS).alreadyFinalized());assertEquals(8,rank(user,sport).getRatingPoints());assertEquals(2,snapshotCount(id));}finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void missingReceiptCannotBeReplacedByProcessedFlags(){
        Long id=active();var g=game();start(g);complete(g);tx(()->{em.createQuery("delete from RankSeasonMatchResult r where r.match.id=:m").setParameter("m",g.match.getId()).executeUpdate();return null;});clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(16,rank(user,sport).getRatingPoints());
    }
    @Test void changedHistoryDeltaIsNotAcceptedEvenWhenCurrentRatingLooksCorrect(){
        Long id=active();var g=game();start(g);complete(g);tx(()->{em.createQuery("update MatchParticipant p set p.ratingChange=99 where p.matchId=:m and p.user.id=:u").setParameter("m",g.match.getId()).setParameter("u",user.getId()).executeUpdate();return null;});clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(0,snapshotCount(id));
    }
    @Test void unprovenCurrentSeasonRankIsNeverReset(){
        Long id=active();rank(user,sport,350,0,0,0);clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));assertEquals(350,rank(user,sport).getRatingPoints());
    }
    @Test void historyKeepsReceiptScoreAndStartSportWhileProvenanceRejectsDrift(){
        Long id=active();var g=game();start(g);complete(g);tx(()->{var m=em.find(Match.class,g.match.getId());m.setTeam1Score(99);m.getTournament().setSport(em.getReference(Sport.class,otherSport.getId()));return null;});var row=history.getMyMatchHistory(user.getUsername(),0,10,sport.getId(),null).getContent().get(0);assertEquals("11 - 7",row.getScore());clock.value.set(END);lifecycle.beginClosingSeason(id);assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));
    }
    @Test void missingCarryRankIsNotSilentlyRecreatedOnNextActivation(){
        Long id=active();var g=game();start(g);complete(g);close(id);tx(()->{em.createQuery("delete from UserSportRank r where r.sport.id=:s").setParameter("s",sport.getId()).executeUpdate();return null;});var next=lifecycle.createSeason(sport.getId(),2,prefix,END,END.plusSeconds(3600));assertThrows(ConflictException.class,()->lifecycle.activateSeason(next.id()));assertEquals(RankSeasonStatus.UPCOMING,state(next.id()));
    }
    @Test void receiptIdentityReplaysCompletionOrderWhenMatchIdsAndTimestampsDoNot(){
        Long id=active();var first=game();var second=game();start(first);start(second);complete(second);complete(first);
        assertEquals(List.of(second.match.getId(),first.match.getId()),tx(()->receiptRows.findBySeason_IdOrderByIdAsc(id).stream().map(r->r.getMatch().getId()).toList()));assertEquals(31,rank(user,sport).getRatingPoints());close(id);assertEquals(15,rank(user,sport).getRatingPoints());
    }
    @Test void startWaitingForSportSeesCommittedClosingAndCannotBind()throws Exception {
        Long id=active();var g=game();
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var started=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var closer=pool.submit(()->tx(()->{
                ranks.lockSport(sport.getId());held.countDown();
                try {if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Barrier timeout");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                lifecycle.beginClosingSeason(id);
                return null;
            }));
            assertTrue(held.await(5,TimeUnit.SECONDS));clock.value.set(END.minusNanos(1000));
            var admission=pool.submit(()->{started.countDown();return assertThrows(ConflictException.class,()->start(g));});
            assertTrue(started.await(5,TimeUnit.SECONDS));
            assertThrows(TimeoutException.class,()->admission.get(150,TimeUnit.MILLISECONDS));
            clock.value.set(END);release.countDown();
            closer.get(15,TimeUnit.SECONDS);admission.get(15,TimeUnit.SECONDS);
            assertEquals(RankSeasonStatus.CLOSING,state(id));
            assertNull(tx(()->em.find(Match.class,g.match.getId()).getRankSeason()));
            assertEquals("SCHEDULED",match(g).getStatus());
        } finally {release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void tournamentSportCannotBeChangedBetweenSchedulingAndStart(){
        active();var g=game();tx(()->{em.find(Match.class,g.match.getId()).getTournament().setSport(em.getReference(Sport.class,otherSport.getId()));return null;});assertThrows(ConflictException.class,()->start(g));assertNull(tx(()->em.find(Match.class,g.match.getId()).getRankSeason()));
    }

    @Test void missingSchedulingPolicyCannotRescheduleManagedMatchOrBindSeason(){
        Long id=active();var g=game();var before=match(g);authenticate();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("fixture","",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("MANAGE_TOURNAMENTS"))));
        var error=assertThrows(ConflictException.class,()->matchService.schedule(g.match.getId(),
            new com.sporthub.dto.request.MatchScheduleRequest(before.getCourt().getId(),
                before.getScheduledStartAt().plusMinutes(5),before.getScheduledEndAt().plusMinutes(5))));
        assertTrue(error.getMessage().contains("scheduling/booking occupancy integration is not available"));
        var after=match(g);
        assertEquals(before.getScheduledStartAt(),after.getScheduledStartAt());
        assertEquals(before.getScheduledEndAt(),after.getScheduledEndAt());
        assertEquals(before.getCourt().getId(),after.getCourt().getId());
        assertEquals("SCHEDULED",after.getStatus());assertNull(after.getRankSeason());
        assertNull(after.getActualStartAt());assertEquals(RankSeasonStatus.ACTIVE,state(id));
        assertEquals(0,receiptCount(id));assertEquals(0,snapshotCount(id));
    }

    @Test void unresolvedUnboundMatchStatesBlockFinalizeWithoutAutomaticRepair(){
        Long id=active();var g=game();var before=match(g);clock.value.set(END);lifecycle.beginClosingSeason(id);
        for(String status:List.of("CREATED","SCHEDULED","CANCELLED")){
            tx(()->{em.find(Match.class,g.match.getId()).setStatus(status);return null;});
            assertThrows(ConflictException.class,()->lifecycle.finalizeSeason(id));
            var unchanged=match(g);
            assertEquals(status,unchanged.getStatus());assertNull(unchanged.getRankSeason());
            assertNull(unchanged.getActualStartAt());assertNull(unchanged.getRatingProcessedAt());
            assertEquals(before.getScheduledStartAt(),unchanged.getScheduledStartAt());
            assertEquals(before.getScheduledEndAt(),unchanged.getScheduledEndAt());
            assertEquals(RankSeasonStatus.CLOSING,state(id));
            assertEquals(0,snapshotCount(id));assertEquals(0,receiptCount(id));
            assertEquals(0,tx(()->rankRows.countBySport_Id(sport.getId())));
        }
    }
}
