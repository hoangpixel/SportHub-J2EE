package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false", "logging.level.root=WARN", "logging.level.org.hibernate.SQL=OFF"}, showSql=false)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class RankSeasonJpaTest {
    @Autowired EntityManager em;
    @Autowired RankSeasonRepository seasons;
    @Autowired UserSeasonRankResultRepository results;
    @Autowired PlatformTransactionManager manager;
    @Autowired DataSource dataSource;
    Sport a,b; User user;
    static final LocalDateTime START=LocalDateTime.of(2030,1,1,0,0);
    <T> T tx(java.util.function.Supplier<T> work) { return new TransactionTemplate(manager).execute(s -> work.get()); }
    RankSeason definition(Sport sport,int number,RankSeasonStatus status) {
        RankSeason s=new RankSeason(); s.setSport(sport); s.setSeasonNumber(number); s.setName("SHSEASONP2 Definition "+number);
        s.setStartAt(START.plusDays(number)); s.setEndAt(START.plusDays(number+1)); s.setStatus(status);
        if(status==RankSeasonStatus.CLOSED) s.setClosedAt(s.getEndAt());
        return s;
    }
    void constraint(Runnable action,String state) {
        RuntimeException error=assertThrows(RuntimeException.class,action::run);
        Throwable cause=error;
        while(cause!=null && !(cause instanceof SQLException)) cause=cause.getCause();
        assertInstanceOf(SQLException.class,cause,error.toString()); assertEquals(state,((SQLException)cause).getSQLState());
    }
    @BeforeEach void setup() {
        tx(() -> { a=sport(); b=sport(); user=new User(); user.setUsername("season"+UUID.randomUUID().toString().replace("-","")); user.setEmail(user.getUsername()+"@example.invalid"); em.persist(user); return null; });
    }
    Sport sport() { Sport s=new Sport(); s.setName("SHSEASONP2 "+UUID.randomUUID()); s.setDefaultMatchDurationMinutes(15); em.persist(s); return s; }

    @Test void seasonsAreIndependentPerSportAndDefaultsPersist() {
        tx(() -> { seasons.saveAndFlush(definition(a,1,RankSeasonStatus.ACTIVE)); seasons.saveAndFlush(definition(b,1,RankSeasonStatus.ACTIVE)); em.clear();
            var s=seasons.findBySport_IdAndSeasonNumber(a.getId(),1).orElseThrow();
            assertEquals(a.getId(),s.getActiveSportId()); assertEquals(new BigDecimal("0.50"),s.getResetRatio()); assertNotNull(s.getCreatedAt());
            assertEquals(1,seasons.findBySport_IdAndStatusIn(b.getId(),List.of(RankSeasonStatus.ACTIVE,RankSeasonStatus.CLOSING)).size()); return null; });
    }
    @Test void duplicateSeasonNumberIsRejected() {
        tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.UPCOMING)));
        constraint(() -> tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.UPCOMING))),"23505");
    }
    @Test void oneActiveOrClosingSeasonPerSportIsDatabaseEnforced() {
        tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.ACTIVE)));
        constraint(() -> tx(() -> seasons.saveAndFlush(definition(a,2,RankSeasonStatus.CLOSING))),"23505");
        constraint(() -> tx(() -> seasons.saveAndFlush(definition(a,3,RankSeasonStatus.ACTIVE))),"23505");
        tx(() -> { var up=seasons.saveAndFlush(definition(a,4,RankSeasonStatus.UPCOMING)); em.clear(); assertNull(seasons.findById(up.getId()).orElseThrow().getActiveSportId()); return null; });
    }
    @Test void invalidDatesAndRatioAreRejectedWithoutTouchingRanks() {
        constraint(() -> tx(() -> { var s=definition(a,1,RankSeasonStatus.UPCOMING); s.setEndAt(s.getStartAt()); return seasons.saveAndFlush(s); }),"23513");
        constraint(() -> tx(() -> { var s=definition(a,2,RankSeasonStatus.UPCOMING); s.setResetRatio(new BigDecimal("0.25")); return seasons.saveAndFlush(s); }),"23513");
        constraint(() -> tx(() -> { var s=definition(a,3,RankSeasonStatus.CLOSED); s.setClosedAt(null); return seasons.saveAndFlush(s); }),"23513");
    }
    @Test void overlapQueryUsesHalfOpenIntervalsAndExclusion() {
        var first=tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.UPCOMING)));
        tx(() -> { seasons.lockSport(a.getId()).orElseThrow();
            assertEquals(1,seasons.findOverlappingForUpdate(a.getId(),START.plusDays(1).plusHours(1),START.plusDays(3),null).size());
            assertTrue(seasons.findOverlappingForUpdate(a.getId(),START.plusDays(2),START.plusDays(3),null).isEmpty());
            assertTrue(seasons.findOverlappingForUpdate(a.getId(),START,START.plusDays(3),first.getId()).isEmpty());
            assertTrue(seasons.findOverlappingForUpdate(b.getId(),START,START.plusDays(3),null).isEmpty()); return null; });
    }
    @Test void sportLockSerializesConcurrentDefinitionChecks() throws Exception {
        var start=new CountDownLatch(1); var pool=Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> jobs=new ArrayList<>();
            for(int i=1;i<=2;i++){ final int number=i; jobs.add(pool.submit(() -> { start.await(); return tx(() -> {
                seasons.lockSport(a.getId()).orElseThrow();
                if(!seasons.findOverlappingForUpdate(a.getId(),START,START.plusDays(1),null).isEmpty())return false;
                var s=definition(a,number,RankSeasonStatus.UPCOMING); s.setStartAt(START);s.setEndAt(START.plusDays(1));seasons.saveAndFlush(s);return true;
            }); })); }
            start.countDown(); int accepted=0; for(var f:jobs)if(f.get(10,TimeUnit.SECONDS))accepted++;
            assertEquals(1,accepted); assertEquals(1,seasons.findBySport_IdOrderBySeasonNumberDesc(a.getId()).size());
        } finally { pool.shutdownNow(); }
    }
    @Test void snapshotUniqueAndHalfResetChecksAreDatabaseEnforced() {
        var season=tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.CLOSED)));
        tx(() -> { em.persist(new UserSeasonRankResult(season,user,351,"GOLD",1,3,2,1,0,175)); em.flush(); return null; });
        constraint(() -> tx(() -> { em.persist(new UserSeasonRankResult(season,user,351,"GOLD",1,3,2,1,0,175)); em.flush();return null; }),"23505");
        var other=tx(() -> seasons.saveAndFlush(definition(b,1,RankSeasonStatus.CLOSED)));
        constraint(() -> tx(() -> { em.persist(new UserSeasonRankResult(other,user,351,"GOLD",1,3,2,1,0,176)); em.flush();return null; }),"23513");
    }
    @Test void zeroAndEvenRatingsCanBeArchivedWithoutResettingAnyRank() {
        var first=tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.CLOSED)));
        var second=tx(() -> seasons.saveAndFlush(definition(b,1,RankSeasonStatus.CLOSED)));
        tx(() -> { em.persist(new UserSeasonRankResult(first,user,0,"IRON",1,0,0,0,0,0)); em.persist(new UserSeasonRankResult(second,user,350,"GOLD",1,0,0,0,0,175));em.flush();return null; });
        assertEquals(175,results.findBySeason_IdAndUser_Id(second.getId(),user.getId()).orElseThrow().getNextSeasonInitialRating());
    }
    @Test void snapshotRemainsUnchangedWhenCurrentRankChangesAndOrmMutationIsIgnored() {
        var season=tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.CLOSED)));
        tx(() -> { em.persist(new UserSeasonRankResult(season,user,351,"GOLD",1,0,0,0,0,175)); var r=new UserSportRank(); r.setUser(user);r.setSport(a);r.setRatingPoints(351);r.setRankTier("GOLD");em.persist(r);em.flush();return null; });
        tx(() -> { var archived=results.findBySeason_IdAndUser_Id(season.getId(),user.getId()).orElseThrow(); ReflectionTestUtils.setField(archived,"finalRating",999);
            em.createQuery("update UserSportRank r set r.ratingPoints=900,r.rankTier='CHALLENGER' where r.user.id=:u and r.sport.id=:s").setParameter("u",user.getId()).setParameter("s",a.getId()).executeUpdate();em.flush();em.clear();
            assertEquals(351,results.findBySeason_IdAndUser_Id(season.getId(),user.getId()).orElseThrow().getFinalRating());return null; });
    }
    @Test void foreignKeysProtectSportAndArchivedParents() {
        var season=tx(() -> seasons.saveAndFlush(definition(a,1,RankSeasonStatus.CLOSED)));
        tx(() -> { em.persist(new UserSeasonRankResult(season,user,0,"IRON",1,0,0,0,0,0));em.flush();return null; });
        constraint(() -> tx(() -> { em.createNativeQuery("delete from rank_seasons where id=:id").setParameter("id",season.getId()).executeUpdate();return null; }),"23503");
        constraint(() -> tx(() -> { em.createNativeQuery("delete from sports where id=:id").setParameter("id",a.getId()).executeUpdate();return null; }),"23503");
    }
    @Test void failingDmlTransactionRollsBackDefinitions() {
        assertThrows(IllegalStateException.class,() -> tx(() -> { seasons.saveAndFlush(definition(a,1,RankSeasonStatus.UPCOMING));throw new IllegalStateException("Simulated failure"); }));
        assertTrue(seasons.findBySport_IdOrderBySeasonNumberDesc(a.getId()).isEmpty());
    }
    @Test void jpaSchemaValidationMatchesGeneratedH2Schema() {
        var validator=new LocalContainerEntityManagerFactoryBean();validator.setDataSource(dataSource);validator.setPackagesToScan("com.sporthub.entity");validator.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        validator.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy","hibernate.show_sql","false"));
        try { validator.afterPropertiesSet(); assertNotNull(validator.getObject()); } finally { validator.destroy(); }
    }
}
