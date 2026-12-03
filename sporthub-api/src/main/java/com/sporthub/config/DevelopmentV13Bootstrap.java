package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Team-owned local development only: empty -> selected V14/V15, verified prefix -> selected forward target, complete -> validate.
 * Never resumes a partial installation. Business composition requires a separate explicit runtime opt-in. */
public final class DevelopmentV13Bootstrap {
    public static final String ENABLED="sporthub.development.auto-migrate-v13";
    public static final String VALIDATE_ONLY="sporthub.development.v13-validate-only";
    private DevelopmentV13Bootstrap(){}
    public static boolean validSchema(String s){return s!=null&&s.length()<=64&&!s.isBlank()&&!s.endsWith(" ")&&s.chars().allMatch(c->c>31&&c<65536&&c!=127&&c!='/'&&c!='\\'&&c!='.'&&c!='`')&&!Set.of("mysql","information_schema","performance_schema","sys").contains(s.toLowerCase(Locale.ROOT));}
    public static boolean runtime(Environment env){return enabled(env)&&env.getProperty("sporthub.development.team-rank-runtime",Boolean.class,env.getProperty("TEAM_RANK_RUNTIME_ENABLED",Boolean.class,false));}
    static TournamentResultSchemaVerifier.Target runtimeTarget(Environment env,DataSource ds){var query=new JdbcTemplate(ds);return installedTarget(query,identity(env,ds,query));}
    public static boolean enabled(Environment env){return env.getProperty(ENABLED,Boolean.class,env.getProperty("DB_AUTO_MIGRATE_V13",Boolean.class,false));}
    static int target(Environment env){return BatchSchemaVerifier.enabled(env)?15:14;}
    static Map<String,byte[]> sources(Environment env){var result=new LinkedHashMap<>(sources());if(BatchSchemaVerifier.enabled(env))result.put(BatchSchemaVerifier.SCRIPT,BatchSchemaVerifier.source());return Collections.unmodifiableMap(result);}
    static PortableDevelopmentGuard.Target configured(Environment env){
        require(enabled(env)&&!DevelopmentAutoMigration.enabled(env)&&!LocalV12StartupTest.enabled(env)
            &&!LocalV12Application.enabled(env)&&!FreshLineageInstallationGate.requested(env)
            &&!env.containsProperty(RuntimeMigrationSelection.LINEAGE)&&!env.containsProperty(V12RolloutPreparation.OPERATION),"MODE_CONFLICT");
        var target=PortableDevelopmentGuard.configured(env);
        require(validSchema(target.schema()),"DEDICATED_DEVELOPMENT_SCHEMA_REQUIRED");
        require(!"root".equalsIgnoreCase(env.getProperty("spring.datasource.username"))||target.port()==3306,"ROOT_REQUIRES_LOCAL_PORT_3306");
        require(!env.containsProperty("spring.flyway.target")||Integer.toString(target(env)).equals(env.getProperty("spring.flyway.target")),"TARGET_MUST_MATCH_SELECTED_LINEAGE");
        require("never".equals(env.getProperty("spring.sql.init.mode")),"SQL_INIT_FORBIDDEN");
        for(String flag:List.of("sporthub.workflow.v2.enabled","sporthub.workflow.v2.rollout-approved",
            "sporthub.tournament.start.rollout-approved","sporthub.tournament.results.enabled",
            "sporthub.tournament.results.rollout-approved","sporthub.development-demo.enabled"))
            require(!env.getProperty(flag,Boolean.class,false),"BUSINESS_WRITER_REQUIRES_SEPARATE_READINESS");
        return target;
    }
    static Map<String,byte[]> sources(){
        var sources=new LinkedHashMap<>(RuntimeMigrationSelection.repositorySources());
        require(sources.putIfAbsent(RankTerminalSchemaVerifier.SCRIPT,RankTerminalSchemaVerifier.source())==null,"DUPLICATE_V13");
        require(sources.putIfAbsent(SeasonTimeSchemaVerifier.SCRIPT,SeasonTimeSchemaVerifier.source())==null,"DUPLICATE_V14");
        require(sources.size()==14,"EXACT_FOURTEEN_SOURCES_REQUIRED");return Collections.unmodifiableMap(sources);
    }
    static void history(Map<String,byte[]> sources,List<SeasonRegistrationCandidate.Applied> rows){
        var expected=new LinkedHashMap<>(sources());if(sources.containsKey(BatchSchemaVerifier.SCRIPT))expected.put(BatchSchemaVerifier.SCRIPT,BatchSchemaVerifier.source());
        require(sources.keySet().equals(expected.keySet())&&sources.entrySet().stream().allMatch(e->Arrays.equals(e.getValue(),expected.get(e.getKey()))),"SOURCE_IDENTITY_CHANGED");
        require(rows.isEmpty()||rows.size()==13||rows.size()==14||rows.size()==15&&sources.containsKey(BatchSchemaVerifier.SCRIPT),"PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
        int i=0;for(var entry:sources.entrySet()){
            if(i==rows.size())break;var row=rows.get(i++);
            require(row.rank()==i&&Integer.toString(i).equals(row.version())&&entry.getKey().equals(row.script())&&row.success()&&"SQL".equals(row.type())
                &&row.checksum()==MembershipMigrationManifest.checksum(entry.getKey(),new String(entry.getValue(),StandardCharsets.UTF_8)),"HISTORY_CHECKSUM_OR_STATUS_MISMATCH");
        }
    }
    private static TournamentResultSchemaVerifier.Target identity(Environment env,DataSource ds,JdbcTemplate query){
        var configured=configured(env);PortableDevelopmentGuard.connection(env,ds,false);
        var row=query.queryForMap(TournamentResultSchemaVerifier.IDENTITY);
        var target=new TournamentResultSchemaVerifier.Target(configured.schema(),env.getRequiredProperty("spring.datasource.username"),
            WorkflowSchemaVerifier.text(row,"uuid"),WorkflowSchemaVerifier.text(row,"version"),configured.port(),configured.url(),WorkflowSchemaVerifier.text(row,"principal"));
        FreshLineageInstallationGate.identity(query,target);
        var grants=query.query("SHOW GRANTS FOR CURRENT_USER()",(r,n)->r.getString(1));
        requireGrants(grants,target.schema(),target.user());
        // Non-root remains schema scoped. Explicit local root may have global administrative grants.
        FreshLineageInstallationGate.privileges(query,target);return target;
    }
    static void requireGrants(List<String> grants,String schema,String user){
        if(!"root".equals(user)){
            require(grants.stream().noneMatch(g->g.contains("WITH GRANT OPTION")),"GRANT_OPTION_FORBIDDEN");
            requireExactSchemaGrants(grants,schema);
        }
        PortableDevelopmentGuard.developmentPrivileges(grants,schema,"root".equals(user),true);
    }
    static TournamentResultSchemaVerifier.Target installedTarget(JdbcTemplate query,TournamentResultSchemaVerifier.Target target){
        if(!"root".equals(target.user()))return target;
        // An installed schema may belong to a separate migrator. Never assume root owns its objects.
        var rows=DevelopmentAutoMigration.history(query);var selected=new LinkedHashMap<>(sources());if(rows.size()==15)selected.put(BatchSchemaVerifier.SCRIPT,BatchSchemaVerifier.source());history(selected,rows);require(rows.size()==13||rows.size()==14||rows.size()==15,"COMPLETE_SUPPORTED_HISTORY_REQUIRED");
        var views=query.queryForList("SELECT DEFINER FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='team_membership_schema_triggers'");
        require(views.size()==1,"METADATA_VIEW_REQUIRED");
        return new TournamentResultSchemaVerifier.Target(target.schema(),target.user(),target.uuid(),target.version(),target.port(),target.url(),WorkflowSchemaVerifier.text(views.getFirst(),"DEFINER"),target.serverPort());
        // The full verifier subsequently checks this exact definer, view body, trigger inventory and bodies.
    }
    static void requireExactSchemaGrants(List<String> grants,String schema){
        String exact="`"+schema.replace("%","\\%").replace("_","\\_")+"`.*";
        for(String grant:grants){
            if(grant.startsWith("GRANT USAGE ON *.* TO ")&&!grant.contains("WITH GRANT OPTION"))continue;
            int on=grant.indexOf(" ON "),to=grant.indexOf(" TO ");
            require(on>0&&to>on&&exact.equals(grant.substring(on+4,to))&&!grant.contains("WITH GRANT OPTION"),"EXACT_ESCAPED_SCHEMA_GRANT_REQUIRED");
        }
    }
    public static void verifyInstalled(Environment env,DataSource ds){
        var query=new JdbcTemplate(ds);var target=identity(env,ds,query);var sources=sources(env);
        var rows=DevelopmentAutoMigration.history(query);history(sources,rows);require(rows.size()==13||rows.size()==14||rows.size()==15&&BatchSchemaVerifier.enabled(env),"COMPLETE_SUPPORTED_HISTORY_REQUIRED");
        target=installedTarget(query,target);
        TournamentUnrankedSchemaVerifier.verifyForward(query::queryForList,RuntimeMigrationSelection.sources(),sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),target,
            new String(sources.get(RankTerminalSchemaVerifier.SCRIPT),StandardCharsets.UTF_8),rows.size()>=14,rows.size()==15);
    }
    static void execute(Environment env,DataSource ds,Flyway flyway,AtomicBoolean attempted){
        require(attempted.compareAndSet(false,true),"ATTEMPT_USED_STOP_WITHOUT_RETRY");String stage="CONFIGURATION";
        try{
            configured(env);var c=flyway.getConfiguration();RuntimeMigrationSelection.requireSelection(env,c);
            require(c.getDataSource()==ds&&c.isCleanDisabled()&&!c.isBaselineOnMigrate()&&!c.isCreateSchemas()&&!c.isOutOfOrder()&&c.isValidateOnMigrate()
                &&!c.isSkipExecutingMigrations()&&!c.isMixed()&&!c.isGroup()&&(c.getInitSql()==null||c.getInitSql().isBlank())
                &&(c.getCherryPick()==null||c.getCherryPick().length==0)&&c.getSchemas().length==0&&c.getDefaultSchema()==null
                &&"flyway_schema_history".equals(c.getTable())&&c.getTarget()!=null&&Integer.toString(target(env)).equals(c.getTarget().getVersion())
                &&c.getLocations().length==1&&"classpath:db/migration".equals(c.getLocations()[0].getDescriptor())
                &&c.getIgnoreMigrationPatterns().length==0&&c.getConnectRetries()==0&&c.getLockRetryCount()==0
                &&!env.containsProperty("spring.flyway.ignore-migration-patterns"),"FLYWAY_CONFIGURATION_CHANGED");
            stage="IDENTITY";var query=new JdbcTemplate(ds);var target=identity(env,ds,query);var sources=sources(env);
            stage="HISTORY";var rows=DevelopmentAutoMigration.history(query);history(sources,rows);
            if(!rows.isEmpty()){
                stage="VERIFY_INSTALLED";verifyInstalled(env,ds);if(rows.size()==target(env)){flyway.validate();return;}
                require(!env.getProperty(VALIDATE_ONLY,Boolean.class,false),"VALIDATE_ONLY_BLOCKS_V14_UPGRADE");
                target=installedTarget(query,target);FreshLineageInstallationGate.identity(query,target);
                ((Session)c.getCallbacks()[0]).bind(target,rows.size()+1);
                stage="UPGRADE_V"+target(env);require(flyway.migrate().migrationsExecuted==target(env)-rows.size(),"EXACT_SELECTED_FORWARD_COUNT_REQUIRED");
                verifyInstalled(env,ds);require(DevelopmentAutoMigration.history(query).size()==target(env),"INCOMPLETE_SELECTED_LINEAGE");flyway.validate();return;
            }
            require(!env.getProperty(VALIDATE_ONLY,Boolean.class,false),"VALIDATE_ONLY_REQUIRES_INSTALLED_V13");
            stage="EMPTY_SCHEMA";FreshLineageInstallationGate.empty(query);
            stage="SOURCE_INVENTORY";var inventory=flyway.info().all();require(inventory.length==target(env)&&flyway.info().applied().length==0,"SOURCE_INVENTORY_CHANGED");
            int i=0;for(var e:sources.entrySet()){var row=inventory[i++];require(row.getVersion()!=null&&Integer.toString(i).equals(row.getVersion().getVersion())&&e.getKey().equals(row.getScript())&&row.getState()==MigrationState.PENDING&&Objects.equals(row.getChecksum(),MembershipMigrationManifest.checksum(e.getKey(),new String(e.getValue(),StandardCharsets.UTF_8))),"PENDING_SOURCE_CHANGED");}
            FreshLineageInstallationGate.identity(query,target);FreshLineageInstallationGate.empty(query);
            ((Session)c.getCallbacks()[0]).bind(target,1);
            stage="MIGRATE";require(flyway.migrate().migrationsExecuted==target(env),"MIGRATION_COUNT_MISMATCH");
            stage="VERIFY_INSTALLED";verifyInstalled(env,ds);flyway.validate();
        }catch(RuntimeException failure){throw FreshLineageInstallationGate.diagnostic("DEV_V13_"+stage,failure);}
    }
    static Callback callback(Environment env){configured(env);return new Session();}
    static boolean validateIfComplete(Flyway flyway,int installed){
        require(installed==13||installed==14,"COMPLETE_SUPPORTED_HISTORY_REQUIRED");
        // Standalone validate rejects pending V14. For13, migrate performs its own
        // validateOnMigrate after our complete source/history/schema preflight.
        if(installed==13)return false;flyway.validate();return true;
    }
    static boolean callbackMatches(Callback[] callbacks){return callbacks.length==1&&callbacks[0] instanceof Session;}
    private static final class Session implements Callback {
        private TournamentResultSchemaVerifier.Target target;private int next=1;
        void bind(TournamentResultSchemaVerifier.Target value,int first){require(target==null,"SESSION_ALREADY_BOUND");target=value;next=first;}
        public String getCallbackName(){return "team-dev-v13-verified-session";}
        public boolean supports(Event event,Context c){return event==Event.BEFORE_EACH_MIGRATE;}
        public boolean canHandleInTransaction(Event event,Context c){return true;}
        public void handle(Event event,Context c){
            require(target!=null&&c.getMigrationInfo()!=null&&Integer.toString(next).equals(c.getMigrationInfo().getVersion().getVersion()),"MIGRATION_SESSION_OR_ORDER_CHANGED");
            LocalDevelopmentV11Upgrade.verifyMigrationConnection(c.getConnection(),target); // Includes actual UTC on this exact connection.
            var query=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(c.getConnection(),true));
            if(next==12)TournamentResultSchemaVerifier.verify(query::queryForList,RuntimeMigrationSelection.sources(),RuntimeMigrationSelection.sources().get(TournamentResultSchemaVerifier.SCRIPT),target);
            if(next==13)TournamentUnrankedSchemaVerifier.verify(query::queryForList,RuntimeMigrationSelection.sources(),RuntimeMigrationSelection.repositorySources().get(TournamentUnrankedSchemaVerifier.SCRIPT),target);
            if(next==14)TournamentUnrankedSchemaVerifier.verifyForward(query::queryForList,RuntimeMigrationSelection.sources(),RuntimeMigrationSelection.repositorySources().get(TournamentUnrankedSchemaVerifier.SCRIPT),target,new String(RankTerminalSchemaVerifier.source(),StandardCharsets.UTF_8));
            if(next==15)TournamentUnrankedSchemaVerifier.verifyForward(query::queryForList,RuntimeMigrationSelection.sources(),RuntimeMigrationSelection.repositorySources().get(TournamentUnrankedSchemaVerifier.SCRIPT),target,new String(RankTerminalSchemaVerifier.source(),StandardCharsets.UTF_8),true);
            next++;
        }
    }
    private static void require(boolean ok,String code){if(!ok)throw new IllegalStateException("DEV_V13:"+code);}
}
