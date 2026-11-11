package com.sporthub.service;

import static com.sporthub.service.RankSeasonSchemaAudit.*;
import static com.sporthub.service.RankSeasonRestoreVerifier.require;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Separate schema adoption tool. Executes only after owner approval, strict review and real restore. */
public final class RankSeasonAdoptionRunner {
    static final Path RECEIPT=OUT.resolve("adoption-receipt.json");
    static void session(Connection c,String evidenceSha)throws Exception {
        try(var s=c.createStatement()){
            s.execute("SET @sporthub_season_adoption_confirm='ADOPT_AFTER_VERIFIED_RESTORE'");
            s.execute("SET @sporthub_season_writers_stopped=1, @sporthub_season_restore_verified=1");
        }
        try(var s=c.prepareStatement("SET @sporthub_season_backup_sha256=?, @sporthub_season_restore_evidence_sha256=?")){
            s.setString(1,RankSeasonRestoreVerifier.BACKUP_SHA);s.setString(2,evidenceSha);s.execute();
        }
    }
    static String render(String schemaSha,String evidenceSha)throws Exception {
        require(schemaSha.matches("[0-9a-f]{64}")&&evidenceSha.matches("[0-9a-f]{64}"),"Invalid attestation digest");
        String sql=Files.readString(ADOPTION).replace("__REVIEWED_SCHEMA_SHA256__",schemaSha)
            .replace("__BACKUP_SHA256__",RankSeasonRestoreVerifier.BACKUP_SHA).replace("__RESTORE_EVIDENCE_SHA256__",evidenceSha);
        require(!sql.contains("__REVIEWED_")&&!sql.contains("__BACKUP_")&&!sql.contains("__RESTORE_"),"Unrendered template");return sql;
    }
    static void cleanupHelper(Connection c)throws SQLException {try(var s=c.createStatement()){s.execute("DROP PROCEDURE IF EXISTS sporthub_rank_seasons_adopt_v1");}}
    static void run()throws Exception {
        require(Boolean.getBoolean("sporthub.season.writersStopped"),"Owner must confirm all writers and ddl-auto stopped");
        require(Boolean.getBoolean("sporthub.season.adoptionApproved"),"Explicit adoption execution opt-in required");
        Path evidence=Path.of(System.getProperty("sporthub.season.backupEvidence",RankSeasonRestoreVerifier.EVIDENCE.toString()));
        try(var c=openSource()){
            assertDatabase(c,TEST);RankSeasonRestoreVerifier.verifiedEvidence(c,evidence);
            var before=inspect(c,OUT,"pre-adoption");require(before.compatible,"Schema incompatible; no adoption/automatic repair");
            var dataBefore=data(c,before.actual);String sourceDigest=dataSha(dataBefore),evidenceSha=fileSha(evidence);
            String schemaSha=before.schemaAttestationSha256;boolean already=before.actual.tables.get("rank_seasons").comment.equals(ADOPTED)&&before.actual.tables.get("user_season_rank_results").comment.equals(ADOPTED);
            if(Files.exists(RECEIPT)){
                var old=JSON.readTree(RECEIPT.toFile());
                require(schemaSha.equals(old.path("schemaAttestationSha256").asText()),"Definition drift from original adoption receipt");
                require(fileSha(ADOPTION).equals(old.path("templateSha256").asText())&&evidenceSha.equals(old.path("restoreEvidenceSha256").asText()),"Adoption template/evidence changed; explicit review needed");
            }else require(!already,"Adopted marker without original receipt; manual provenance review required");
            String sql=render(schemaSha,evidenceSha);Files.writeString(OUT.resolve("adoption-rendered.sql"),sql);
            var receipt=new TreeMap<String,Object>();receipt.put("state","PREPARED");receipt.put("schemaOrigin","ADOPTED_EXISTING_SCHEMA");receipt.put("schemaAttestationSha256",schemaSha);receipt.put("templateSha256",fileSha(ADOPTION));receipt.put("migrationSha256",fileSha(V1));receipt.put("backupSha256",RankSeasonRestoreVerifier.BACKUP_SHA);receipt.put("restoreEvidenceSha256",evidenceSha);receipt.put("sourceDataBeforeSha256",sourceDigest);receipt.put("startedAt",Instant.now().toString());write(RECEIPT,receipt);
            session(c,evidenceSha);var status=SeasonMysqlScript.execute(c,sql);
            require(status.equals(List.of(already?"ALREADY_ADOPTED_EXISTING_SCHEMA":"ADOPTED_EXISTING_SCHEMA")),"Unexpected adoption status");
            var after=inspect(c,OUT,"after-adoption");require(after.compatible&&fingerprint(c).equals(schemaSha),"Post-adoption schema drift");
            require(after.actual.tables.get("rank_seasons").comment.equals(ADOPTED)&&after.actual.tables.get("user_season_rank_results").comment.equals(ADOPTED),"Incomplete adoption comments");
            require(sourceDigest.equals(dataSha(data(c,after.actual))),"Data changed during adoption");
            receipt.put("state","VERIFIED");receipt.put("migrationStatus",status.get(0));receipt.put("sourceDataAfterSha256",sourceDigest);receipt.put("verifiedAt",Instant.now().toString());write(RECEIPT,receipt);
            System.out.println("ADOPTION_PASS status="+status.get(0)+" full-schema attestation unchanged; all 26 table row digests unchanged");
            // Test the fail-closed guard using a wrong reviewed digest. No table definition is altered.
            boolean rejected=false;try{SeasonMysqlScript.execute(c,render("0".repeat(64),evidenceSha));}
            catch(SQLException ex){require("45000".equals(ex.getSQLState())&&ex.getMessage().contains("Schema drift"),"Unexpected drift-guard failure");rejected=true;}
            finally{cleanupHelper(c);}
            require(rejected&&fingerprint(c).equals(schemaSha)&&sourceDigest.equals(dataSha(data(c,snapshot(c)))),"Drift guard did not preserve schema/data");
            receipt.put("driftGuardRejected",true);write(RECEIPT,receipt);System.out.println("ADOPTION_DRIFT_GUARD PASS SQLSTATE=45000; no table/data changed");
        }
    }
    public static void main(String[] args)throws Exception {
        try{run();}catch(SQLException ex){System.err.println("ADOPTION_FAILED SQLState="+ex.getSQLState()+" code="+ex.getErrorCode()+"; retain evidence and inspect partial DDL before retry");System.exit(2);}
    }
}
