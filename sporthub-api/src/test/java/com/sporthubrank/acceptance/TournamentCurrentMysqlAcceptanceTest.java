package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import com.sporthub.dto.request.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.entity.Sport;
import com.sporthub.exception.ConflictException;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.EloPolicy;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

/** REAL MySQL scenarios, never executed by ordinary tests. No application context/server. */
@EnabledIfSystemProperty(named=PROPERTY,matches=CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class TournamentCurrentMysqlAcceptanceTest {
    MySQLContainer<?> mysql; BoundDataSource bootstrap,migrator,fixture,runtime; Unit unit;
    SortedMap<String,byte[]> sources; List<SeasonCompatibilityCandidate.Applied> prefix;
    record F(long sport,long owner,long player,long other,long team,long tournament){}
    @BeforeAll void install()throws Exception {
        sources=sources();consent();
        try {
            mysql=container();mysql.start();var target=new Target(mysql);
            bootstrap=datasource(target,Identity.BOOTSTRAP,mysql.getPassword());
            assertEquals(0,number(bootstrap,"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"));
            assertEquals(List.of("utf8mb4","utf8mb4_0900_ai_ci"),rows(bootstrap,"SELECT DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()").getFirst());
            var passwords=new EnumMap<Identity,String>(Identity.class);
            for(var id:List.of(Identity.MIGRATOR,Identity.FIXTURE,Identity.RUNTIME))passwords.put(id,UUID.randomUUID().toString().replace("-",""));
            provision(bootstrap,passwords);migrator=datasource(target,Identity.MIGRATOR,passwords.get(Identity.MIGRATOR));
            verifyGrants(migrator);
            assertEquals(7,flyway(migrator,sources,7).migrate().migrationsExecuted);flyway(migrator,sources,7).validate();prefix=history(migrator);
            assertEquals(1,flyway(migrator,sources,8).migrate().migrationsExecuted);flyway(migrator,sources,8).validate();
            var through8=new TreeMap<>(sources);through8.remove(TournamentRegistrationCandidate.SCRIPT);
            assertEquals(SeasonCompatibilityCandidate.History.REVIEWED_V8,SeasonCompatibilityCandidate.history(through8,history(migrator)));
            assertEquals(1,flyway(migrator,sources,9).migrate().migrationsExecuted);flyway(migrator,sources,9).validate();
            assertEquals(TournamentRegistrationCandidate.History.REVIEWED_V9,TournamentRegistrationCandidate.history(sources,history(migrator)));
            assertEquals(prefix,history(migrator).subList(0,7));TournamentCurrentMysqlMetadata.verify(migrator,sources);
            scenarioGrants(bootstrap);fixture=datasource(target,Identity.FIXTURE,passwords.get(Identity.FIXTURE));runtime=datasource(target,Identity.RUNTIME,passwords.get(Identity.RUNTIME));
            verifyGrants(fixture);verifyGrants(runtime);assertRuntimeGrants();bootstrap.retire();migrator.retire();unit=new Unit(runtime);
        } catch(Exception|Error failure){try{close();}catch(Exception cleanup){failure.addSuppressed(cleanup);}throw failure;}
    }
    @AfterAll void close(){try{if(unit!=null){unit.close();unit=null;}}finally{for(var ds:Arrays.asList(bootstrap,migrator,fixture,runtime))if(ds!=null)ds.retire();if(mysql!=null)mysql.stop();}}
    @AfterEach void logout(){SecurityContextHolder.clearContext();}
    void assertRuntimeGrants()throws Exception {
        var grants=rows(runtime,"SHOW GRANTS").stream().map(r->r.getFirst().toString().toUpperCase(Locale.ROOT)).toList();
        assertFalse(grants.stream().anyMatch(s->s.contains("ALL PRIVILEGES")||s.contains("GRANT OPTION")||s.contains("CREATE ")||s.contains("ALTER ")||s.contains("DROP ")||s.contains("UPDATE ON *.*")));
        assertThrows(SQLException.class,()->sql(runtime,"UPDATE user_sport_ranks SET rating_points=rating_points WHERE 1=0"));
        assertThrows(SQLException.class,()->sql(runtime,"UPDATE tournament_registration_audits SET reason=reason WHERE 1=0"));
    }
    static void login(long user){var p=new CustomUserDetails(user,"container-fixture","fixture@test.invalid","",true,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p,null,p.getAuthorities()));}
    static String uuid(){return UUID.randomUUID().toString();}
    long user(Connection c)throws Exception {String tag=uuid();return insert(c,"INSERT INTO users(username,email,status,credential_version) VALUES(?,?,'ACTIVE',0)",tag,tag+"@test.invalid");}
    long sport(Connection c)throws Exception{return insert(c,"INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES(?,'ACTIVE',?,30)",uuid(),Timestamp.from(NOW));}
    void grants(Connection c,long user)throws Exception {
        long role=insert(c,"INSERT INTO roles(name) VALUES(?)","T"+uuid().replace("-","").substring(0,20));
        for(String code:List.of("REGISTER_TOURNAMENT","MANAGE_TOURNAMENTS")){
            sql(c,"INSERT IGNORE INTO permissions(code,description) VALUES(?,?)",code,"isolated acceptance fixture");
            long permission=((Number)rows(c,"SELECT id FROM permissions WHERE code=?",code).getFirst().getFirst()).longValue();
            sql(c,"INSERT INTO role_permissions(permission_id,role_id) VALUES(?,?)",permission,role);
        }sql(c,"INSERT INTO user_roles(user_id,role_id) VALUES(?,?)",user,role);
    }
    void rank(Connection c,long user,long sport)throws Exception {sql(c,"INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws) VALUES(?,?,?, ?,0,0,0,0)",user,sport,-17,EloPolicy.tier(-17));}
    F fixture(boolean consent,boolean ranked,boolean matchingSport)throws Exception {
        long sport,owner,player,other,team,tournament;
        try(var c=fixture.getConnection()) {c.setAutoCommit(false);try{
            sport=sport(c);owner=user(c);player=user(c);other=user(c);grants(c,owner);
            team=insert(c,"INSERT INTO teams(name,status,owner_user_id,sport_id) VALUES(?,'ACTIVE',?,?)",uuid(),owner,matchingSport?sport:sport(c));
            tournament=insert(c,"INSERT INTO tournaments(name,start_date,end_date,registration_start,registration_end,max_teams,entry_fee,bracket_type,auto_generate_bracket,break_duration_minutes,is_ranked,rank_eligibility_rule,status,created_by,sport_id) VALUES(?,?,?,?,?,1,0,'SINGLE_ELIMINATION',1,5,1,'ALL_MEMBERS','UPCOMING',?,?)",uuid(),java.sql.Date.valueOf("2026-12-10"),java.sql.Date.valueOf("2026-12-11"),java.sql.Date.valueOf("2026-11-01"),java.sql.Date.valueOf("2026-12-01"),owner,sport);
            if(ranked)rank(c,player,sport);c.commit();
        }catch(Exception failure){c.rollback();throw failure;}}
        F f=new F(sport,owner,player,other,team,tournament);if(consent)accept(f);return f;
    }
    void accept(F f){login(f.owner);unit.membership().execute(new JpaTeamMembershipWriter.Command(uuid(),Operation.INVITE,f.team,f.player,0,0,null));login(f.player);unit.membership().execute(new JpaTeamMembershipWriter.Command(uuid(),Operation.ACCEPT,f.team,f.player,1,1,null));login(f.owner);}
    RankedRegistrationCommandRequest command(F f){return new RankedRegistrationCommandRequest(uuid(),f.team,List.of(f.player));}
    JpaTournamentRegistrationWriter.Receipt submit(F f,RankedRegistrationCommandRequest command){login(f.owner);return unit.writer(unit.em).execute(f.tournament,command);}
    List<List<Object>> snapshots(F f)throws Exception{return rows(fixture,"SELECT * FROM tournament_team_members WHERE tournament_id=? ORDER BY user_id",f.tournament);}
    void absent(F f)throws Exception {for(String table:List.of("tournament_teams","tournament_roster_submissions","tournament_team_members","tournament_registration_audits"))assertEquals(0,number(fixture,"SELECT COUNT(*) FROM "+table+" WHERE tournament_id=?",f.tournament),table);}

    @Test void schemaHistoryMetadataAndPrivileges()throws Exception {assertEquals(prefix,history(fixture).subList(0,7));assertRuntimeGrants();assertEquals(9,history(fixture).size());}
    @Test void submitApproveExactReceiptAndUtcSnapshot()throws Exception {
        F f=fixture(true,true,true);var c=command(f);var before=rows(fixture,"SELECT * FROM user_sport_ranks WHERE sport_id=?",f.sport);var membership=rows(fixture,"SELECT * FROM team_members WHERE team_id=?",f.team);
        var receipt=submit(f,c);assertEquals("PENDING",receipt.registrationStatusAtSubmission());assertEquals("1",receipt.registrationVersionAtSubmission());assertEquals("FROZEN",receipt.captureState());assertEquals(1,receipt.memberCount());assertEquals(-17,receipt.members().getFirst().ratingPointsSnapshot());assertEquals("1",receipt.members().getFirst().membershipGeneration());assertTrue(receipt.commandFingerprint().matches("[0-9A-F]{64}"));
        assertEquals(NOW,utc(rows(fixture,"SELECT submitted_at FROM tournament_roster_submissions WHERE tournament_id=?",f.tournament).getFirst().getFirst()));
        var frozen=snapshots(f);var approval=new RankedRegistrationApprovalRequest(uuid(),1);var writer=unit.writer(unit.em);assertThrows(ConflictException.class,()->writer.approve(f.tournament,Long.parseLong(receipt.entryId()),new RankedRegistrationApprovalRequest(uuid(),2)));var approved=writer.approve(f.tournament,Long.parseLong(receipt.entryId()),approval);assertEquals("APPROVED",approved.newStatus());assertEquals("2",approved.newVersion());assertEquals(approved,writer.approve(f.tournament,Long.parseLong(receipt.entryId()),approval));assertThrows(ConflictException.class,()->writer.approve(f.tournament,Long.parseLong(receipt.entryId()),new RankedRegistrationApprovalRequest(approval.commandId(),2)));assertEquals(receipt,submit(f,c));
        assertEquals(frozen,snapshots(f));assertEquals(before,rows(fixture,"SELECT * FROM user_sport_ranks WHERE sport_id=?",f.sport));assertEquals(membership,rows(fixture,"SELECT * FROM team_members WHERE team_id=?",f.team));assertEquals(2,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));
        assertThrows(ConflictException.class,()->writer.approve(f.tournament,Long.parseLong(receipt.entryId()),new RankedRegistrationApprovalRequest(uuid(),1)));
    }
    @Test void exactRetryChangedPayloadAndNewCommand()throws Exception {F f=fixture(true,true,true);var c=command(f);var r=submit(f,c);assertEquals(r,submit(f,c));assertThrows(ConflictException.class,()->submit(f,new RankedRegistrationCommandRequest(c.commandId(),f.team,List.of(f.other))));assertThrows(ConflictException.class,()->submit(f,command(f)));assertEquals(1,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));}
    @ParameterizedTest @ValueSource(strings={"MEMBERSHIP","RANK","SPORT","OWNER","INACTIVE","GRANT"})
    void invalidEligibilityHasNoRegistration(String failure)throws Exception {
        F f=fixture(!failure.equals("MEMBERSHIP"),!failure.equals("RANK"),!failure.equals("SPORT"));
        if(failure.equals("INACTIVE"))sql(fixture,"UPDATE users SET status='INACTIVE' WHERE id=?",f.owner);
        if(failure.equals("GRANT"))sql(fixture,"DELETE FROM user_roles WHERE user_id=?",f.owner);
        login(failure.equals("OWNER")?f.other:f.owner); // JWT ROLE_ADMIN deliberately grants no persisted authority.
        assertThrows(RuntimeException.class,()->unit.writer(unit.em).execute(f.tournament,command(f)));absent(f);
    }
    @Test void acceptedRetryRechecksRevokedAuthorization()throws Exception {F f=fixture(true,true,true);var c=command(f);submit(f,c);sql(fixture,"DELETE FROM user_roles WHERE user_id=?",f.owner);assertThrows(SecurityException.class,()->submit(f,c));}
    @ParameterizedTest @ValueSource(strings={"SNAPSHOT","FREEZE","AUDIT","FLUSH"})
    void injectedJpaFailureRollsBackAllRows(String point)throws Exception {
        F f=fixture(true,true,true);var c=command(f);AtomicInteger flush=new AtomicInteger();
        EntityManager intercepted=intercept(unit.em,(method,args,result)->{
            if(method.equals("persist")&&args[0] instanceof TournamentRosterMemberEntity&&point.equals("SNAPSHOT"))throw new IllegalStateException("INJECTED_SNAPSHOT");
            if(method.equals("persist")&&args[0] instanceof TournamentRegistrationAuditEntity&&point.equals("AUDIT"))throw new IllegalStateException("INJECTED_AUDIT");
            if(method.equals("flush")){int n=flush.incrementAndGet();if(point.equals("FREEZE")&&n==4||point.equals("FLUSH")&&n==5)throw new IllegalStateException("INJECTED_FLUSH");}
        });login(f.owner);assertThrows(RuntimeException.class,()->unit.writer(intercepted).execute(f.tournament,c));absent(f);assertNotNull(submit(f,c));
    }
    @Test void lostAcknowledgmentAfterActualCommitReconcilesOriginalCommand()throws Exception {F f=fixture(true,true,true);var c=command(f);unit.manager.loseAcknowledgment.set(true);assertThrows(RuntimeException.class,()->submit(f,c));assertEquals(1,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));var r=submit(f,c);assertEquals(c.commandId(),r.commandId());assertEquals(r,submit(f,c));}
    @Test void appendOnlyAndFrozenTriggersAndCompositeFk()throws Exception {F f=fixture(true,true,true);var r=submit(f,command(f));
        assertThrows(SQLException.class,()->sql(fixture,"UPDATE tournament_team_members SET rating_points_snapshot=rating_points_snapshot+1 WHERE tournament_id=?",f.tournament));
        assertThrows(SQLException.class,()->sql(fixture,"DELETE FROM tournament_team_members WHERE tournament_id=?",f.tournament));
        assertThrows(SQLException.class,()->sql(fixture,"DELETE FROM tournament_roster_submissions WHERE tournament_id=?",f.tournament));
        assertThrows(SQLException.class,()->sql(fixture,"UPDATE tournament_registration_audits SET command_fingerprint=REPEAT('A',64) WHERE tournament_id=?",f.tournament));
        assertThrows(SQLException.class,()->sql(fixture,"DELETE FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));
        assertThrows(SQLException.class,()->sql(fixture,"UPDATE teams SET sport_id=? WHERE id=?",f.sport+999999,f.team));
        assertEquals(r,submit(f,new RankedRegistrationCommandRequest(r.commandId(),f.team,List.of(f.player))));
    }
    @Test void legacyEntryWithoutTrustedHeaderCannotApprove()throws Exception {F f=fixture(true,true,true);long entry;try(var c=fixture.getConnection()){entry=insert(c,"INSERT INTO tournament_teams(tournament_id,team_id,registration_status,registered_at) VALUES(?,?,'PENDING',?)",f.tournament,f.team,Timestamp.from(NOW));}login(f.owner);assertThrows(ConflictException.class,()->unit.writer(unit.em).approve(f.tournament,entry,new RankedRegistrationApprovalRequest(uuid(),1)));assertEquals(0,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));}
    @Test void realSeasonRepositoryRequestedLiveAndHistory()throws Exception {F f=fixture(true,true,true);long upcoming,active;try(var c=fixture.getConnection()){
        upcoming=season(c,f.sport,1,"UPCOMING");active=season(c,f.sport,2,"ACTIVE");}
        var repo=new JpaRepositoryFactory(unit.em).getRepository(RankSeasonJpaRepository.class);new TransactionTemplate(unit.manager).executeWithoutResult(tx->{
            assertEquals(List.of(active),repo.lockLive(f.sport,List.of(com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus.ACTIVE,com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus.CLOSING)).stream().map(RankSeasonEntity::getId).toList());
            assertEquals(List.of(upcoming,active),repo.lockRequestedAndLive(f.sport,upcoming,List.of(com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus.ACTIVE,com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus.CLOSING)).stream().map(RankSeasonEntity::getId).toList());assertEquals(2,repo.findBySportIdOrderByIdAsc(f.sport).size());
        });assertNotNull(submit(f,command(f)));}
    long season(Connection c,long sport,int n,String state)throws Exception{return insert(c,"INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,created_at) VALUES(?,?,?, ?,?,?,?)",sport,n,"fixture "+n,Timestamp.from(NOW.minusSeconds(3600)),Timestamp.from(NOW.plusSeconds(3600)),state,Timestamp.from(NOW));}

    @ParameterizedTest @ValueSource(strings={"COMMIT","ROLLBACK","SAME_COMMAND"})
    void independentTransactionsArbitrateFinalSlot(String mode)throws Exception {
        F first=fixture(true,true,true),other=fixture(true,true,true);
        F second=new F(other.sport,other.owner,other.player,other.other,other.team,first.tournament);
        // Move the independent challenger to the same Sport before any registration.
        sql(fixture,"UPDATE teams SET sport_id=? WHERE id=?",first.sport,second.team);try(var c=fixture.getConnection()){rank(c,second.player,first.sport);}
        second=new F(first.sport,second.owner,second.player,second.other,second.team,first.tournament);
        final F challenger=mode.equals("SAME_COMMAND")?first:second;var command=command(first);var challengerCommand=mode.equals("SAME_COMMAND")?command:command(challenger);
        CountDownLatch locked=new CountDownLatch(1),release=new CountDownLatch(1);AtomicBoolean once=new AtomicBoolean();AtomicLong secondThread=new AtomicLong();
        var held=intercept(unit.em,(name,args,result)->{if(name.equals("refresh")&&args[0] instanceof Sport&&once.compareAndSet(false,true)){assertEquals("READ-COMMITTED",unit.em.createNativeQuery("SELECT @@transaction_isolation").getSingleResult());locked.countDown();try{if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("WORKER_GATE_TIMEOUT");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}if(mode.equals("ROLLBACK"))throw new IllegalStateException("INJECTED_LEADER_ROLLBACK");}});
        var pool=Executors.newFixedThreadPool(2);Future<JpaTournamentRegistrationWriter.Receipt> a=null,b=null;
        try{
            a=pool.submit(()->{try{login(first.owner);return unit.writer(held).execute(first.tournament,command);}finally{SecurityContextHolder.clearContext();}});assertTrue(locked.await(10,TimeUnit.SECONDS));
            b=pool.submit(()->{try{secondThread.set(Thread.currentThread().threadId());login(challenger.owner);return unit.writer(unit.em).execute(first.tournament,challengerCommand);}finally{SecurityContextHolder.clearContext();}});
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);boolean observed=false;
            while(System.nanoTime()<deadline&&!b.isDone()){
                Long connection=runtime.connections.get(secondThread.get());if(connection!=null&&number(fixture,"SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.threads t ON t.THREAD_ID=w.REQUESTING_THREAD_ID WHERE t.PROCESSLIST_ID=?",connection)>0){observed=true;break;}
                Thread.sleep(20);
            }
            if(b.isDone())get(b);assertTrue(observed,"real SELECT FOR UPDATE wait must be observed");release.countDown();
            if(mode.equals("ROLLBACK")){final var failed=a;assertThrows(RuntimeException.class,()->get(failed));assertNotNull(get(b));}
            else {var winner=get(a);if(mode.equals("SAME_COMMAND"))assertEquals(winner,get(b));else{final var loser=b;assertInstanceOf(ConflictException.class,assertThrows(RuntimeException.class,()->get(loser)));}}
            assertEquals(1,number(fixture,"SELECT COUNT(*) FROM tournament_teams WHERE tournament_id=?",first.tournament));assertEquals(1,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",first.tournament));
        }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(20,TimeUnit.SECONDS));}
    }

    long openCapture(F f)throws Exception {try(var c=fixture.getConnection()){c.setAutoCommit(false);try{
        long entry=insert(c,"INSERT INTO tournament_teams(tournament_id,team_id,registration_status,registration_version,registered_at) VALUES(?,?,'PENDING',1,?)",f.tournament,f.team,Timestamp.from(NOW));
        sql(c,"INSERT INTO tournament_roster_submissions(tournament_team_id,tournament_id,team_id,sport_id,submitted_by_user_id,submitted_at,expected_member_count,capture_state) VALUES(?,?,?,?,?,?,1,'CAPTURING')",entry,f.tournament,f.team,f.sport,f.owner,Timestamp.from(NOW));c.commit();return entry;
    }catch(Exception failure){c.rollback();throw failure;}}}
    void insertSnapshot(F f,long entry,long generation)throws Exception {sql(fixture,"INSERT INTO tournament_team_members(tournament_team_id,tournament_id,team_id,user_id,team_member_id,membership_generation,rating_points_snapshot,rank_tier_snapshot,registered_at) SELECT ?,?,?,?,id,?,-17,'IRON',? FROM team_members WHERE team_id=? AND user_id=?",entry,f.tournament,f.team,f.player,generation,Timestamp.from(NOW),f.team,f.player);}
    @Test void generationConsentCheckAndIncompleteFreezeRejectedByMySql()throws Exception {
        F f=fixture(true,true,true);long entry=openCapture(f);
        var generation=assertThrows(SQLException.class,()->insertSnapshot(f,entry,2));assertEquals("45000",generation.getSQLState());
        assertThrows(SQLException.class,()->sql(fixture,"UPDATE tournament_roster_submissions SET capture_state='FROZEN',frozen_at=submitted_at WHERE tournament_team_id=?",entry));
        sql(fixture,"UPDATE team_members SET status='LEFT',version=version+1 WHERE team_id=? AND user_id=?",f.team,f.player);
        assertThrows(SQLException.class,()->insertSnapshot(f,entry,1));assertEquals(0,number(fixture,"SELECT COUNT(*) FROM tournament_team_members WHERE tournament_id=?",f.tournament));
    }
    @ParameterizedTest @ValueSource(strings={"MISSING","CORRUPT"})
    void committedFrozenWithoutValidSubmitAuditCannotApprove(String mode)throws Exception {
        F f=fixture(true,true,true);long entry=openCapture(f);insertSnapshot(f,entry,1);sql(fixture,"UPDATE tournament_roster_submissions SET capture_state='FROZEN',frozen_at=submitted_at WHERE tournament_team_id=?",entry);
        if(mode.equals("CORRUPT"))sql(fixture,"INSERT INTO tournament_registration_audits(tournament_team_id,tournament_id,team_id,actor_user_id,event,command_id,command_fingerprint,expected_version,new_version,new_status,occurred_at) VALUES(?,?,?,?,'SUBMIT',?,REPEAT('A',64),0,1,'PENDING',?)",entry,f.tournament,f.team,f.owner,uuid(),Timestamp.from(NOW));
        login(f.owner);assertThrows(ConflictException.class,()->unit.writer(unit.em).approve(f.tournament,entry,new RankedRegistrationApprovalRequest(uuid(),1)));
        assertEquals("PENDING",rows(fixture,"SELECT registration_status FROM tournament_teams WHERE id=?",entry).getFirst().getFirst());assertEquals(mode.equals("CORRUPT")?1:0,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));
    }
    @Test void sqlRejectsLowercaseFingerprintAndMismatchedCompositeIdentity()throws Exception {
        F f=fixture(true,true,true);long entry=openCapture(f);
        var check=assertThrows(SQLException.class,()->sql(fixture,"INSERT INTO tournament_registration_audits(tournament_team_id,tournament_id,team_id,actor_user_id,event,command_id,command_fingerprint,expected_version,new_version,new_status,occurred_at) VALUES(?,?,?,?,'SUBMIT',?,REPEAT('a',64),0,1,'PENDING',?)",entry,f.tournament,f.team,f.owner,uuid(),Timestamp.from(NOW)));assertEquals(3819,check.getErrorCode());
        assertThrows(SQLException.class,()->sql(fixture,"INSERT INTO tournament_registration_audits(tournament_team_id,tournament_id,team_id,actor_user_id,event,command_id,command_fingerprint,expected_version,new_version,new_status,occurred_at) VALUES(?,?,?,?,'SUBMIT',?,REPEAT('A',64),0,1,'PENDING',?)",entry,f.tournament,f.team+999999,f.owner,uuid(),Timestamp.from(NOW)));
    }
    @Test void approvalAuditFailureRestoresPendingAndFrozenSnapshot()throws Exception {
        F f=fixture(true,true,true);var receipt=submit(f,command(f));var frozen=snapshots(f);login(f.owner);
        EntityManager fault=intercept(unit.em,(method,args,result)->{if(method.equals("persist")&&args[0] instanceof TournamentRegistrationAuditEntity)throw new IllegalStateException("INJECTED_APPROVAL_AUDIT");});
        var command=new RankedRegistrationApprovalRequest(uuid(),1);assertThrows(RuntimeException.class,()->unit.writer(fault).approve(f.tournament,Long.parseLong(receipt.entryId()),command));
        assertEquals(List.of("PENDING",1L),rows(fixture,"SELECT registration_status,registration_version FROM tournament_teams WHERE id=?",Long.parseLong(receipt.entryId())).getFirst());assertEquals(frozen,snapshots(f));assertEquals(1,number(fixture,"SELECT COUNT(*) FROM tournament_registration_audits WHERE tournament_id=?",f.tournament));assertNotNull(unit.writer(unit.em).approve(f.tournament,Long.parseLong(receipt.entryId()),command));
    }
    @Test void canonicalPersistedAdminDoesNotBypassOwnership()throws Exception {
        F f=fixture(true,true,true);try(var c=fixture.getConnection()){
            sql(c,"DELETE FROM user_roles WHERE user_id=?",f.owner);sql(c,"INSERT IGNORE INTO roles(name) VALUES('ADMIN')");long role=((Number)rows(c,"SELECT id FROM roles WHERE BINARY name='ADMIN'").getFirst().getFirst()).longValue();
            sql(c,"INSERT INTO user_roles(user_id,role_id) VALUES(?,?)",f.owner,role);sql(c,"INSERT INTO user_roles(user_id,role_id) VALUES(?,?)",f.other,role);
        }login(f.other);assertThrows(SecurityException.class,()->unit.writer(unit.em).execute(f.tournament,command(f)));assertNotNull(submit(f,command(f)));
    }


    @Test void realTriggerFailureInsideWriterRollsBackIntermediateRows()throws Exception {
        F f=fixture(true,true,true);var command=command(f);login(f.owner);
        var fault=intercept(unit.em,(method,args,result)->{
            if(method.equals("persist")&&args[0] instanceof TournamentRosterCaptureEntity header){
                unit.em.flush(); // Real pending entry/header exist inside the owning transaction.
                unit.em.createNativeQuery("UPDATE tournament_roster_submissions SET capture_state='FROZEN',frozen_at=submitted_at WHERE tournament_team_id=:entry").setParameter("entry",header.getEntryId()).executeUpdate();
            }
        });
        var failure=assertThrows(RuntimeException.class,()->unit.writer(fault).execute(f.tournament,command));boolean signaled=false;
        for(Throwable cause=failure;cause!=null;cause=cause.getCause())if(cause instanceof SQLException sql&&"45000".equals(sql.getSQLState()))signaled=true;
        assertTrue(signaled,"actual MySQL SIGNAL must propagate");absent(f);assertNotNull(submit(f,command));
    }

    static Instant utc(Object value){return value instanceof Timestamp t?t.toLocalDateTime().toInstant(ZoneOffset.UTC):((LocalDateTime)value).toInstant(ZoneOffset.UTC);}
    static <T>T get(Future<T> future)throws Exception {try{return future.get(20,TimeUnit.SECONDS);}catch(ExecutionException e){if(e.getCause() instanceof RuntimeException r)throw r;if(e.getCause() instanceof Error error)throw error;throw e;}}
}
