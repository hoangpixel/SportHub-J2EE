package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthub.service.RankSeasonSchemaAudit.*;
import io.github.cdimascio.dotenv.Dotenv;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.*;

@EnabledIfSystemProperty(named="sporthub.season.match.mysql",matches="true")
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=validate","spring.jpa.show-sql=false","spring.jpa.properties.hibernate.jdbc.time_zone=UTC","logging.level.root=WARN","logging.level.org.hibernate.SQL=OFF"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Import({RankSeasonService.class,RankSeasonQueryService.class,SeasonSnapshotWriter.class,RankService.class,EloService.class,MatchLifecycleService.class,MatchHistoryService.class,ProductionSeasonRankProvenance.class,SeasonMatchIntegration.class,SeasonMatchIntegrationContract.TimeConfiguration.class})
@EnableMethodSecurity @Transactional(propagation=Propagation.NOT_SUPPORTED)
class SeasonMatchIntegrationMysqlTest extends SeasonMatchIntegrationContract {
    @MockBean TournamentRosterGateway roster;
    @org.springframework.beans.factory.annotation.Autowired javax.sql.DataSource dataSource;
    static String beforeData,beforeShape;
    @DynamicPropertySource static void connection(DynamicPropertyRegistry properties)throws Exception {
        assertTrue(Boolean.getBoolean("sporthub.season.backupVerified"),"BLOCKED: backup/restore opt-in required");
        try(var c=openSource()){
            SeasonMatchMysqlSchema.writers(c);c.setReadOnly(true);SeasonMatchMysqlSchema.verified(c);var snapshot=snapshot(c);beforeData=dataSha(data(c,snapshot));beforeShape=shapeSha(snapshot,true);
            var env=Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();var cfg=new RankSeasonMysqlMigrationTest();String url=c.getMetaData().getURL();
            properties.add("spring.datasource.url",()->url);properties.add("spring.datasource.username",()->cfg.config(env,"DB_USERNAME","root"));properties.add("spring.datasource.password",()->cfg.config(env,"DB_PASSWORD",""));properties.add("spring.datasource.driver-class-name",()->"com.mysql.cj.jdbc.Driver");
            System.out.println("SEASON_3B1_MYSQL_PREFLIGHT PASS actual 27-table restore + marker/types/FKs/indexes/CHECK + writer isolation; validate-only");
        }
    }
    @Test void mysqlEnforcesReceiptUniqueScoreCheckAndNewForeignKeys(){
        Long id=active();var g=game();start(g);complete(g);
        databaseReject(1062,()->tx(()->{em.createNativeQuery("INSERT INTO rank_season_match_results(match_id,season_id,team1_tournament_team_id,team2_tournament_team_id,team1_score,team2_score,team1_player_ids,team2_player_ids,recorded_at) SELECT match_id,season_id,team1_tournament_team_id,team2_tournament_team_id,team1_score,team2_score,team1_player_ids,team2_player_ids,recorded_at FROM rank_season_match_results WHERE match_id=:m").setParameter("m",g.match().getId()).executeUpdate();return null;}));
        databaseReject(3819,()->tx(()->{em.createNativeQuery("UPDATE rank_season_match_results SET team1_score=team2_score WHERE match_id=:m").setParameter("m",g.match().getId()).executeUpdate();return null;}));
        databaseReject(1452,()->tx(()->{em.createNativeQuery("UPDATE user_sport_ranks SET rank_season_id=-1 WHERE user_id=:u AND sport_id=:s").setParameter("u",user.getId()).setParameter("s",sport.getId()).executeUpdate();return null;}));
        databaseReject(1452,()->tx(()->{em.createNativeQuery("UPDATE matches SET start_sport_id=-1 WHERE id=:m").setParameter("m",g.match().getId()).executeUpdate();return null;}));
        for(String column:List.of("match_id","season_id","team1_tournament_team_id","team2_tournament_team_id"))databaseReject(1452,()->tx(()->{em.createNativeQuery("UPDATE rank_season_match_results SET "+column+"=-1 WHERE match_id=:m").setParameter("m",g.match().getId()).executeUpdate();return null;}));
        assertEquals(16,rank(user,sport).getRatingPoints());assertEquals(1,receiptCount(id));close(id);
    }
    void databaseReject(int code,Runnable action){var error=assertThrows(RuntimeException.class,action::run);Throwable cause=error;while(cause!=null&&!(cause instanceof java.sql.SQLException))cause=cause.getCause();assertInstanceOf(java.sql.SQLException.class,cause);assertEquals(code,((java.sql.SQLException)cause).getErrorCode());}
    @Test void realJdbcRosterDependencyFailsClosedWithoutInventingDatSchema(){
        Long id=active();var g=game();start(g);var real=new JdbcTournamentRosterGateway(new org.springframework.jdbc.core.JdbcTemplate(dataSource));
        org.mockito.Mockito.when(roster.rosterUserIds(org.mockito.ArgumentMatchers.anyLong())).thenAnswer(call->real.rosterUserIds(call.getArgument(0)));
        assertThrows(com.sporthub.exception.ConflictException.class,()->complete(g));assertEquals("IN_PROGRESS",match(g).getStatus());assertEquals(0,receiptCount(id));assertEquals(0,tx(()->rankRows.countBySport_Id(sport.getId())));
    }
    @Test void actualResultAndReplayUseReadCommitted(){
        Long id=active();var g=game();start(g);var target=org.springframework.test.util.AopTestUtils.<SeasonMatchIntegration>getUltimateTargetObject(integration);
        org.mockito.Mockito.doAnswer(call->{assertEquals("READ-COMMITTED",em.createNativeQuery("SELECT @@transaction_isolation").getSingleResult());return call.callRealMethod();}).when(target).receipt(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyList(),org.mockito.ArgumentMatchers.anyList(),org.mockito.ArgumentMatchers.any());complete(g);close(id);
    }
    @AfterAll static void preserved()throws Exception {
        if(beforeData==null)return;try(var c=openSource()){c.setReadOnly(true);SeasonMatchMysqlSchema.verified(c);var snapshot=snapshot(c);var rows=data(c,snapshot);assertEquals(beforeData,dataSha(rows));assertEquals(beforeShape,shapeSha(snapshot,true));write(SeasonMatchMysqlSchema.DIR.resolve("mysql-data-after.json"),rows);write(SeasonMatchMysqlSchema.DIR.resolve("mysql-preservation.json"),Map.of("passed",true,"tables",27,"beforeDataSha256",beforeData,"afterDataSha256",dataSha(rows),"shapeSha256",beforeShape));System.out.println("SEASON_3B1_MYSQL_PRESERVATION PASS all 27 table digests unchanged; exact fixture IDs cleaned");}
    }
}
