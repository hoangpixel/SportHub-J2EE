package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import io.github.cdimascio.dotenv.Dotenv;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt-in, no application startup/ddl-auto. Only sporthub_j2ee_testing; never creates its core schema. */
@EnabledIfSystemProperty(named="sporthub.season.mysql",matches="true")
class RankSeasonMysqlMigrationTest {
    String config(Dotenv dotenv,String key,String fallback) {
        String value=System.getProperty(key);if(value==null)value=System.getenv(key);if(value==null)value=dotenv.get(key);return value==null?fallback:value;
    }
    Connection open() throws Exception {
        var env=Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();
        String url=config(env,"spring.datasource.url",config(env,"SPRING_DATASOURCE_URL",config(env,"DB_URL","jdbc:mysql://localhost:3306/sporthub_j2ee_testing?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh")));
        assertTrue(url.startsWith("jdbc:mysql://"),"Refusing non-MySQL datasource");
        assertEquals("/sporthub_j2ee_testing",URI.create(url.substring(5)).getPath(),"Refusing any other database before connection");
        DriverManager.setLoginTimeout(5);
        var c=DriverManager.getConnection(url,config(env,"DB_USERNAME","root"),config(env,"DB_PASSWORD",""));
        try(var s=c.createStatement();var r=s.executeQuery("SELECT DATABASE()")){r.next();if(!"sporthub_j2ee_testing".equals(r.getString(1))){c.close();fail("Wrong database; no writes allowed");}}
        return c;
    }
    long number(Connection c,String sql)throws SQLException {try(var s=c.createStatement();var r=s.executeQuery(sql)){assertTrue(r.next());return r.getLong(1);}}
    List<String> migrate(Connection c)throws Exception {
        return SeasonMysqlScript.execute(c,Path.of("../docs/database/migrations/20261111_rank_seasons.sql"));
    }
    byte[] legacyDigest(Connection c)throws Exception {
        var hash=MessageDigest.getInstance("SHA-256");
        for(String table:List.of("user_sport_ranks","matches","match_participants"))try(var s=c.createStatement();var r=s.executeQuery("SELECT * FROM "+table+" ORDER BY id")){
            while(r.next())for(int i=1;i<=r.getMetaData().getColumnCount();i++)if(!r.getMetaData().getColumnName(i).equalsIgnoreCase("rank_season_id")){
                hash.update(Objects.toString(r.getObject(i),"<NULL>").getBytes(StandardCharsets.UTF_8));hash.update((byte)0);
            }
        }
        return hash.digest();
    }
    long insert(Connection c,String sql,Object... values)throws SQLException {
        try(var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);s.executeUpdate();try(var r=s.getGeneratedKeys()){assertTrue(r.next());return r.getLong(1);}}
    }
    void rejected(Connection c,String sql)throws SQLException {var e=assertThrows(SQLException.class,() -> {try(var s=c.createStatement()){s.executeUpdate(sql);}});assertTrue(e.getSQLState().startsWith("23")||e.getErrorCode()==3819,e.getSQLState());}
    @Test void liveGeneratedExpressionPreflightAcceptsMysqlMetadataEscapingReadOnly() throws Exception {
        try(var c=open()) {
            c.setReadOnly(true);
            assumeTrue(number(c,"SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND column_name='active_sport_id'")==1,
                "BLOCKED: Season generated column not available for metadata regression");
            String migration=Files.readString(Path.of("../docs/database/migrations/20261111_rank_seasons.sql"));
            int start=migration.indexOf("SELECT LOWER(REGEXP_REPLACE");
            assertTrue(start>=0);
            String query=migration.substring(start,migration.indexOf(';',start)).replace(" INTO v_expression", "");
            try(var s=c.createStatement();var r=s.executeQuery(query)) {
                assertTrue(r.next());
                assertEquals("casewhenstatusin'active','closing'thensport_idelsenullend",r.getString(1));
            }
            System.out.println("SEASON_MYSQL_METADATA_PASS: real migration normalization executed READ ONLY; no DDL/DML");
        }
    }
    @Test void migrationAndConstraintsPreserveLegacyWhenPrerequisitesAndBackupAreVerified() throws Exception {
        try(var c=open()){
            c.setReadOnly(true);
            long core=number(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('sports','users','matches','user_sport_ranks','match_participants') AND engine='InnoDB'");
            System.out.println("SEASON_MYSQL_READINESS coreInnoDBTables="+core+"/5; no DDL before prerequisite/backup gates");
            assumeTrue(core==5,"BLOCKED: core test schema is not prepared; no DDL/DML executed");
            assumeTrue(Boolean.getBoolean("sporthub.season.backupVerified")&&Boolean.getBoolean("sporthub.season.writersStopped"),"BLOCKED: require verified backup+restore and stopped writers");
            String evidence=System.getProperty("sporthub.season.backupEvidence","");
            assumeTrue(!evidence.isBlank()&&Files.isRegularFile(Path.of(evidence))&&Files.size(Path.of(evidence))>0,"BLOCKED: missing backup/restore evidence file");
            RankSeasonRestoreVerifier.verifiedEvidence(c,Path.of(evidence));
            var reviewed=RankSeasonSchemaAudit.compare(RankSeasonSchemaAudit.snapshot(c));
            assertTrue(reviewed.compatible,reviewed.errors.toString());
            String allDataBefore=RankSeasonSchemaAudit.dataSha(RankSeasonSchemaAudit.data(c,reviewed.actual));
            byte[] before=legacyDigest(c);c.setReadOnly(false);
            try(var s=c.createStatement()){s.execute("SET @sporthub_season_migration_confirm='SEASON_SCHEMA_BACKUP_VERIFIED'");}
            migrate(c);assertTrue(migrate(c).contains("ALREADY_APPLIED"));assertArrayEquals(before,legacyDigest(c));
            assertEquals(4,number(c,"SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND constraint_name IN('fk_rank_season_sport','fk_season_result_season','fk_season_result_user','fk_match_rank_season')"));
            String marker="SHSEASONP2_"+UUID.randomUUID().toString().replace("-","").substring(0,12);
            c.setAutoCommit(false);
            try {
                long a=insert(c,"INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),15)",marker+" A");
                long b=insert(c,"INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),15)",marker+" B");
                long user=insert(c,"INSERT INTO users(username,email,status) VALUES(?,?,'ACTIVE')",marker,marker+"@example.invalid");
                String seasonSql="INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,created_at,updated_at) VALUES(?,1,?,'2030-01-01','2030-02-01','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))";
                long season=insert(c,seasonSql,a,marker+" A1");insert(c,seasonSql,b,marker+" B1");
                rejected(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,created_at,updated_at) VALUES("+a+",1,'duplicate','2030-02-01','2030-03-01',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
                rejected(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,created_at,updated_at) VALUES("+a+",2,'live conflict','2030-02-01','2030-03-01','CLOSING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
                // Assertions hit real MySQL CHECK and FK enforcement, not just INFORMATION_SCHEMA.
                rejected(c,"UPDATE rank_seasons SET reset_ratio=0.25 WHERE id="+season);
                rejected(c,"UPDATE rank_seasons SET start_at=end_at WHERE id="+season);
                rejected(c,"UPDATE rank_seasons SET status='INVALID' WHERE id="+season);
                rejected(c,"UPDATE rank_seasons SET status='CLOSED' WHERE id="+season);
                rejected(c,"UPDATE rank_seasons SET version=-1 WHERE id="+season);
                rejected(c,"UPDATE rank_seasons SET sport_id=-1 WHERE id="+season);
                // CLOSING continues to hold the live slot; sport B is independent.
                try(var s=c.createStatement()){s.executeUpdate("UPDATE rank_seasons SET status='CLOSING' WHERE id="+season);}
                rejected(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,created_at,updated_at) VALUES("+a+",2,'active conflict','2030-02-01','2030-03-01','ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
                insert(c,"INSERT INTO user_season_rank_results(season_id,user_id,final_rating,final_tier,final_position,ranked_matches,wins,losses,draws,next_season_initial_rating,archived_at) VALUES(?,?,351,'GOLD',1,3,2,1,0,175,UTC_TIMESTAMP(6))",season,user);
                rejected(c,"INSERT INTO user_season_rank_results(season_id,user_id,final_rating,final_tier,final_position,next_season_initial_rating,archived_at) VALUES("+season+","+user+",350,'GOLD',1,175,UTC_TIMESTAMP(6))");
                rejected(c,"DELETE FROM rank_seasons WHERE id="+season);
                rejected(c,"UPDATE user_season_rank_results SET season_id=-1 WHERE season_id="+season);
                rejected(c,"UPDATE user_season_rank_results SET user_id=-1 WHERE season_id="+season);
                rejected(c,"UPDATE user_season_rank_results SET next_season_initial_rating=176 WHERE season_id="+season);
                rejected(c,"UPDATE user_season_rank_results SET ranked_matches=4 WHERE season_id="+season);
                rejected(c,"DELETE FROM users WHERE id="+user);
                long tournament=insert(c,"INSERT INTO tournaments(name,sport_id,created_by,start_date,end_date,auto_generate_bracket,bracket_type,break_duration_minutes,rank_eligibility_rule,is_ranked) VALUES(?,?,?,'2030-01-01','2030-02-01',false,'SINGLE_ELIMINATION',0,'NONE',false)",marker,a,user);
                long round=insert(c,"INSERT INTO tournament_rounds(tournament_id,round_number,name) VALUES(?,1,?)",tournament,marker);
                long match=insert(c,"INSERT INTO matches(tournament_id,round_id,match_number,rank_season_id) VALUES(?,?,1,NULL)",tournament,round);
                assertEquals(1,number(c,"SELECT COUNT(*) FROM matches WHERE id="+match+" AND rank_season_id IS NULL"));
                rejected(c,"UPDATE matches SET rank_season_id=-1 WHERE id="+match);
                try(var s=c.createStatement()){s.executeUpdate("UPDATE matches SET rank_season_id="+season+" WHERE id="+match);}
                assertEquals(season,number(c,"SELECT rank_season_id FROM matches WHERE id="+match));
                // Multiple non-live seasons for a sport must remain valid (generated unique key = NULL).
                insert(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,created_at,updated_at) VALUES(?,2,?,'2030-02-01','2030-03-01',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",a,marker+" A2");
                insert(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,closed_at,created_at,updated_at) VALUES(?,3,?,'2029-01-01','2029-02-01','CLOSED',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",a,marker+" A3");
                assertEquals(2,number(c,"SELECT COUNT(*) FROM rank_seasons WHERE sport_id="+a+" AND active_sport_id IS NULL"));
            } finally {c.rollback();c.setAutoCommit(true);}
            assertArrayEquals(before,legacyDigest(c));
            assertEquals(0,number(c,"SELECT COUNT(*) FROM sports WHERE name IN('"+marker+" A','"+marker+" B')"));
            assertEquals(allDataBefore,RankSeasonSchemaAudit.dataSha(RankSeasonSchemaAudit.data(c,RankSeasonSchemaAudit.snapshot(c))));
            System.out.println("SEASON_MYSQL_VERIFIED real v1 preflight/rerun, UNIQUE sport/number + ACTIVE/CLOSING + snapshot, CHECK ratio/date/status/version/counters/floor, all four Season FKs including Match DML, NULL Match binding, rollback; all 26 table data digests preserved");
        }
    }
}
