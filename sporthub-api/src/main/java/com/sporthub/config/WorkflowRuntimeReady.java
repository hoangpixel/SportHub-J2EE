package com.sporthub.config;

import jakarta.persistence.EntityManager;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** A capability created only by full read-only installed-schema verification, never table presence. */
public final class WorkflowRuntimeReady {
    private final EntityManager em;private final Map<String,byte[]> sources;private final TournamentStartSchemaVerifier.Ready startReady;
    private WorkflowRuntimeReady(EntityManager em,Map<String,byte[]> sources,TournamentStartSchemaVerifier.Ready startReady){this.em=em;this.sources=sources;this.startReady=startReady;}
    public static void approval(Environment env){
        if(!env.getProperty("sporthub.workflow.v2.enabled",Boolean.class,false)||!env.getProperty("sporthub.workflow.v2.rollout-approved",Boolean.class,false)
            ||!SeasonRegistrationCandidate.V8_SHA.equals(env.getProperty("sporthub.workflow.v2.approved-v8-sha256"))||!SeasonRegistrationCandidate.V9_SHA.equals(env.getProperty("sporthub.workflow.v2.approved-v9-sha256")))throw new IllegalStateException("EXPLICIT_V2_ROLLOUT_APPROVAL_REQUIRED");
        if(!PortableDevelopmentGuard.active(env)||env.getProperty("sporthub.rank.seasons.enabled",Boolean.class,false)||env.getProperty("sporthub.team.membership.enabled",Boolean.class,false))throw new IllegalStateException("EXCLUSIVE_V2_DEVELOPMENT_COMPOSITION_REQUIRED");
        PortableDevelopmentGuard.configured(env); // Existing localhost + developer-schema parser; no credentials disclosed.
    }
    public static Map<String,byte[]> sources(Path directory){
        try{var root=directory.toRealPath();if(!Files.isDirectory(root))throw new IllegalStateException();var result=new TreeMap<String,byte[]>();SeasonCompatibilityCandidate.baseline().forEach((k,v)->result.put(k,v.getBytes(StandardCharsets.UTF_8)));
            for(String script:List.of(SeasonRegistrationCandidate.V8,SeasonRegistrationCandidate.V9)){Path file=root.resolve(script.replace(".sql",".READY-FOR-REVIEW.sql")).toRealPath();if(!file.getParent().equals(root))throw new IllegalStateException();result.put(script,Files.readAllBytes(file));}SeasonRegistrationCandidate.inventory(result);return Collections.unmodifiableMap(result);
        }catch(Exception failure){throw new IllegalStateException("V2_APPROVED_SOURCE_INVENTORY_REQUIRED");}
    }
    public static WorkflowRuntimeReady verify(Environment env,EntityManager em,PlatformTransactionManager manager,DataSource ds){
        approval(env);WorkflowSchemaVerifier.unit(em,manager,ds);
        var sources=sources(Path.of(env.getRequiredProperty("sporthub.workflow.v2.candidate-directory")));
        PortableDevelopmentGuard.connection(env,ds,false);
        TournamentStartSchemaVerifier.Ready extension=null;
        if(env.getProperty("sporthub.tournament.start.rollout-approved",Boolean.class,false))extension=TournamentStartSchemaVerifier.verifyUnit(env,em,(org.springframework.orm.jpa.JpaTransactionManager)manager,ds,sources);
        else WorkflowSchemaVerifier.verify(new JdbcTemplate(ds)::queryForList,sources,PortableDevelopmentGuard.configured(env).schema(),env.getRequiredProperty("spring.datasource.username"));
        return new WorkflowRuntimeReady(em,sources,extension);
    }
    public TournamentStartSchemaVerifier.Ready startReady(){return startReady;}
    public void requireUnit(EntityManager candidate){if(candidate!=em)throw new IllegalStateException("V2_PERSISTENCE_PROXY_CHANGED");}
    public Map<String,byte[]> sources(){var copy=new TreeMap<String,byte[]>();sources.forEach((k,v)->copy.put(k,v.clone()));return Collections.unmodifiableMap(copy);}
}
