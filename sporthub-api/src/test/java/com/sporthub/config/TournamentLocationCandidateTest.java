package com.sporthub.config;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;
class TournamentLocationCandidateTest {
    @Test void candidateIsPinnedParsesAdditivelyAndCannotEnterTheCurrentRuntimeInventory()throws Exception{
        String sql=RuntimeMigrationManifest.tournamentLocationReviewCandidate();assertEquals(sql,Files.readString(Path.of("../docs/database/drafts/tournament-management/V7__tournament_default_courts.READY-FOR-REVIEW.sql")));
        var config=new ClassicConfiguration();config.setPlaceholderReplacement(false);int statements=0;try(var parsed=new MySQLParser(config,new ParsingContext()).parse(MembershipMigrationManifest.resource(TournamentLocationCandidate.SCRIPT,sql))){while(parsed.hasNext()){String text=parsed.next().getSql();assertTrue(text.contains("ADD CONSTRAINT")||text.contains("CREATE TABLE tournament_default_courts"));assertFalse(text.contains("DROP "));statements++;}}assertEquals(3,statements);
        assertEquals(6,RuntimeMigrationManifest.load(new org.springframework.mock.env.MockEnvironment()).size());assertFalse(Files.exists(Path.of("src/main/resources/db/migration/"+TournamentLocationCandidate.SCRIPT)));
    }
    @Test void futureVerifierRequiresExactCompositeIdentityConstraintsAndHistory(){
        var data=new HashMap<String,List<Map<String,Object>>>();data.put("history",List.of(Map.of("script",TournamentLocationCandidate.SCRIPT,"checksum",MembershipMigrationManifest.checksum(TournamentLocationCandidate.SCRIPT,TournamentLocationCandidate.source()),"success",true)));
        data.put("table",List.of(Map.of("ENGINE","InnoDB","TABLE_COLLATION","utf8mb4_0900_ai_ci")));data.put("columns",List.of("tournament_id","venue_id","sport_id","court_id").stream().map(n->Map.<String,Object>of("COLUMN_NAME",n,"COLUMN_TYPE","bigint","IS_NULLABLE","NO")).toList());
        var keys=new ArrayList<Map<String,Object>>();for(String table:List.of("tournaments","courts","tournament_default_courts")){var fields=table.equals("tournament_default_courts")?List.of("tournament_id"):List.of("id","venue_id","sport_id");String key=table.equals("tournaments")?"uk_tournament_location_identity":table.equals("courts")?"uk_court_location_identity":"PRIMARY";for(String col:fields)keys.add(Map.of("TABLE_NAME",table,"INDEX_NAME",key,"COLUMN_NAME",col));}data.put("keys",keys);
        var fks=new ArrayList<Map<String,Object>>();for(boolean court:List.of(false,true)){var fields=court?List.of("court_id","venue_id","sport_id"):List.of("tournament_id","venue_id","sport_id");for(int i=0;i<3;i++)fks.add(new HashMap<>(Map.of("CONSTRAINT_NAME",court?"fk_default_court_identity":"fk_default_court_tournament","COLUMN_NAME",fields.get(i),"REFERENCED_TABLE_NAME",court?"courts":"tournaments","REFERENCED_COLUMN_NAME",List.of("id","venue_id","sport_id").get(i),"UPDATE_RULE","RESTRICT","DELETE_RULE","RESTRICT")));}data.put("fks",fks);
        java.util.function.Function<String,List<Map<String,Object>>> query=sql->data.get(sql.contains("flyway_schema_history")?"history":sql.contains("information_schema.TABLES")?"table":sql.contains("information_schema.COLUMNS")?"columns":sql.contains("STATISTICS")?"keys":"fks");assertDoesNotThrow(()->TournamentLocationCandidate.verifyMetadata(query));fks.getFirst().put("DELETE_RULE","CASCADE");assertThrows(IllegalStateException.class,()->TournamentLocationCandidate.verifyMetadata(query));data.put("fks",List.of());assertThrows(IllegalStateException.class,()->TournamentLocationCandidate.verifyMetadata(query));
    }
}
