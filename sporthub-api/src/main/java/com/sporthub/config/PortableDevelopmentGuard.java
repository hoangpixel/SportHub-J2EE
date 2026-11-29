package com.sporthub.config;

import java.net.URI;
import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** dev only: developer-owned schema, shared local credentials, no fixed UUID or DDL helper. */
public final class PortableDevelopmentGuard {
    public static final String PROFILE="dev";
    public enum Plan { FRESH, UPGRADE_V4, UPGRADE_V5, UPGRADE_V6, VALIDATE }
    public record Target(String url,String schema,int port) {}
    public record Applied(String version,String script,int checksum,boolean success,String type) {}
    private PortableDevelopmentGuard(){}
    public static boolean active(Environment env){return Arrays.asList(profiles(env)).contains(PROFILE);}
    private static String[] profiles(Environment env){return env.getActiveProfiles().length==0?env.getDefaultProfiles():env.getActiveProfiles();}
    public static Target configured(Environment env){
        require(active(env)&&Arrays.stream(profiles(env)).allMatch(PROFILE::equals),"Use dev alone; owner/prod profiles cannot be combined");
        require("validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))&&env.getProperty("spring.flyway.enabled",Boolean.class,true),"Flyway and Hibernate validation required");
        require(!env.getProperty("sporthub.rank.seasons.enabled",Boolean.class,false)&&!env.getProperty("sporthub.rank.seasons.rollout-approved",Boolean.class,false),"Season must stay disabled");
        require(!env.containsProperty("spring.datasource.hikari.connection-init-sql")&&!env.containsProperty("spring.flyway.init-sqls"),"Initialization SQL forbidden");
        String url=env.getProperty("spring.datasource.url");
        try{
            require(url!=null&&url.startsWith("jdbc:mysql://"),"Explicit MySQL URL required");var uri=URI.create(url.substring(5));
            require(Set.of("localhost","127.0.0.1").contains(uri.getHost())&&uri.getUserInfo()==null&&uri.getFragment()==null,"Loopback MySQL only");
            int port=uri.getPort()==-1?3306:uri.getPort();require(port>0&&port<=65535,"Invalid MySQL port");
            String schema=uri.getPath().substring(1);require(schema.matches("sporthub_dev_[a-z0-9][a-z0-9_]{0,40}"),"Use developer-owned sporthub_dev_* schema; owner/application schemas forbidden");
            if(uri.getQuery()!=null)for(String part:uri.getQuery().split("&")){
                String[] pair=part.split("=",2);String key=pair[0].toLowerCase(Locale.ROOT);
                require(Set.of("usessl","sslmode","allowpublickeyretrieval","servertimezone","connectiontimezone","characterencoding","connectioncollation").contains(key),"Unsafe JDBC option");
                if(key.equals("servertimezone")||key.equals("connectiontimezone")){
                    require(pair.length==2&&!pair[1].isBlank(),"Explicit valid JDBC timezone required");
                    try{java.time.ZoneId.of(pair[1]);}catch(java.time.DateTimeException invalid){throw new IllegalStateException("Invalid JDBC timezone");}
                }
            }
            String runtime=env.getProperty("spring.datasource.username");
            require(validUser(runtime)&&nonblank(env.getProperty("spring.datasource.password")),"Explicit development credentials required");
            require(!env.containsProperty("spring.flyway.url")&&!env.containsProperty("spring.flyway.user")&&!env.containsProperty("spring.flyway.password"),"Dev Flyway must use the application datasource credentials");
            return new Target(url,schema,port);
        }catch(IllegalArgumentException|NullPointerException e){throw new IllegalStateException("Invalid explicit dev database configuration");}
    }
    private static boolean nonblank(String s){return s!=null&&!s.isBlank()&&!s.contains(String.valueOf((char)36)+"{");}
    private static boolean validUser(String s){return nonblank(s)&&s.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}");}
    public static void connection(Environment env,DataSource ds,boolean migrator){
        Target target=configured(env);String expected=env.getProperty("spring.datasource.username");
        try(var c=ds.getConnection();var st=c.createStatement()){
            require(target.url().equals(c.getMetaData().getURL())&&target.schema().equals(c.getCatalog()),"Effective datasource target mismatch");
            try(var r=st.executeQuery("SELECT VERSION(),@@port,DATABASE(),CURRENT_USER(),CURRENT_ROLE(),@@mandatory_roles,@@partial_revokes,@@foreign_key_checks,@@unique_checks,@@sql_mode")){
                require(r.next(),"Missing connection identity");var version=Pattern.compile("8\\.0\\.(\\d+)(?:[-+].*)?").matcher(r.getString(1));
                require(version.matches()&&Integer.parseInt(version.group(1))>=16&&r.getInt(2)==target.port()&&target.schema().equals(r.getString(3)),"MySQL8.0.16+ and configured schema/port required");
                String principal=r.getString(4);require(principal!=null&&principal.startsWith(expected+"@")&&"NONE".equals(r.getString(5))&&Set.of("","NONE").contains(r.getString(6))&&r.getInt(7)==0,"Identity/roles/grant pattern mode rejected");
                require(r.getInt(8)==1&&r.getInt(9)==1&&r.getString(10).contains("NO_ENGINE_SUBSTITUTION")&&(r.getString(10).contains("STRICT_TRANS_TABLES")||r.getString(10).contains("STRICT_ALL_TABLES")),"Strict database session required");
            }
            try(var q=c.prepareStatement("SELECT DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?")){
                q.setString(1,target.schema());try(var r=q.executeQuery()){require(r.next()&&"utf8mb4".equals(r.getString(1))&&"utf8mb4_0900_ai_ci".equals(r.getString(2)),"utf8mb4/utf8mb4_0900_ai_ci required");}
            }
        }catch(SQLException failure){throw new IllegalStateException("Local-dev connection preflight failed; provider details withheld");}
    }
    public static Plan plan(List<Applied> history,int objectCount,SortedMap<String,String> sources,boolean upgrade){
        RuntimeMigrationManifest.requireSources(sources);
        if(history.isEmpty()){require(objectCount==0,"Unknown/populated database without trusted history");return Plan.FRESH;}
        require(history.size()==4||history.size()==5||history.size()==6||history.size()==7,"Partial/conflicting migration history requires manual review");int i=0;
        for(var entry:sources.entrySet()){
            if(i==history.size())break;var row=history.get(i++);
            require(Integer.toString(i).equals(row.version())&&entry.getKey().equals(row.script())&&row.success()&&"SQL".equals(row.type())
                &&row.checksum()==MembershipMigrationManifest.checksum(entry.getKey(),entry.getValue()),"History/source checksum or identity mismatch");
        }
        require(history.size()<=sources.size(),"Applied history exceeds approved target");
        if(history.size()==sources.size())return Plan.VALIDATE;
        require(upgrade,"Existing schema requires explicit matching target consent; V1-V4 also requires legacy V5 consent");return history.size()==4?Plan.UPGRADE_V4:history.size()==5?Plan.UPGRADE_V5:Plan.UPGRADE_V6;
    }
    static boolean upgradeApproved(Environment env,int applied){
        // A stale approval never authorizes a later target. The configured target bounds all pending DDL.
        return Set.of("6","7").contains(env.getProperty("spring.flyway.target",""))
            &&(applied!=4||env.getProperty("sporthub.development.upgrade-v4-approved",Boolean.class,false));
    }
    static List<Applied> history(JdbcTemplate jdbc){
        Integer exists=jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'",Integer.class);
        if(Integer.valueOf(0).equals(exists))return List.of();
        return jdbc.query("SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank",(r,n)->new Applied(r.getString(1),r.getString(2),r.getInt(3),r.getBoolean(4),r.getString(5)));
    }
    static int objects(JdbcTemplate jdbc){
        int count=0;for(String[] item:new String[][]{{"TABLES","TABLE_SCHEMA"},{"TRIGGERS","TRIGGER_SCHEMA"},{"ROUTINES","ROUTINE_SCHEMA"},{"EVENTS","EVENT_SCHEMA"}})
            count+=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema."+item[0]+" WHERE "+item[1]+"=DATABASE()",Integer.class));return count;
    }
    static void migrate(Environment env,DataSource runtime,Flyway flyway){
        Target target=configured(env);var config=flyway.getConfiguration();var migration=config.getDataSource();
        require(migration==runtime&&config.isCleanDisabled()&&!config.isBaselineOnMigrate()&&!config.isCreateSchemas()&&!config.isOutOfOrder()&&config.isValidateOnMigrate()
            &&"flyway_schema_history".equals(config.getTable())&&config.getSchemas().length==0&&config.getDefaultSchema()==null&&config.getTarget()!=null&&Set.of("6","7").contains(config.getTarget().getVersion())&&config.getTarget().getVersion().equals(env.getProperty("spring.flyway.target","6"))
            &&config.getLocations().length==1&&"classpath:db/migration".equals(config.getLocations()[0].getDescriptor())&&!env.getProperty("spring.flyway.skip-executing-migrations",Boolean.class,false),"Unapproved Flyway configuration");
        connection(env,runtime,false);
        var inventory=RuntimeMigrationManifest.all(env);SafeFlywayConfiguration.requireInventory(flyway.info().all(),inventory);
        var jdbc=new JdbcTemplate(migration);var history=history(jdbc);
        var sources=RuntimeMigrationManifest.through(env,history.size()==7?7:Integer.parseInt(config.getTarget().getVersion()));
        Plan plan=plan(history,history.isEmpty()?objects(jdbc):0,sources,upgradeApproved(env,history.size()));
        var privileges=developmentPrivileges(jdbc.query("SHOW GRANTS FOR CURRENT_USER()",(r,n)->r.getString(1)),target.schema(),"root".equals(env.getProperty("spring.datasource.username")),plan!=Plan.VALIDATE);
        if(plan!=Plan.VALIDATE)require(privileges.contains("SUPER")||!Boolean.TRUE.equals(jdbc.queryForObject("SELECT @@log_bin",Boolean.class))||Boolean.TRUE.equals(jdbc.queryForObject("SELECT @@log_bin_trust_function_creators",Boolean.class)),"MySQL trigger privilege prerequisite unavailable; no global settings are changed");
        if(plan!=Plan.VALIDATE){
            if(history.size()<6)TournamentSchemaVerifier.requireNoObjects(jdbc::queryForList);
            if(sources.size()==7)TournamentLocationCandidate.requireNoObjects(jdbc::queryForList);
            if(plan==Plan.UPGRADE_V4)require(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('team_members','team_membership_audits','team_membership_schema_triggers')",Integer.class)==0,"Conflicting Membership objects");
        }
        if(plan==Plan.UPGRADE_V4||plan==Plan.UPGRADE_V5)TournamentSchemaVerifier.verifyParents(jdbc::queryForList);
        // Verify existing Membership BEFORE upgrade DDL; do not operate on a drifted V5.
        if(plan==Plan.UPGRADE_V5)MembershipSchemaVerifier.verifyDevelopment(env,runtime,MembershipMigrationManifest.load(env));
        if(plan==Plan.UPGRADE_V6)MembershipSchemaVerifier.verifyDevelopment(env,runtime,RuntimeMigrationManifest.load(env));
        executePlan(plan,flyway,sources.size()-(history.isEmpty()?0:history.size()));
        require(plan(history(jdbc),0,sources,false)==Plan.VALIDATE,"Migration postflight failed");
        MembershipSchemaVerifier.verifyDevelopment(env,runtime,sources);
    }
    static void executePlan(Plan plan,Flyway flyway){
        executePlan(plan,flyway,plan==Plan.FRESH?6:plan==Plan.UPGRADE_V4?2:1);
    }
    static void executePlan(Plan plan,Flyway flyway,int expected){
        if(plan==Plan.VALIDATE){flyway.validate();return;}
        require(expected>0&&expected<=7,"Invalid migration scope");
        require(flyway.migrate().migrationsExecuted==expected,"Unexpected migration count; STOP without retry");
        flyway.validate();
    }
    /** Dev-only privilege coverage. Root/global grants never authorize another datasource target. */
    static Set<String> developmentPrivileges(List<String> grants,String schema,boolean root,boolean ddl){
        var required=new HashSet<>(Set.of("SELECT","INSERT","UPDATE","DELETE","SHOW VIEW"));
        if(ddl)required.addAll(Set.of("CREATE","ALTER","INDEX","REFERENCES","TRIGGER","CREATE VIEW"));
        var have=new HashSet<String>();String tick=String.valueOf((char)96);
        for(String grant:grants){
            int on=grant.indexOf(" ON "),to=grant.indexOf(" TO ");
            require(grant.startsWith("GRANT ")&&on>0&&to>on,"Unverifiable development grants");
            String scope=grant.substring(on+4,to).replace(tick,"");
            boolean own=scope.equals(schema+".*")||scope.equals(schema.replace("_",String.valueOf((char)92)+"_")+".*");
            var permissions=new HashSet<>(Arrays.asList(grant.substring(6,on).split(",\\s*")));
            if(scope.equals("*.*"))require(root||permissions.equals(Set.of("USAGE")),"Global privileges allowed only for explicit local root development");
            else require(root||own,"Development grant outside selected schema");
            if(own||(root&&scope.equals("*.*"))){
                if(permissions.contains("ALL PRIVILEGES")){have.addAll(required);if(root&&scope.equals("*.*"))have.add("SUPER");}
                else have.addAll(permissions);
            }
        }
        require(have.containsAll(required),"Missing development database privileges");return have;
    }
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
