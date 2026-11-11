package com.sporthub.service;

import static com.sporthub.service.RankSeasonSchemaAudit.*;
import io.github.cdimascio.dotenv.Dotenv;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;

/** Explicit, owner-approved restore into an empty isolated schema. No DROP, FK toggle or source DML. */
public final class RankSeasonRestoreVerifier {
    static final String BACKUP_SHA="d0fc3c46d40040bde5ec3a2d8b370745bd340d2ace2ad6d5399a723515f63a5d";
    static final Path BACKUP=ROOT.resolve(".audit-local/rank-seasons-acceptance/sporthub_j2ee_testing-1794376711309-backup.sql");
    static final Path EVIDENCE=OUT.resolve("restore-evidence.json");
    record Dump(Map<String,String> creates,Map<String,List<String>> inserts,List<String> order) {}
    static void require(boolean value,String reason){if(!value)throw new IllegalStateException(reason);}
    static Dump readDump(Path path)throws Exception {
        return readDump(path,26);
    }
    static Dump readDump(Path path,int expectedTables)throws Exception {
        var creates=new TreeMap<String,String>();var inserts=new TreeMap<String,List<String>>();
        for(String raw:SeasonMysqlScript.statements(Files.readString(path))){
            String text=SeasonMysqlScript.withoutLeadingComments(raw);
            // Versioned comments are executable in mysql CLI. Never execute them here; only known
            // mysqldump session controls and InnoDB DISABLE/ENABLE KEYS boilerplate may be skipped.
            var executable=Pattern.compile("/\\*!\\d*\\s*(.*?)\\*/",Pattern.DOTALL).matcher(raw);
            while(executable.find())require(executable.group(1).strip().matches("(?is)(SET\\s+.*|ALTER TABLE `[A-Za-z0-9_]+` (?:DISABLE|ENABLE) KEYS)"),"Unsupported executable dump comment; manual review required");
            if(text.isBlank())continue;
            var create=Pattern.compile("^CREATE TABLE `([A-Za-z0-9_]+)` \\(").matcher(text);
            var insert=Pattern.compile("^INSERT INTO `([A-Za-z0-9_]+)` VALUES \\(").matcher(text);
            if(create.find()){
                require(!text.contains("/*!"),"Executable comment inside CREATE requires review");
                require(!Pattern.compile("REFERENCES\\s+`[^`]+`\\s*\\.",Pattern.CASE_INSENSITIVE).matcher(text).find(),"Cross-schema FK in backup");
                require(creates.put(create.group(1),text)==null,"Duplicate CREATE in backup");
            } else if(insert.find())inserts.computeIfAbsent(insert.group(1),k->new ArrayList<>()).add(text);
            else require(text.matches("(?is)(DROP TABLE IF EXISTS `[A-Za-z0-9_]+`|LOCK TABLES `[A-Za-z0-9_]+` WRITE|UNLOCK TABLES)"),"Unsupported backup statement; no restore attempted");
        }
        require(creates.size()==expectedTables&&creates.keySet().containsAll(inserts.keySet()),"Backup table inventory differs from reviewed backup");
        var dependencies=new TreeMap<String,Set<String>>();for(var e:creates.entrySet()){
            var refs=new TreeSet<String>();var matcher=Pattern.compile("REFERENCES `([A-Za-z0-9_]+)`").matcher(e.getValue());
            while(matcher.find())if(!matcher.group(1).equals(e.getKey()))refs.add(matcher.group(1));
            require(creates.keySet().containsAll(refs),"Backup has missing FK parent");dependencies.put(e.getKey(),refs);
        }
        var order=new ArrayList<String>();while(order.size()<creates.size()){
            int count=order.size();for(var e:dependencies.entrySet())if(!order.contains(e.getKey())&&order.containsAll(e.getValue()))order.add(e.getKey());
            require(order.size()>count,"FK cycle requires separate review; FK checks remain enabled");
        }
        return new Dump(creates,inserts,order);
    }
    static URI approvedEndpoint(Connection source)throws Exception {
        assertDatabase(source,TEST);URI uri=URI.create(source.getMetaData().getURL().substring(5));
        require("localhost".equalsIgnoreCase(uri.getHost())&&(uri.getPort()<0||uri.getPort()==3306),"Restore approval is restricted to localhost:3306");
        require("3306".equals(value(source,"SELECT @@port"))&&"1".equals(value(source,"SELECT @@foreign_key_checks")),"Unexpected server port/FK setting");return uri;
    }
    static Connection openRestore(Connection source)throws Exception {
        URI uri=approvedEndpoint(source);String url="jdbc:mysql://localhost:3306/"+RESTORE+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
        var env=Dotenv.configure().ignoreIfMalformed().ignoreIfMissing().load();var config=new RankSeasonMysqlMigrationTest();
        var c=DriverManager.getConnection(url,config.config(env,"DB_USERNAME","root"),config.config(env,"DB_PASSWORD",""));
        assertDatabase(c,RESTORE);require("1".equals(value(c,"SELECT @@foreign_key_checks")),"Restore FK checks must remain enabled");return c;
    }
    static com.fasterxml.jackson.databind.JsonNode verifiedEvidence(Connection source,Path path)throws Exception {
        if("1".equals(value(source,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='rank_season_match_results'"))){
            require(path.toAbsolutePath().normalize().equals(EVIDENCE)||path.toAbsolutePath().normalize().equals(SeasonMatchMysqlSchema.EVIDENCE),"Unknown backup evidence path");
            SeasonMatchMysqlSchema.verified(source);return JSON.readTree(SeasonMatchMysqlSchema.EVIDENCE.toFile());
        }
        approvedEndpoint(source);require(Files.isRegularFile(path),"Restore evidence file missing");var e=JSON.readTree(path.toFile());
        require(e.path("restoreVerified").asBoolean(false)&&e.path("source").asText().equals("localhost:3306/"+TEST)&&e.path("target").asText().equals("localhost:3306/"+RESTORE),"Actual successful restore evidence required");
        require(e.path("backupSha256").asText().equals(BACKUP_SHA)&&fileSha(BACKUP).equals(BACKUP_SHA),"Backup digest changed");
        var snap=snapshot(source);require(shapeSha(snap,false).equals(e.path("sourceShapeWithoutCommentsSha256").asText()),"Source schema drift since restore");
        require(dataSha(data(source,snap)).equals(e.path("sourceDataSha256").asText()),"Source data changed since backup/restore verification");
        return e;
    }
    static void restore()throws Exception {
        require(Boolean.getBoolean("sporthub.season.restoreApproved"),"Explicit owner permission required to create/restore isolated schema");
        require(fileSha(BACKUP).equals(BACKUP_SHA),"Backup SHA-256 mismatch; no restore");Dump dump=readDump(BACKUP);
        try(var source=openSource()){
            approvedEndpoint(source);source.setReadOnly(true);var before=snapshot(source);var sourceData=data(source,before);
            require(before.tables.keySet().equals(dump.creates.keySet()),"Source and backup table inventories differ");
            var exists=value(source,"SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='"+RESTORE+"'");
            if(!"0".equals(exists)){
                require("0".equals(value(source,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='"+RESTORE+"'")),"Restore target already contains tables; refusing overwrite");
                require("0".equals(value(source,"SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='"+RESTORE+"'"))&&"0".equals(value(source,"SELECT COUNT(*) FROM information_schema.events WHERE event_schema='"+RESTORE+"'")),"Restore target not empty");
            }else{
                source.setReadOnly(false);try(var s=source.createStatement()){s.execute("CREATE DATABASE "+quote(RESTORE)+" CHARACTER SET utf8mb4 COLLATE "+quote(before.defaultCollation));}source.setReadOnly(true);
            }
            var evidence=new TreeMap<String,Object>();evidence.put("restoreVerified",false);evidence.put("source","localhost:3306/"+TEST);evidence.put("target","localhost:3306/"+RESTORE);evidence.put("backupSha256",BACKUP_SHA);evidence.put("backupPath",BACKUP.toString());evidence.put("startedAt",Instant.now().toString());
            write(EVIDENCE,evidence);
            try(var target=openRestore(source)){
                require("0".equals(value(target,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()")),"Restore target ceased to be empty");
                try(var s=target.createStatement()){
                    s.execute("SET SESSION time_zone='+00:00'");
                    for(String table:dump.order)s.execute(dump.creates.get(table));
                    // Only INSERT statements copied from the verified backup, in FK dependency order.
                    for(String table:dump.order)for(String insert:dump.inserts.getOrDefault(table,List.of()))s.executeUpdate(insert);
                }
                var restored=snapshot(target);var restoredData=data(target,restored);
                evidence.put("sourceTableCount",before.tables.size());evidence.put("restoredTableCount",restored.tables.size());
                evidence.put("sourceShapeSha256",shapeSha(before,true));evidence.put("restoredShapeSha256",shapeSha(restored,true));
                evidence.put("sourceShapeWithoutCommentsSha256",shapeSha(before,false));evidence.put("sourceDataSha256",dataSha(sourceData));evidence.put("restoredDataSha256",dataSha(restoredData));
                evidence.put("sourceTables",sourceData);evidence.put("restoredTables",restoredData);evidence.put("foreignKeyChecks",value(target,"SELECT @@foreign_key_checks"));
                write(OUT.resolve("restore-metadata.json"),restored);write(EVIDENCE,evidence);
                require(before.tables.size()==26&&shapeSha(before,true).equals(shapeSha(restored,true)),"Restored schema/FK/index/CHECK differs; inspect private metadata evidence");
                require(sourceData.equals(restoredData),"Restored data digest/count differs from source");
                require(shapeSha(before,true).equals(shapeSha(snapshot(source),true))&&dataSha(sourceData).equals(dataSha(data(source,before))),"Source changed during restore verification");
                evidence.put("restoreVerified",true);evidence.put("verifiedAt",Instant.now().toString());write(EVIDENCE,evidence);
                System.out.println("RESTORE_VERIFIED PASS tables=26 shape/FK/index/CHECK/count/dataDigest equal; FK checks=1; source unchanged");
            }
        }
    }
    public static void main(String[] args)throws Exception {
        try{restore();}catch(SQLException e){System.err.println("RESTORE_FAILED SQLState="+e.getSQLState()+" code="+e.getErrorCode()+"; private evidence retained, no automatic cleanup/overwrite");System.exit(2);}
    }
}
