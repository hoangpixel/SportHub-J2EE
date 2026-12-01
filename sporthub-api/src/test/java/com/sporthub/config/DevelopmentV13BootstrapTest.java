package com.sporthub.config;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Only new mode/source boundaries; no database or application starts in these tests. */
class DevelopmentV13BootstrapTest {
    org.springframework.mock.env.MockEnvironment env(){return DevelopmentAutoMigrationTest.env().withProperty("spring.datasource.username","team_dev").withProperty("DB_AUTO_MIGRATE_V11","false").withProperty("DB_AUTO_MIGRATE_V13","true");}
    @Test void explicitModeSelectsExactlyThirteenAndExistingModesStayBounded(){
        var ds=mock(javax.sql.DataSource.class);var e=env();var c=FreshLineageInstallationGateTest.config(e,ds);
        assertEquals("13",c.getTarget().getVersion());assertEquals(13,c.getResourceProvider().getResources("V",new String[]{".sql"}).size());RuntimeMigrationSelection.requireSelection(e,c);
        assertEquals(11,FreshLineageInstallationGateTest.config(DevelopmentAutoMigrationTest.env(),ds).getResourceProvider().getResources("V",new String[]{".sql"}).size());
        assertEquals(7,FreshLineageInstallationGateTest.config(new PortableDevelopmentGuardTest().env(),ds).getResourceProvider().getResources("V",new String[]{".sql"}).size());verifyNoInteractions(ds);
    }
    @Test void onlyEmptyOrAuthenticCompleteHistoryIsAccepted(){
        var source=DevelopmentV13Bootstrap.sources();var history=new ArrayList<SeasonRegistrationCandidate.Applied>();int rank=0;
        for(var e:source.entrySet()){String version=Integer.toString(++rank);history.add(new SeasonRegistrationCandidate.Applied(rank,version,e.getKey(),MembershipMigrationManifest.checksum(e.getKey(),new String(e.getValue(),StandardCharsets.UTF_8)),true,"SQL"));}
        assertDoesNotThrow(()->DevelopmentV13Bootstrap.history(source,List.of()));assertDoesNotThrow(()->DevelopmentV13Bootstrap.history(source,history));
        for(int n=1;n<13;n++){int count=n;assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.history(source,history.subList(0,count)));}
        var corrupt=new ArrayList<>(history);var row=corrupt.getLast();corrupt.set(12,new SeasonRegistrationCandidate.Applied(13,"13",row.script(),row.checksum()+1,true,"SQL"));assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.history(source,corrupt));
    }
    @Test void rootProductionRemoteAndConflictingModesRejectBeforeConnections(){
        assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(env().withProperty("spring.datasource.username","root")));
        var prod=env();prod.setActiveProfiles("prod");assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(prod));
        assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(env().withProperty("DB_AUTO_MIGRATE_V11","true")));
        assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(env().withProperty("spring.datasource.url",DevelopmentAutoMigrationTest.URL.replace("localhost","remote.example"))));
        assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(env().withProperty("spring.datasource.url",DevelopmentAutoMigrationTest.URL.replace(DevelopmentAutoMigrationTest.SCHEMA,"sporthub_rank_demo"))));
        assertThrows(IllegalStateException.class,()->DevelopmentV13Bootstrap.configured(env().withProperty("spring.flyway.target","12")));
    }
    @Test void defaultsOffAndDemoUsesOnlyVerifiedAccountsPath() throws Exception {
        assertFalse(DevelopmentV13Bootstrap.enabled(new org.springframework.mock.env.MockEnvironment()));
        assertTrue(PortableDevelopmentGuard.demoAccountsOnly(env()));
        assertEquals(12,RuntimeMigrationSelection.repositorySources().size());assertEquals(13,DevelopmentV13Bootstrap.sources().size());
        assertEquals(RankTerminalSchemaVerifier.SHA,MembershipMigrationManifest.sha(DevelopmentV13Bootstrap.sources().get(RankTerminalSchemaVerifier.SCRIPT)));
    }
}
