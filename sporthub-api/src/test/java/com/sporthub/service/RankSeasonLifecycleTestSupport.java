package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

/** Shared REAL repository/transaction tests; concrete subclasses select H2 or opted-in MySQL. */
abstract class RankSeasonLifecycleTestSupport {
    static final Instant START=Instant.parse("2030-01-01T00:00:00Z"), END=START.plusSeconds(3600);
    @Autowired RankSeasonService lifecycle;
    @Autowired RankSeasonQueryService queries;
    @Autowired RankService ranks;
    @Autowired EloService elo;
    @Autowired RankSeasonRepository seasons;
    @Autowired UserSportRankRepository rankRows;
    @Autowired UserSeasonRankResultRepository results;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @Autowired MutableClock clock;
    @Autowired(required=false) FixtureProvenance provenance;
    @Autowired MatchLifecycleService matchService;
    @Autowired MatchHistoryService history;
    @SpyBean(proxyTargetAware=true) SeasonSnapshotWriter writer;
    final Set<Long> ownedSports=new LinkedHashSet<>(),ownedUsers=new LinkedHashSet<>(),ownedTournaments=new LinkedHashSet<>(),ownedTeams=new LinkedHashSet<>(),ownedCourts=new LinkedHashSet<>(),ownedVenues=new LinkedHashSet<>();
    String prefix;Sport sport,otherSport;User user;

