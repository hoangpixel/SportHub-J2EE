package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;

/** One history; the original Membership manifest remains the exact legacy V1-V5 subset. */
public final class RuntimeMigrationManifest {
    public static final String SCRIPT="V6__tournament_management.sql";
    public static final String SHA256="3b94396caea4823d37d5123ba1623195bf7b98a381253c9815554c9f8961d06d";
    /** Review only; deliberately excluded from load(), source inventory and Flyway target6. */
    public static String tournamentLocationReviewCandidate(){return TournamentLocationCandidate.source();}
    private RuntimeMigrationManifest(){}
    public static SortedMap<String,String> load(Environment env){
        var result=MembershipMigrationManifest.load(env);
        try(var in=new ClassPathResource("db/migration/"+SCRIPT).getInputStream()){
            byte[] bytes=in.readAllBytes();
            if(!sourceSha(new String(bytes,StandardCharsets.UTF_8)).equals(SHA256))throw new IllegalStateException();
            result.put(SCRIPT,new String(bytes,StandardCharsets.UTF_8));return result;
        }catch(Exception failure){throw new IllegalStateException("Tournament V6 source manifest rejected");}
    }
    // Like Flyway checksum calculation, tolerate CRLF/LF only; every SQL token remains pinned.
    static String sourceSha(String sql)throws Exception{return MembershipMigrationManifest.sha(sql.replace("\r\n","\n").getBytes(StandardCharsets.UTF_8));}
    static void requireV6Source(SortedMap<String,String> sources){
        try{if(!sources.entrySet().containsAll(MembershipMigrationManifest.load(new org.springframework.core.env.StandardEnvironment()).entrySet())||sources.size()!=6||!SHA256.equals(sourceSha(sources.get(SCRIPT))))throw new IllegalStateException();}
        catch(Exception invalid){throw new IllegalStateException("Exact pinned V1-V6 source manifest required");}
    }
}
