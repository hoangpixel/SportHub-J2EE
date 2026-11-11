package com.sporthub.service;

import static com.sporthub.service.RankSeasonSchemaAudit.*;
import static com.sporthub.service.RankSeasonRestoreVerifier.require;
import io.github.cdimascio.dotenv.Dotenv;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Explicit schema/restore acceptance CLI; no Spring application or ddl-auto. */
public final class SeasonMatchMysqlSchema {
    static final String TABLE="rank_season_match_results", RESTORE_3B1="sporthub_j2ee_restore_verify_3b1";
    static final Path DIR=ROOT.resolve(".audit-local/rank-seasons-phase3b1");
    static final Path SQL=ROOT.resolve("docs/database/migrations/20261111_rank_seasons_match_integration.sql");
    static final Path RECEIPT=DIR.resolve("migration-receipt.json"), EVIDENCE=DIR.resolve("restore-evidence.json");

    static void writers(Connection c)throws Exception {
        RankSeasonRestoreVerifier.approvedEndpoint(c);
        require(Boolean.getBoolean("sporthub.season.writersStopped"),"Owner must confirm writers remain stopped");
        require("0".equals(value(c,"SELECT COUNT(*) FROM information_schema.processlist WHERE db=DATABASE() AND id<>CONNECTION_ID() AND command<>'Sleep'")),"Other active connection");
        require("0".equals(value(c,"SELECT COUNT(*) FROM information_schema.innodb_trx t JOIN information_schema.processlist p ON p.id=t.trx_mysql_thread_id WHERE p.db=DATABASE() AND p.id<>CONNECTION_ID()")),"Other transaction");
    }
    static Report validate(Snapshot snap)throws Exception {
        var r=compare(snap);var ledger=snap.tables.get(TABLE);if(ledger==null){r.errors.add("Missing result ledger");return r;}
        require("SportHub season match receipts v1".equals(ledger.comment),"Unknown receipt origin; no adoption");
        String create=Files.readString(SQL);int start=create.indexOf("CREATE TABLE "+TABLE+" (");String body=bracketBody(create,create.indexOf('(',start));
        var expected=new LinkedHashMap<String,String>();for(String line:body.split("\\R")){var m=java.util.regex.Pattern.compile("^\\s*(\\w+) (BIGINT|INT|JSON|DATETIME\\(6\\))",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);if(m.find())expected.put(m.group(1),m.group(2).toLowerCase(Locale.ROOT));}
        // Explicit inventory prevents a parser/DDL format change from weakening the schema check.
        require(expected.size()==10,"Canonical ledger column parser failed");
        check(r,ledger.columns.keySet().equals(expected.keySet()),"receipt columns",expected.keySet().toString(),ledger.columns.keySet());
        for(var e:expected.entrySet()){var c=ledger.columns.get(e.getKey());check(r,c!=null&&e.getValue().equals(c.get("column_type"))&&"NO".equals(c.get("is_nullable"))&&c.get("column_default")==null&&Objects.equals(c.get("extra"),e.getKey().equals("id")?"auto_increment":""),"receipt "+e.getKey(),e.getValue()+" NOT NULL",c);}
        check(r,"InnoDB".equals(ledger.engine)&&Objects.equals(ledger.collation,snap.defaultCollation),"receipt engine/collation","InnoDB/database default",ledger.engine+"/"+ledger.collation);
        index(r,ledger,"PRIMARY","id",true);index(r,ledger,"uk_season_match_receipt","match_id",true);index(r,ledger,"idx_season_match_replay","season_id,id",false);index(r,ledger,"idx_season_receipt_team1","team1_tournament_team_id",false);index(r,ledger,"idx_season_receipt_team2","team2_tournament_team_id",false);
        check(r,ledger.indexes.keySet().equals(Set.of("PRIMARY","uk_season_match_receipt","idx_season_match_replay","idx_season_receipt_team1","idx_season_receipt_team2")),"receipt full indexes","5 reviewed indexes",ledger.indexes.keySet());
        fk(r,ledger,"fk_season_receipt_match","match_id","matches","id");fk(r,ledger,"fk_season_receipt_season","season_id","rank_seasons","id");fk(r,ledger,"fk_season_receipt_team1","team1_tournament_team_id","tournament_teams","id");fk(r,ledger,"fk_season_receipt_team2","team2_tournament_team_id","tournament_teams","id");
        check(r,ledger.fks.size()==4,"receipt FK inventory","4",ledger.fks.keySet());
        var ck=ledger.checks.get("ck_season_match_score");String expectedCheck="team1_tournament_team_id<>team2_tournament_team_id and team1_score>=0 and team2_score>=0 and team1_score<>team2_score";
        check(r,ledger.checks.size()==1&&ck!=null&&"YES".equals(ck.get("enforced"))&&SeasonSqlExpression.canonical(expectedCheck).equals(SeasonSqlExpression.canonical(ck.get("check_clause"))),"receipt CHECK","reviewed score predicate ENFORCED",ledger.checks);
        var match=snap.tables.get("matches");var rank=snap.tables.get("user_sport_ranks");
        for(var item:List.of(Map.entry(match,"start_sport_id"),Map.entry(match,"ranked_at_start"),Map.entry(rank,"rank_season_id"))){var c=item.getKey().columns.get(item.getValue());String type=item.getValue().equals("ranked_at_start")?"bit(1)":"bigint";check(r,c!=null&&type.equals(c.get("column_type"))&&"YES".equals(c.get("is_nullable"))&&c.get("column_default")==null&&"".equals(c.get("extra")),item.getKey().name+"."+item.getValue(),type+" NULL",c);}
        fk(r,match,"fk_match_start_sport","start_sport_id","sports","id");index(r,match,"idx_matches_start_sport","start_sport_id",false);
        fk(r,rank,"fk_rank_current_season","rank_season_id","rank_seasons","id");index(r,rank,"idx_rank_current_season","rank_season_id",false);
        r.compatible=r.errors.isEmpty();return r;
    }
    static Map<String,Map<String,Object>> projectedData(Connection c,Snapshot before)throws Exception {
        var result=new TreeMap<String,Map<String,Object>>();for(var t:before.tables.values()){
            var columns=t.columns.values().stream().sorted(Comparator.comparingInt(x->Integer.parseInt(x.get("ordinal_position")))).map(x->quote(x.get("column_name"))).toList();
            var hashes=new ArrayList<String>();try(var s=c.createStatement();var rows=s.executeQuery("SELECT "+String.join(",",columns)+" FROM "+quote(t.name))){while(rows.next()){var bytes=new ByteArrayOutputStream();try(var fields=new DataOutputStream(bytes)){for(int i=1;i<=rows.getMetaData().getColumnCount();i++){byte[] value=rows.getBytes(i);fields.writeInt(value==null?-1:value.length);if(value!=null)fields.write(value);}}hashes.add(sha(bytes.toByteArray()));}}
            Collections.sort(hashes);result.put(t.name,Map.of("rows",hashes.size(),"sha256",sha(String.join("\n",hashes).getBytes(StandardCharsets.UTF_8))));
        }return result;
    }
    static String legacyShape(Snapshot after)throws Exception {
        var copy=JSON.readValue(JSON.writeValueAsBytes(after),Snapshot.class);copy.tables.remove(TABLE);
        var match=copy.tables.get("matches");match.columns.remove("start_sport_id");match.columns.remove("ranked_at_start");match.indexes.remove("idx_matches_start_sport");match.fks.remove("fk_match_start_sport");
        var rank=copy.tables.get("user_sport_ranks");rank.columns.remove("rank_season_id");rank.indexes.remove("idx_rank_current_season");rank.fks.remove("fk_rank_current_season");return shapeSha(copy,true);
    }
    static void apply()throws Exception {
        require(Boolean.getBoolean("sporthub.season.matchMigration"),"Explicit migration execution opt-in missing");
        try(var c=openSource()){
            writers(c);var before=snapshot(c);
            if(Files.exists(RECEIPT)){
                var receipt=JSON.readTree(RECEIPT.toFile());require("VERIFIED".equals(receipt.path("state").asText()),"Partial migration: retain evidence and review before recovery");require(fileSha(SQL).equals(receipt.path("migrationSha256").asText()),"Migration file drift");var report=validate(before);require(report.compatible,report.errors.toString());require(shapeSha(before,true).equals(receipt.path("afterShapeSha256").asText()),"Schema drift since migration");
                try(var s=c.createStatement()){s.execute("SET @sporthub_season_match_confirm='BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED'");}require(SeasonMysqlScript.execute(c,SQL).equals(List.of("ALREADY_APPLIED_MATCH_INTEGRATION_V1")),"Unexpected rerun");System.out.println("MATCH_SCHEMA ALREADY_APPLIED_MATCH_INTEGRATION_V1, full metadata attestation PASS");return;
            }
            require(!before.tables.containsKey(TABLE)&&!before.tables.get("matches").columns.containsKey("start_sport_id")&&!before.tables.get("user_sport_ranks").columns.containsKey("rank_season_id"),"Existing unowned/partial 3B1 schema; no marker forging or overwrite");
            RankSeasonRestoreVerifier.verifiedEvidence(c,RankSeasonRestoreVerifier.EVIDENCE);
            var baseline=projectedData(c,before);write(DIR.resolve("schema-before.json"),before);write(DIR.resolve("legacy-data-before.json"),baseline);
            var receipt=new TreeMap<String,Object>();receipt.put("state","PREPARED");receipt.put("migrationSha256",fileSha(SQL));receipt.put("oldRestoreEvidenceSha256",fileSha(RankSeasonRestoreVerifier.EVIDENCE));receipt.put("beforeShapeSha256",shapeSha(before,true));receipt.put("legacyDataSha256",dataSha(baseline));write(RECEIPT,receipt);
            try(var s=c.createStatement()){s.execute("SET @sporthub_season_match_confirm='BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED'");}
            require(SeasonMysqlScript.execute(c,SQL).equals(List.of("APPLIED_MATCH_INTEGRATION_V1")),"Unexpected fresh migration status");
            var after=snapshot(c);var report=validate(after);write(DIR.resolve("schema-after.json"),report);require(report.compatible,report.errors.toString());
            require(shapeSha(before,true).equals(legacyShape(after)),"Migration changed pre-existing definitions/FKs/indexes");
            require(baseline.equals(projectedData(c,before))&&"0".equals(value(c,"SELECT COUNT(*) FROM "+TABLE)),"Migration changed business data");
            receipt.put("state","VERIFIED");receipt.put("afterShapeSha256",shapeSha(after,true));receipt.put("afterDataSha256",dataSha(data(c,after)));receipt.put("afterFingerprint",fingerprint(c));receipt.put("verifiedAt",Instant.now().toString());write(RECEIPT,receipt);
            var ddl=new StringBuilder();for(String t:List.of("matches","user_sport_ranks",TABLE))ddl.append(after.tables.get(t).ddl).append(";\n\n");Files.writeString(DIR.resolve("show-create-after.sql"),ddl);
            System.out.println("MATCH_SCHEMA APPLIED_MATCH_INTEGRATION_V1; strict types/FKs/indexes/CHECK/JSON PASS; all legacy row digests unchanged");
        }
    }
    static void restore()throws Exception {
        require(Boolean.getBoolean("sporthub.season.restore3b1Approved"),"Owner permission to create isolated restore schema is required");
        try(var c=openSource()){
            writers(c);var before=snapshot(c);var report=validate(before);require(report.compatible,report.errors.toString());require(before.tables.size()==27,"Expected 27 tables");
            require("0".equals(value(c,"SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='"+RESTORE_3B1+"'")),"Isolated restore target already exists; refusing overwrite");
            var baseline=data(c,before);Path backup=DIR.resolve("sporthub_j2ee_testing-3b1-backup.sql");require(!Files.exists(backup),"Backup path already exists; retain evidence, no overwrite");
            var env=Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();var cfg=new RankSeasonMysqlMigrationTest();
            var dump=new ProcessBuilder("C:/Program Files/MySQL/MySQL Server 8.0/bin/mysqldump.exe","--no-defaults","--protocol=TCP","--host=localhost","--port=3306","--user="+cfg.config(env,"DB_USERNAME","root"),"--single-transaction","--skip-lock-tables","--no-tablespaces","--set-gtid-purged=OFF","--result-file="+backup,"sporthub_j2ee_testing");
            dump.environment().put("MYSQL_PWD",cfg.config(env,"DB_PASSWORD",""));dump.redirectError(DIR.resolve("backup-error.log").toFile());dump.redirectOutput(DIR.resolve("backup-output.log").toFile());var child=dump.start();if(!child.waitFor(45,java.util.concurrent.TimeUnit.SECONDS)){child.destroyForcibly();throw new IllegalStateException("Backup timeout");}require(child.exitValue()==0,"Backup failed; inspect private error log");
            String backupSha=fileSha(backup);var parsed=RankSeasonRestoreVerifier.readDump(backup,27);require(parsed.creates().keySet().equals(before.tables.keySet()),"Backup inventory mismatch");
            var evidence=new TreeMap<String,Object>();evidence.put("restoreVerified",false);evidence.put("backupPath",backup.toString());evidence.put("backupSha256",backupSha);evidence.put("source","localhost:3306/"+TEST);evidence.put("target","localhost:3306/"+RESTORE_3B1);evidence.put("migrationSha256",fileSha(SQL));write(EVIDENCE,evidence);
            try(var s=c.createStatement()){s.execute("CREATE DATABASE "+quote(RESTORE_3B1)+" CHARACTER SET utf8mb4 COLLATE "+quote(before.defaultCollation));}
            var uri=RankSeasonRestoreVerifier.approvedEndpoint(c);String url="jdbc:mysql://localhost:3306/"+RESTORE_3B1+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
            try(var target=DriverManager.getConnection(url,cfg.config(env,"DB_USERNAME","root"),cfg.config(env,"DB_PASSWORD",""))){
                assertDatabase(target,RESTORE_3B1);require("1".equals(value(target,"SELECT @@foreign_key_checks")),"FK checks must remain enabled");require("0".equals(value(target,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()")),"Restore target ceased to be empty");
                try(var s=target.createStatement()){s.execute("SET time_zone='+00:00'");for(String table:parsed.order())s.execute(parsed.creates().get(table));for(String table:parsed.order())for(String insert:parsed.inserts().getOrDefault(table,List.of()))s.executeUpdate(insert);}
                var restored=snapshot(target);var restoredData=data(target,restored);write(DIR.resolve("restored-schema.json"),restored);
                require(shapeSha(before,true).equals(shapeSha(restored,true))&&baseline.equals(restoredData),"Restore structure/data digest mismatch");require(shapeSha(before,true).equals(shapeSha(snapshot(c),true))&&baseline.equals(data(c,before)),"Source changed during restore");
                evidence.put("restoreVerified",true);evidence.put("tables",27);evidence.put("sourceShapeSha256",shapeSha(before,true));evidence.put("sourceDataSha256",dataSha(baseline));evidence.put("sourceTables",baseline);evidence.put("restoredTables",restoredData);evidence.put("verifiedAt",Instant.now().toString());write(EVIDENCE,evidence);
                System.out.println("MATCH_RESTORE PASS 27 tables + full schema/FK/index/CHECK + row counts/data digests equal; FK=1; source unchanged");
            }
        }
    }
    static void verified(Connection c)throws Exception {
        RankSeasonRestoreVerifier.approvedEndpoint(c);require(Files.isRegularFile(RECEIPT)&&Files.isRegularFile(EVIDENCE),"BLOCKED: migration and actual 27-table restore evidence required");
        var receipt=JSON.readTree(RECEIPT.toFile());var e=JSON.readTree(EVIDENCE.toFile());require("VERIFIED".equals(receipt.path("state").asText())&&e.path("restoreVerified").asBoolean(false)&&e.path("target").asText().equals("localhost:3306/"+RESTORE_3B1),"BLOCKED: restore has not succeeded");
        require(fileSha(RankSeasonRestoreVerifier.EVIDENCE).equals(receipt.path("oldRestoreEvidenceSha256").asText())&&fileSha(RankSeasonRestoreVerifier.BACKUP).equals(RankSeasonRestoreVerifier.BACKUP_SHA),"BLOCKED: pre-migration backup/restore evidence chain changed");
        require(fileSha(SQL).equals(receipt.path("migrationSha256").asText())&&fileSha(SQL).equals(e.path("migrationSha256").asText()),"BLOCKED: migration file drift");
        Path backup=Path.of(e.path("backupPath").asText());require(backup.toAbsolutePath().normalize().getParent().equals(DIR)&&fileSha(backup).equals(e.path("backupSha256").asText()),"BLOCKED: backup path/digest mismatch");
        var snap=snapshot(c);var report=validate(snap);require(report.compatible,report.errors.toString());require(shapeSha(snap,true).equals(receipt.path("afterShapeSha256").asText())&&shapeSha(snap,true).equals(e.path("sourceShapeSha256").asText())&&dataSha(data(c,snap)).equals(e.path("sourceDataSha256").asText()),"BLOCKED: source schema/data drift since verified restore");
    }
    public static void main(String[] args)throws Exception {
        try{if(args.length==1&&args[0].equals("restore"))restore();else if(args.length==1&&args[0].equals("apply"))apply();else if(args.length==1&&args[0].equals("verify")){try(var c=openSource()){c.setReadOnly(true);verified(c);System.out.println("MATCH_SOURCE VERIFIED READ ONLY: 27-table schema/data/backup/restore unchanged");}}else throw new IllegalArgumentException("Use apply, restore or verify");}
        catch(SQLException e){System.err.println("MATCH_SCHEMA_BLOCKED SQLState="+e.getSQLState()+" code="+e.getErrorCode()+"; retain evidence, no automatic restore/cleanup");System.exit(2);}
    }
}
