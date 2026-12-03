package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

/** Registration's real forward-history selector; no connection or readiness fixture. */
class AccountForwardHistoryTest {
    List<SeasonRegistrationCandidate.Applied> history(){
        var rows=new ArrayList<SeasonRegistrationCandidate.Applied>();int i=0;
        for(var e:DevelopmentV13Bootstrap.sources().entrySet())rows.add(new SeasonRegistrationCandidate.Applied(++i,Integer.toString(i),e.getKey(),MembershipMigrationManifest.checksum(e.getKey(),new String(e.getValue(),StandardCharsets.UTF_8)),true,"SQL"));
        return rows;
    }
    void verify(MockEnvironment env,List<SeasonRegistrationCandidate.Applied> rows){
        LocalV11WorkflowConfiguration.verifyAccountHistory(env,RuntimeMigrationSelection.sources(),RuntimeMigrationSelection.repositorySources().get(TournamentUnrankedSchemaVerifier.SCRIPT),rows);
    }
    @Test void teamRuntimeAcceptsRealFourteenAndRejectsIncompleteOrCorruptHistory(){
        var env=new MockEnvironment().withProperty("DB_AUTO_MIGRATE_V13","true").withProperty("TEAM_RANK_RUNTIME_ENABLED","true");
        var rows=history();assertDoesNotThrow(()->verify(env,rows));
        assertThrows(IllegalStateException.class,()->verify(env,rows.subList(0,13)));
        var last=rows.getLast();rows.set(13,new SeasonRegistrationCandidate.Applied(14,"14",last.script(),last.checksum()+1,true,"SQL"));
        assertThrows(IllegalStateException.class,()->verify(env,rows));
    }
    @Test void legacyTwelveStillRequiresExactTwelveNotFourteen(){
        var rows=history();assertDoesNotThrow(()->verify(new MockEnvironment(),rows.subList(0,12)));
        assertThrows(IllegalStateException.class,()->verify(new MockEnvironment(),rows));
    }
}
