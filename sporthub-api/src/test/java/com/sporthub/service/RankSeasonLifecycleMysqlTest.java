package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthub.service.RankSeasonSchemaAudit.*;
import io.github.cdimascio.dotenv.Dotenv;
import java.nio.file.*;
import java.sql.*;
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

/** Same service/rollback/race contract as H2, on MySQL with validate-only and explicit owner gates. */
@EnabledIfSystemProperty(named="sporthub.season.lifecycle.mysql",matches="true")
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=validate","spring.jpa.show-sql=false","spring.jpa.properties.hibernate.jdbc.time_zone=UTC","logging.level.root=WARN","logging.level.org.hibernate.SQL=OFF"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Import({RankSeasonService.class,RankSeasonQueryService.class,SeasonSnapshotWriter.class,RankService.class,EloService.class,MatchLifecycleService.class,MatchHistoryService.class,RankSeasonLifecycleTestSupport.FixtureConfiguration.class})
@EnableMethodSecurity
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class RankSeasonLifecycleMysqlTest extends RankSeasonLifecycleContract {
    @MockBean TournamentRosterGateway rosters;
    @Test void realLifecycleTransactionUsesReadCommitted(){
        Long id=closing();rank(user,sport,351,1,0,0);
        org.mockito.Mockito.doAnswer(call->{assertEquals("READ-COMMITTED",em.createNativeQuery("SELECT @@transaction_isolation").getSingleResult());return call.callRealMethod();}).when(writerTarget()).append(org.mockito.ArgumentMatchers.any());
        lifecycle.finalizeSeason(id);assertEquals(175,rank(user,sport).getRatingPoints());
    }
    static String dataBefore,shapeBefore,fingerprintBefore;
    static final Path EVIDENCE_DIR=ROOT.resolve(".audit-local/rank-seasons-phase3a");
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry properties)throws Exception {
        assertTrue(Boolean.getBoolean("sporthub.season.backupVerified")&&Boolean.getBoolean("sporthub.season.writersStopped"),"BLOCKED: verified restore and stopped writers must be explicitly confirmed");
        try(var c=openSource()){
            c.setReadOnly(true);assertDatabase(c,TEST);
            RankSeasonRestoreVerifier.verifiedEvidence(c,Path.of(System.getProperty("sporthub.season.backupEvidence","../.audit-local/rank-seasons-phase25/restore-evidence.json")));
            var report=inspect(c,EVIDENCE_DIR,"mysql-before");assertTrue(report.compatible,report.errors.toString());
            for(String table:List.of("rank_seasons","user_season_rank_results"))assertEquals(ADOPTED,report.actual.tables.get(table).comment,"BLOCKED: reviewed adoption required");
            assertEquals("0",value(c,"SELECT COUNT(*) FROM information_schema.processlist WHERE db=DATABASE() AND id<>CONNECTION_ID() AND command<>'Sleep'"),"BLOCKED: another active connection");
            assertEquals("0",value(c,"SELECT COUNT(*) FROM information_schema.innodb_trx t JOIN information_schema.processlist p ON p.id=t.trx_mysql_thread_id WHERE p.db=DATABASE() AND p.id<>CONNECTION_ID()"),"BLOCKED: another open transaction");
            var receipt=JSON.readTree((report.actual.tables.containsKey(SeasonMatchMysqlSchema.TABLE)?SeasonMatchMysqlSchema.RECEIPT:OUT.resolve("adoption-receipt.json")).toFile());fingerprintBefore=fingerprint(c);assertEquals(receipt.path(report.actual.tables.containsKey(SeasonMatchMysqlSchema.TABLE)?"afterFingerprint":"schemaAttestationSha256").asText(),fingerprintBefore,"BLOCKED: definition drift");
            var baseline=data(c,report.actual);dataBefore=dataSha(baseline);shapeBefore=shapeSha(report.actual,true);write(EVIDENCE_DIR.resolve("mysql-data-before.json"),baseline);
            var env=Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();var config=new RankSeasonMysqlMigrationTest();String url=c.getMetaData().getURL();
            properties.add("spring.datasource.url",()->url);properties.add("spring.datasource.username",()->config.config(env,"DB_USERNAME","root"));properties.add("spring.datasource.password",()->config.config(env,"DB_PASSWORD",""));properties.add("spring.datasource.driver-class-name",()->"com.mysql.cj.jdbc.Driver");
            System.out.println("SEASON_3A_MYSQL_PREFLIGHT PASS test schema/adoption/restore/digest/writers; validate-only, fixture scope only");
        }
    }
    @AfterAll static void preserveOriginalDatabase()throws Exception {
        if(dataBefore==null)return;
        try(var c=openSource()){
            c.setReadOnly(true);var current=snapshot(c);var after=data(c,current);write(EVIDENCE_DIR.resolve("mysql-data-after.json"),after);
            assertEquals(dataBefore,dataSha(after),"Original data or fixture cleanup differs");assertEquals(shapeBefore,shapeSha(current,true));assertEquals(fingerprintBefore,fingerprint(c));
            write(EVIDENCE_DIR.resolve("mysql-preservation.json"),Map.of("passed",true,"beforeDataSha256",dataBefore,"afterDataSha256",dataSha(after),"shapeSha256",shapeBefore,"schemaAttestationSha256",fingerprintBefore));
            System.out.println("SEASON_3A_MYSQL_PRESERVATION PASS all "+current.tables.size()+" tables unchanged after committed fixture tests + exact-ID cleanup; no DDL");
        }
    }
}