    @TestConfiguration static class FixtureConfiguration {
        @Bean MutableClock seasonTestClock(){return new MutableClock();}
        @Bean FixtureProvenance fixtureRankProvenance(){return new FixtureProvenance();}
    }
    static class MutableClock extends Clock {
        final AtomicReference<Instant> value=new AtomicReference<>(START);
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return Clock.fixed(instant(),zone);}
        public Instant instant(){return value.get();}
    }
    /** Explicit fixture-only ownership proof. NEVER a production implementation or a bypass flag. */
    static class FixtureProvenance implements SeasonRankProvenance {
        final Set<Long> sports=ConcurrentHashMap.newKeySet();
        public void verify(RankSeason s,List<UserSportRank> rows,Operation op){
            if(!sports.contains(s.getSport().getId()))throw new IllegalStateException("Not an owned fixture sport");
            for(var r:rows)if(!r.getSport().getId().equals(s.getSport().getId()))throw new IllegalStateException("Fixture sport mismatch");
        }
    }
    <T> T tx(Supplier<T> work) {
        var template=new TransactionTemplate(manager);template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template.execute(status->work.get());
    }
    @BeforeEach void fixture() {
        prefix="SHSEASON3A_"+UUID.randomUUID().toString().replace("-","").substring(0,12);
        clock.value.set(START);sport=newSport();otherSport=newSport();user=newUser();
    }
    Sport newSport(){return tx(()->{var s=new Sport();s.setName(prefix+" "+ownedSports.size());s.setDefaultMatchDurationMinutes(15);em.persist(s);ownedSports.add(s.getId());if(provenance!=null)provenance.sports.add(s.getId());return s;});}
    User newUser(){return tx(()->{var u=new User();u.setUsername(prefix+"_"+ownedUsers.size());u.setEmail(u.getUsername()+"@example.invalid");em.persist(u);ownedUsers.add(u.getId());return u;});}
    Long upcoming(){return lifecycle.createSeason(sport.getId(),1,prefix,START,END).id();}
    Long active(){Long id=upcoming();lifecycle.activateSeason(id);return id;}
    Long closing(){Long id=active();clock.value.set(END);lifecycle.beginClosingSeason(id);return id;}
    void rank(User u,Sport s,int points,int wins,int losses,int draws){tx(()->{var r=ranks.lockOrCreate(u.getId(),s.getId());r.setRatingPoints(points);r.setRankTier(elo.tier(points));r.setRankedMatches(wins+losses+draws);r.setWins(wins);r.setLosses(losses);r.setDraws(draws);return null;});}
    UserSportRank rank(User u,Sport s){return tx(()->rankRows.findByUser_IdAndSport_Id(u.getId(),s.getId()).orElseThrow());}
    RankSeasonStatus state(Long id){return tx(()->seasons.findById(id).orElseThrow().getStatus());}
    long snapshotCount(Long id){return tx(()->results.countBySeason_Id(id));}
    Match newMatch(Long season,String status,boolean processed){return tx(()->{
        var t=new Tournament();t.setName(prefix);t.setSport(em.getReference(Sport.class,sport.getId()));t.setCreatedBy(em.getReference(User.class,user.getId()));t.setStartDate(LocalDate.of(2030,1,1));t.setEndDate(LocalDate.of(2030,1,2));em.persist(t);ownedTournaments.add(t.getId());
        var r=new TournamentRound();r.setTournament(t);r.setName(prefix);r.setRoundNumber(1);em.persist(r);
        var m=new Match();m.setTournament(t);m.setRound(r);m.setMatchNumber(1);m.setStatus(status);if(season!=null)m.setRankSeason(em.getReference(RankSeason.class,season));
        if(processed){m.setResultEnteredAt(LocalDateTime.ofInstant(END,ZoneOffset.UTC));m.setRatingProcessedAt(m.getResultEnteredAt());}em.persist(m);return m;
    });}
    void authenticate(){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("fixture", "",List.of(new SimpleGrantedAuthority("MANAGE_MATCHES"))));}
    void historyFixture(Match match){var opponent=newUser();tx(()->{
        var m=em.find(Match.class,match.getId());var teams=new ArrayList<TournamentTeam>();
        for(var player:List.of(user,opponent)){var t=new Team();t.setName(player.getUsername());t.setSport(m.getTournament().getSport());t.setOwnerUser(em.getReference(User.class,player.getId()));em.persist(t);ownedTeams.add(t.getId());var tt=new TournamentTeam();tt.setTeam(t);tt.setTournament(m.getTournament());tt.setRegistrationStatus("APPROVED");em.persist(tt);teams.add(tt);}
        m.setTeam1TournamentTeam(teams.get(0));m.setTeam2TournamentTeam(teams.get(1));m.setTeam1Score(11);m.setTeam2Score(7);m.setActualEndAt(LocalDateTime.ofInstant(END,ZoneOffset.UTC));
        history.recordParticipant(new com.sporthub.dto.request.RecordMatchParticipantRequest(m.getId(),user.getId(),teams.get(0).getId(),com.sporthub.enums.MatchResult.WIN,335,16,351,"GOLD","GOLD"));return null;
    });}
    @AfterEach void cleanFixture(){
        // Exact owned IDs and FK order; no prefix-only wildcard cleanup and no existing Rank reset.
        tx(()->{
            for(Long id:ownedTournaments){em.createQuery("delete from RankSeasonMatchResult e where e.match.tournament.id=:t").setParameter("t",id).executeUpdate();em.createQuery("delete from MatchParticipant p where p.matchId in (select m.id from Match m where m.tournament.id=:t)").setParameter("t",id).executeUpdate();em.createQuery("delete from Match m where m.tournament.id=:t").setParameter("t",id).executeUpdate();em.createQuery("delete from TournamentTeam t where t.tournament.id=:t").setParameter("t",id).executeUpdate();em.createQuery("delete from TournamentRound r where r.tournament.id=:t").setParameter("t",id).executeUpdate();em.createQuery("delete from Tournament t where t.id=:t").setParameter("t",id).executeUpdate();}
            for(Long id:ownedTeams)em.createQuery("delete from Team t where t.id=:id").setParameter("id",id).executeUpdate();
            for(Long id:ownedCourts)em.createQuery("delete from Court c where c.id=:id").setParameter("id",id).executeUpdate();
            for(Long id:ownedVenues)em.createQuery("delete from Venue v where v.id=:id").setParameter("id",id).executeUpdate();
            for(Long id:ownedSports){em.createQuery("delete from UserSeasonRankResult r where r.season.id in (select s.id from RankSeason s where s.sport.id=:sport)").setParameter("sport",id).executeUpdate();em.createQuery("delete from UserSportRank r where r.sport.id=:sport").setParameter("sport",id).executeUpdate();em.createQuery("delete from RankSeason s where s.sport.id=:sport").setParameter("sport",id).executeUpdate();em.createQuery("delete from Sport s where s.id=:sport").setParameter("sport",id).executeUpdate();if(provenance!=null)provenance.sports.remove(id);}
            for(Long id:ownedUsers)em.createQuery("delete from User u where u.id=:id").setParameter("id",id).executeUpdate();return null;
        });SecurityContextHolder.clearContext();
    }
    static class InjectedFailure extends RuntimeException {}
    SeasonSnapshotWriter writerTarget(){return org.springframework.test.util.AopTestUtils.getUltimateTargetObject(writer);}
    void failAfterSecondInsert(){var inserts=new AtomicInteger();doAnswer(call->{call.callRealMethod();if(inserts.incrementAndGet()==2)throw new InjectedFailure();return null;}).when(writerTarget()).append(any());}
    <T> List<T> concurrently(Callable<T> first,Callable<T> second)throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var a=pool.submit(()->{start.await();return first.call();});var b=pool.submit(()->{start.await();return second.call();});start.countDown();return List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));}finally{pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
}
