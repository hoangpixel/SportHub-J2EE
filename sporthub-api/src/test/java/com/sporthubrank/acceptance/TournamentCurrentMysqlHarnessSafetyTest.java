package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Source/guard/metadata-model tests only: NO JDBC, Hibernate boot or container construction. */
class TournamentCurrentMysqlHarnessSafetyTest {
    static SortedMap<String,byte[]> sources;
    static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
    @BeforeAll static void readSources()throws Exception {sources=sources();}
    @Test void exactCurrentInventoryAndCanonicalPins()throws Exception {
        assertEquals(9,TournamentRegistrationCandidate.inventory(sources).size());
        assertEquals("5bde015e2ddd8e6bbf6f91d7c88c92e5941d56469cc1388333df2f786773d7df",sha(sources.get(SeasonCompatibilityCandidate.SCRIPT)));
        assertEquals("be06f15369325a6372ad7760f21c8abff18dd47476166ee07e235ef96c74204c",sha(sources.get(TournamentRegistrationCandidate.SCRIPT)));
        for(String name:List.of(SeasonCompatibilityCandidate.SCRIPT,TournamentRegistrationCandidate.SCRIPT)){String sql=new String(sources.get(name),StandardCharsets.UTF_8);assertFalse(sql.contains("\r"));assertFalse(sql.startsWith("\uFEFF"));assertTrue(sql.endsWith("\n"));}
        assertEquals(7,SeasonCompatibilityCandidate.baseline().size());
    }
    @Test void consentStopsBeforeAnySupplierOrContainerConstruction(){String previous=System.getProperty(PROPERTY);try{System.clearProperty(PROPERTY);var invoked=new AtomicBoolean();assertThrows(IllegalStateException.class,()->afterConsent(()->{invoked.set(true);return null;}));assertFalse(invoked.get());assertThrows(IllegalStateException.class,TournamentCurrentMysqlSupport::container);}finally{if(previous!=null)System.setProperty(PROPERTY,previous);else System.clearProperty(PROPERTY);}}
    @Test void acceptanceClassHasDedicatedOptInAndNoStaticContainer(){var opt=TournamentCurrentMysqlAcceptanceTest.class.getAnnotation(EnabledIfSystemProperty.class);assertEquals(PROPERTY,opt.named());assertEquals(CONSENT,opt.matches());assertTrue(Arrays.stream(TournamentCurrentMysqlAcceptanceTest.class.getDeclaredFields()).noneMatch(f->java.lang.reflect.Modifier.isStatic(f.getModifiers())&&f.getType().getName().contains("MySQLContainer")));}
    @ParameterizedTest @ValueSource(strings={"localhost:3306","127.0.0.1:3306","remote:45000","localhost:0","localhost:65536"})
    void invalidEndpointsRejected(String address){var split=address.split(":");assertThrows(IllegalStateException.class,()->endpoint(split[0],Integer.parseInt(split[1]),SCHEMA,true,"a".repeat(64)));}
    @Test void databaseNameAndContainerProvenanceRequired(){endpoint("localhost",45001,SCHEMA,true,"a".repeat(64));for(String schema:List.of("sporthub_dev_hoang","sporthub_demo_acceptance_2026","sporthub",SCHEMA+"_other"))assertThrows(IllegalStateException.class,()->endpoint("localhost",45001,schema,true,"a".repeat(64)));assertThrows(IllegalStateException.class,()->endpoint("localhost",45001,SCHEMA,false,"a".repeat(64)));assertThrows(IllegalStateException.class,()->endpoint("localhost",45001,SCHEMA,true,""));}
    @ParameterizedTest @ValueSource(strings={"MISSING","UNKNOWN","BYTES","CRLF"})
    void alteredSourceInventoryRejected(String mode){var altered=new TreeMap<>(sources);if(mode.equals("MISSING"))altered.remove(SeasonCompatibilityCandidate.SCRIPT);else if(mode.equals("UNKNOWN"))altered.put("V10__unexpected.sql",new byte[0]);else{String key=TournamentRegistrationCandidate.SCRIPT;String sql=new String(altered.get(key),StandardCharsets.UTF_8);altered.put(key,(mode.equals("CRLF")?sql.replace("\n","\r\n"):sql+"--drift\n").getBytes(StandardCharsets.UTF_8));}assertThrows(IllegalStateException.class,()->TournamentRegistrationCandidate.inventory(altered));}
    @Test void exactHistoryAndUnknownChecksumVersionOrderRejected(){var facts=new ArrayList<SeasonCompatibilityCandidate.Applied>();int n=0;for(var entry:sources.entrySet()){n++;facts.add(new SeasonCompatibilityCandidate.Applied(n,""+n,entry.getKey(),MembershipMigrationManifest.checksum(entry.getKey(),new String(entry.getValue(),StandardCharsets.UTF_8)),true,"SQL"));}assertEquals(TournamentRegistrationCandidate.History.REVIEWED_V9,TournamentRegistrationCandidate.history(sources,facts));var wrong=new ArrayList<>(facts);Collections.swap(wrong,7,8);var reordered=wrong;assertThrows(IllegalStateException.class,()->TournamentRegistrationCandidate.history(sources,reordered));wrong=new ArrayList<>(facts);var row=wrong.get(8);wrong.set(8,new SeasonCompatibilityCandidate.Applied(9,"9",row.script(),row.checksum()+1,true,"SQL"));var drift=wrong;assertThrows(IllegalStateException.class,()->TournamentRegistrationCandidate.history(sources,drift));}
    @Test void sourceModelHasExactTablesChecksForeignKeysAndTriggerOrder(){var model=TournamentCurrentMysqlMetadata.model(sources);assertEquals(17,model.triggers().size());assertEquals(9,model.triggers().stream().filter(t->t.name().startsWith("tr_roster_")||t.name().startsWith("tr_registration_")).count());assertEquals(16,model.tables().get("rank_seasons").columns.size());assertEquals(9,model.tables().get("tournament_roster_submissions").columns.size());assertEquals(10,model.tables().get("tournament_team_members").columns.size());assertEquals(14,model.tables().get("tournament_registration_audits").columns.size());assertEquals("tr_roster_member_insert",model.triggers().stream().filter(t->t.name().equals("tr_roster_generation_insert")).findFirst().orElseThrow().follows());assertTrue(model.tables().values().stream().allMatch(t->!t.keys.isEmpty()));}
    @Test void normalizedMySqlExpressionsRemainStrict(){assertEquals(TournamentCurrentMysqlMetadata.expr("BINARY status IN ('ACTIVE','CLOSING')"),TournamentCurrentMysqlMetadata.expr("(cast(status as char charset binary) in (_utf8mb4'ACTIVE',_utf8mb4'CLOSING'))"));assertEquals(TournamentCurrentMysqlMetadata.expr("reset_ratio = 0.50"),TournamentCurrentMysqlMetadata.expr("((reset_ratio = 0.5))"));assertNotEquals(TournamentCurrentMysqlMetadata.expr("version > 0"),TournamentCurrentMysqlMetadata.expr("version >= 0"));assertNotEquals(TournamentCurrentMysqlMetadata.expr("BINARY status = 'ACTIVE'"),TournamentCurrentMysqlMetadata.expr("status = 'ACTIVE'"));assertThrows(IllegalStateException.class,()->TournamentCurrentMysqlMetadata.expr("status = 'ACTIVE'; DROP TABLE users"));}
    @Test void exactPrivilegesRejectGlobalOrUnverifiableGrants(){
        for(var id:List.of(Identity.MIGRATOR,Identity.FIXTURE,Identity.RUNTIME)){
            var grants=new ArrayList<String>();expectedGrants(id).forEach((scope,rights)->grants.add("GRANT "+String.join(", ",rights)+" ON "+scope+" TO '"+user(id)+"'@'%'"));grantFacts(id,grants);
            var elevated=new ArrayList<>(grants);elevated.add("GRANT ALL PRIVILEGES ON *.* TO '"+user(id)+"'@'%'");assertThrows(IllegalStateException.class,()->grantFacts(id,elevated));
            var missing=new ArrayList<>(grants);missing.removeLast();assertThrows(IllegalStateException.class,()->grantFacts(id,missing));assertThrows(IllegalStateException.class,()->grantFacts(id,List.of("GRANT 'unknown_role'@'%' TO '"+user(id)+"'@'%'")));
        }
    }
    @Test void existingRuntimeBoundariesRemainBlockedWithoutAnyDatasource(){
        var principal=new com.sporthub.security.CustomUserDetails(1L,"fixture","fixture@test.invalid","",true,List.of());
        var auth=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal,null,principal.getAuthorities());
        var controller=new com.sporthub.controller.TournamentRegistrationController();
        var command=new com.sporthub.dto.request.RankedRegistrationCommandRequest("00000000-0000-4000-8000-000000000001",1,List.of(2L));
        var unavailable=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->controller.submit(auth,1,command));assertEquals(503,unavailable.getStatusCode().value());
        assertThrows(com.sporthub.exception.ConflictException.class,()->new com.sporthub.service.JdbcTournamentRosterGateway(null).rosterUserIds(1L));
    }
    @Test void independentMetadataFixtureAccepted(){var model=TournamentCurrentMysqlMetadata.model(sources);var metadata=metadata(model);TournamentCurrentMysqlMetadata.verify(sql->result(metadata,sql),model);}
    @ParameterizedTest @ValueSource(strings={"TABLE","COLUMN","INDEX","FK","CHECK","TRIGGER","ORDER","DEFINER"})
    void missingAlteredMetadataFailsClosed(String kind){var model=TournamentCurrentMysqlMetadata.model(sources);var data=metadata(model);
        switch(kind){case "TABLE"->data.get("TABLES").removeFirst();case "COLUMN"->data.get("COLUMNS").getFirst().put("COLUMN_TYPE","VARCHAR(999)");case "INDEX"->data.get("STATISTICS").getFirst().put("NON_UNIQUE",1);case "FK"->data.get("KEY_COLUMN_USAGE").getFirst().put("REFERENCED_TABLE_SCHEMA","sporthub");case "CHECK"->data.get("TABLE_CONSTRAINTS").getFirst().put("CHECK_CLAUSE","1=1");case "TRIGGER"->data.get("TRIGGERS").removeFirst();case "ORDER"->data.get("TRIGGERS").stream().filter(r->r.get("TRIGGER_NAME").equals("tr_roster_generation_insert")).findFirst().orElseThrow().put("ACTION_ORDER",99);case "DEFINER"->data.get("TRIGGERS").getFirst().put("DEFINER","root@localhost");default->throw new AssertionError();}
        assertThrows(IllegalStateException.class,()->TournamentCurrentMysqlMetadata.verify(sql->result(data,sql),model));
    }
    static List<Map<String,Object>> result(Map<String,List<Map<String,Object>>> data,String sql){return data.entrySet().stream().filter(e->sql.contains("information_schema."+e.getKey()+" ")).findFirst().orElseThrow().getValue();}
    static Map<String,Object> row(Object...pairs){var row=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)row.put((String)pairs[i],pairs[i+1]);return row;}
    static Map<String,List<Map<String,Object>>> metadata(TournamentCurrentMysqlMetadata.Model model){
        var data=new LinkedHashMap<String,List<Map<String,Object>>>();for(String name:List.of("TABLES","COLUMNS","STATISTICS","KEY_COLUMN_USAGE","TABLE_CONSTRAINTS","TRIGGERS"))data.put(name,new ArrayList<>());
        for(var t:model.tables().values()){
            data.get("TABLES").add(row("TABLE_NAME",t.name,"ENGINE","InnoDB","TABLE_COLLATION","utf8mb4_0900_ai_ci"));
            t.columns.forEach((name,c)->data.get("COLUMNS").add(row("TABLE_NAME",t.name,"COLUMN_NAME",name,"COLUMN_TYPE",c.type().equals("BOOLEAN")?"tinyint(1)":c.type(),"IS_NULLABLE",c.nullable()?"YES":"NO","DATETIME_PRECISION",6,"EXTRA",c.identity()?"auto_increment":c.virtual()?"VIRTUAL GENERATED":"","COLLATION_NAME","ascii_bin","GENERATION_EXPRESSION",c.virtual()?"CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END":"")));
            t.keys.values().forEach(k->{for(int i=0;i<k.columns().size();i++)data.get("STATISTICS").add(row("TABLE_NAME",t.name,"INDEX_NAME",k.name(),"COLUMN_NAME",k.columns().get(i),"SEQ_IN_INDEX",i+1,"NON_UNIQUE",k.unique()?0:1,"SUB_PART",null,"EXPRESSION",null,"INDEX_TYPE","BTREE","IS_VISIBLE","YES"));});
            t.fks.values().forEach(f->{for(int i=0;i<f.columns().size();i++)data.get("KEY_COLUMN_USAGE").add(row("TABLE_NAME",t.name,"CONSTRAINT_NAME",f.name(),"COLUMN_NAME",f.columns().get(i),"REFERENCED_TABLE_SCHEMA",SCHEMA,"REFERENCED_TABLE_NAME",f.parent(),"REFERENCED_COLUMN_NAME",f.parentColumns().get(i),"UPDATE_RULE","RESTRICT","DELETE_RULE","RESTRICT"));});
            t.checks.forEach((name,clause)->data.get("TABLE_CONSTRAINTS").add(row("TABLE_NAME",t.name,"CONSTRAINT_NAME",name,"ENFORCED","YES","CHECK_CLAUSE",clause)));
        }
        var order=new HashMap<String,Integer>();for(var t:model.triggers()){String group=t.table()+":"+t.event();int n=order.merge(group,1,Integer::sum);data.get("TRIGGERS").add(row("TRIGGER_NAME",t.name(),"EVENT_OBJECT_TABLE",t.table(),"EVENT_MANIPULATION",t.event(),"ACTION_TIMING","BEFORE","ACTION_ORDER",n,"ACTION_STATEMENT",t.body(),"DEFINER","tc_tr_migrator@%"));}
        return data;
    }
}
