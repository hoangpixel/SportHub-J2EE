package com.sporthub.config;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;
/** Parked source pin + future schema verifier; never loads a migration engine or enables runtime writes. */
public final class TournamentLocationCandidate {
    public static final String SCRIPT="V7__tournament_default_courts.sql";
    public static final String SHA256="d85cb6231409a4f006202d34aa7410c145e7c6c3c4c3ddb9b59206ca503f7fe6";
    private TournamentLocationCandidate(){}
    public static String source(){try(var in=new ClassPathResource("db/review/tournament-management/"+SCRIPT).getInputStream()){String sql=new String(in.readAllBytes(),StandardCharsets.UTF_8);require(SHA256.equals(MembershipMigrationManifest.sha(sql.replace("\r\n","\n").getBytes(StandardCharsets.UTF_8))));return sql;}catch(Exception failure){throw new IllegalStateException("V7 candidate source rejected");}}
    /** Candidate-only verification: future rollout must first extend the exact shared history/approval guards. */
    static void verifyMetadata(Function<String,List<Map<String,Object>>> query){
        String sql=source();var history=query.apply("SELECT script,checksum,success FROM flyway_schema_history WHERE version='7'");
        require(history.size()==1&&SCRIPT.equals(text(history.getFirst(),"script"))&&number(history.getFirst(),"checksum")==MembershipMigrationManifest.checksum(SCRIPT,sql)&&number(history.getFirst(),"success")==1);
        var tables=query.apply("SELECT ENGINE,TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts'");require(tables.size()==1&&"InnoDB".equals(text(tables.getFirst(),"ENGINE"))&&"utf8mb4_0900_ai_ci".equals(text(tables.getFirst(),"TABLE_COLLATION")));
        var columns=query.apply("SELECT COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_default_courts'");require(columns.size()==4&&columns.stream().map(r->text(r,"COLUMN_NAME")).collect(java.util.stream.Collectors.toSet()).equals(Set.of("tournament_id","venue_id","sport_id","court_id"))&&columns.stream().allMatch(r->"bigint".equals(text(r,"COLUMN_TYPE"))&&"NO".equals(text(r,"IS_NULLABLE"))));
        var keys=query.apply("SELECT TABLE_NAME,INDEX_NAME,COLUMN_NAME,SUB_PART FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND NON_UNIQUE=0 AND TABLE_NAME IN ('tournaments','courts','tournament_default_courts') ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX");
        key(keys,"tournaments","uk_tournament_location_identity",List.of("id","venue_id","sport_id"));key(keys,"courts","uk_court_location_identity",List.of("id","venue_id","sport_id"));key(keys,"tournament_default_courts","PRIMARY",List.of("tournament_id"));require(keys.stream().filter(r->"tournament_default_courts".equals(text(r,"TABLE_NAME"))).count()==1);
        var fks=query.apply("SELECT k.CONSTRAINT_NAME,k.COLUMN_NAME,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,r.UPDATE_RULE,r.DELETE_RULE FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.TABLE_NAME=k.TABLE_NAME AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_SCHEMA=DATABASE() AND k.TABLE_NAME='tournament_default_courts' ORDER BY k.ORDINAL_POSITION");require(fks.size()==6);
        fk(fks,"fk_default_court_tournament",List.of("tournament_id","venue_id","sport_id"),"tournaments");fk(fks,"fk_default_court_identity",List.of("court_id","venue_id","sport_id"),"courts");
    }
    private static void key(List<Map<String,Object>> rows,String table,String name,List<String> columns){var filtered=rows.stream().filter(r->table.equals(text(r,"TABLE_NAME"))&&name.equals(text(r,"INDEX_NAME"))).toList();require(filtered.stream().map(r->text(r,"COLUMN_NAME")).toList().equals(columns)&&filtered.stream().allMatch(r->r.get("SUB_PART")==null));}
    private static void fk(List<Map<String,Object>> rows,String name,List<String> columns,String parent){var filtered=rows.stream().filter(r->name.equals(text(r,"CONSTRAINT_NAME"))).toList();require(filtered.stream().map(r->text(r,"COLUMN_NAME")).toList().equals(columns)&&filtered.stream().map(r->text(r,"REFERENCED_COLUMN_NAME")).toList().equals(List.of("id","venue_id","sport_id"))&&filtered.stream().allMatch(r->parent.equals(text(r,"REFERENCED_TABLE_NAME"))&&"RESTRICT".equals(text(r,"UPDATE_RULE"))&&"RESTRICT".equals(text(r,"DELETE_RULE"))));}
    private static String text(Map<String,Object> row,String key){var v=row.get(key);return v==null?"":v.toString();}
    private static long number(Map<String,Object> row,String key){var v=row.get(key);return Boolean.TRUE.equals(v)?1:v instanceof Number n?n.longValue():Long.MIN_VALUE;}
    private static void require(boolean ok){if(!ok)throw new IllegalStateException("V7 candidate schema verification rejected");}
}
