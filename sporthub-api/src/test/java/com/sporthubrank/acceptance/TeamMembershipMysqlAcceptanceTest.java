package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TeamMembershipMysqlAcceptanceSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.domain.ranking.RankCreationCore;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import java.lang.reflect.*;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@EnabledIfSystemProperty(named = PROPERTY, matches = CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class TeamMembershipMysqlAcceptanceTest {
    static final Instant NOW = Instant.parse("2026-11-28T08:00:00.123456Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    MySQLContainer<?> mysql;
    DataSource admin, runtime;
    Unit unit, fixtureUnit;
    Path evidence;
    List<Source> approved;
    Throwable primary;

    @RegisterExtension
    final TestWatcher failures =
            new TestWatcher() {
                @Override
                public void testFailed(ExtensionContext context, Throwable failure) {
                    if (primary == null) primary = failure;
                    try {
                        Files.writeString(
                                evidence.resolve("failed-test.txt"), context.getDisplayName());
                        evidence(evidence, failure, admin);
                    } catch (Throwable reporting) {
                        failure.addSuppressed(reporting);
                    }
                }
            };

    @BeforeAll
    void initialize() throws Throwable {
        approved = sources();
        consent();
        evidence =
                Path.of(
                                System.getProperty("basedir", "."),
                                "../.audit-local/team-membership-mysql-" + UUID.randomUUID())
                        .toAbsolutePath()
                        .normalize();
        Files.createDirectories(evidence);
        Path staged = Files.createDirectory(evidence.resolve("migration-sources"));
        for (Source source : approved) {
            Files.write(staged.resolve(source.name()), source.bytes());
            Files.writeString(
                    evidence.resolve("sources.txt"),
                    source.name()
                            + " SHA256="
                            + sha(source.bytes())
                            + " statements="
                            + source.statements().size()
                            + "\n",
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        }
        staged(staged, approved);
        DataSource bootstrap = null, migration = null;
        try {
            mysql =
                    afterConsent(
                            () -> {
                                MySQLContainer<?> container =
                                        new MySQLContainer<>(DockerImageName.parse(IMAGE));
                                container.withDatabaseName(DATABASE);
                                container.withUsername("root");
                                container.withPassword(UUID.randomUUID().toString());
                                container.withReuse(false);

                                container.withCommand(
                                        "--log-bin-trust-function-creators=1",
                                        "--performance-schema=ON");
                                return container;
                            });
            mysql.start();
            bootstrap = datasource(mysql, mysql.getUsername(), mysql.getPassword());
            var passwords = new EnumMap<Identity, String>(Identity.class);
            for (Identity identity : List.of(Identity.MIGRATOR, Identity.SETUP, Identity.WRITER))
                passwords.put(identity, UUID.randomUUID().toString().replace("-", ""));
            bootstrapAccounts(bootstrap, passwords);
            migration = datasource(mysql, MIGRATION, passwords.get(Identity.MIGRATOR));
            migrationPrivileges(migration);
            assertEquals(
                    List.of(List.of(DATABASE, "8.0.46")),
                    rows(migration, "SELECT DATABASE(),VERSION()"));
            assertEquals(1, number(migration, "SELECT @@log_bin_trust_function_creators"));
            assertEquals(1, number(migration, "SELECT @@performance_schema"));
            Files.writeString(
                    evidence.resolve("target.txt"),
                    "image="
                            + mysql.getDockerImageName()
                            + " container="
                            + mysql.getContainerId()
                            + " mappedPort="
                            + mysql.getMappedPort(3306)
                            + " database="
                            + DATABASE
                            + " reuse=false\n");
            for (String target : List.of("9", "10", "11")) {
                Files.writeString(
                        evidence.resolve("migration-phase.txt"), "target=" + target + "\n");
                var flyway = flyway(migration, target, staged, approved);
                assertEquals(target.equals("9") ? 9 : 1, flyway.migrate().migrationsExecuted);
                flyway.validate();
                history(migration, approved, Integer.parseInt(target));
            }
            migrationPrivileges(migration);
            Files.writeString(
                    evidence.resolve("migration-grants.txt"),
                    rows(migration, "SHOW GRANTS").toString());
            finishProvisioning(bootstrap);
            admin = datasource(mysql, FIXTURE, passwords.get(Identity.SETUP));
            runtime = datasource(mysql, RUNTIME, passwords.get(Identity.WRITER));
            currentIdentity(admin, Identity.SETUP);
            currentIdentity(runtime, Identity.WRITER);
            Files.writeString(
                    evidence.resolve("history.txt"),
                    rows(
                                    admin,
                                    "SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank")
                            .toString());

            retire(bootstrap);
            bootstrap = null;
            retire(migration);
            migration = null;

            fixtureUnit = new Unit(admin);
            unit = new Unit(runtime);
        } catch (Throwable failure) {
            primary = failure;
            try {
                evidence(evidence, failure, admin != null ? admin : migration);
            } catch (Throwable reporting) {
                failure.addSuppressed(reporting);
            }
            cleanup(failure);
            throw failure;
        } finally {

            for (DataSource privileged : new DataSource[] {bootstrap, migration})
                if (privileged != null)
                    try {
                        retire(privileged);
                    } catch (RuntimeException unavailable) {
                        if (primary != null) primary.addSuppressed(unavailable);
                        else throw unavailable;
                    }
        }
    }

    Throwable cleanup(Throwable failure) {
        var outcome = RankMysqlAcceptanceSupport.cleanup(failure, unit, () -> {});
        unit = null;
        outcome = RankMysqlAcceptanceSupport.cleanup(outcome, fixtureUnit, () -> {});
        fixtureUnit = null;
        var container = mysql;
        mysql = null;
        return RankMysqlAcceptanceSupport.cleanup(
                outcome, null, container == null ? () -> {} : container::stop);
    }

    @AfterAll
    void stop() throws Throwable {
        Throwable outcome = cleanup(primary);
        if (primary == null && outcome != null) throw outcome;
    }

    @AfterEach
    void principalCleanup() {
        SecurityContextHolder.clearContext();
    }

    record Fixture(long sport, long owner, long user, long outsider, long team) {}

    Fixture fixture() {
        return fixtureUnit.tx.execute(
                status -> {
                    var s = new Sport();
                    s.setName("membership-" + UUID.randomUUID());
                    s.setDefaultMatchDurationMinutes(15);
                    fixtureUnit.em.persist(s);
                    User owner = user(), invitee = user(), outsider = user();
                    var team = new Team();
                    team.setName("membership-test");
                    team.setSport(s);
                    team.setOwnerUser(owner);
                    fixtureUnit.em.persist(team);
                    fixtureUnit.em.flush();
                    return new Fixture(
                            s.getId(),
                            owner.getId(),
                            invitee.getId(),
                            outsider.getId(),
                            team.getId());
                });
    }

    User user() {
        var u = new User();
        u.setUsername("member-" + UUID.randomUUID());
        u.setEmail(u.getUsername() + "@test.invalid");
        fixtureUnit.em.persist(u);
        return u;
    }

    static void login(long actor) {
        var principal =
                new CustomUserDetails(
                        actor, "fixture-user", "unused@test.invalid", "", true, List.of());
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    JpaTeamMembershipWriter.Command command(
            Fixture f, Operation op, long generation, long version) {
        return new JpaTeamMembershipWriter.Command(
                UUID.randomUUID().toString(),
                op,
                f.team(),
                f.user(),
                generation,
                version,
                op == Operation.REMOVE ? " Member removal " : null);
    }

    JpaTeamMembershipWriter.Receipt execute(
            Fixture f, long actor, Operation op, long generation, long version) {
        login(actor);
        return unit.writer(CLOCK).execute(command(f, op, generation, version));
    }

    JpaTeamMembershipWriter.Receipt invite(Fixture f) {
        return execute(f, f.owner(), Operation.INVITE, 0, 0);
    }

    long count(Fixture f, String table) throws SQLException {
        if (!Set.of("team_members", "team_membership_audits").contains(table))
            throw new IllegalArgumentException();
        return number(admin, "SELECT COUNT(*) FROM " + table + " WHERE team_id=?", f.team());
    }

    List<List<String>> state(Fixture f) throws SQLException {
        return rows(
                admin,
                "SELECT id,status,invitation_generation,version,accepted_by_user_id,accepted_at FROM team_members WHERE team_id=? ORDER BY id",
                f.team());
    }

    void rejectsSql(int code, org.junit.jupiter.api.function.Executable action) {
        SQLException failure = assertThrows(SQLException.class, action);
        assertEquals(code, failure.getErrorCode());
    }

    @Test
    void schemaHistoryForeignKeysUniqueChecksAndRequiredTriggers() throws Exception {
        history(admin, approved, 11);
        assertEquals(
                5,
                number(
                        admin,
                        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('team_members','team_membership_audits','tournament_roster_submissions','tournament_team_members','tournament_registration_audits')"));
        assertEquals(
                8,
                number(
                        admin,
                        "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name IN ('tr_membership_initial','tr_membership_transition','tr_membership_no_delete','tr_roster_generation_insert','tr_membership_audit_no_update','tr_membership_audit_no_delete','tr_registration_audit_no_update','tr_registration_audit_no_delete')"));
        for (String constraint :
                List.of(
                        "uk_team_member_user",
                        "uk_team_member_identity",
                        "uk_membership_audit_command",
                        "uk_membership_audit_version",
                        "fk_membership_audit_identity",
                        "ck_membership_generation",
                        "ck_membership_audit_transition"))
            assertEquals(
                    1,
                    number(
                            admin,
                            "SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND constraint_name=?",
                            constraint));
        Fixture f = fixture();
        var invited = invite(f);
        rejectsSql(
                1452,
                () ->
                        sql(
                                admin,
                                "INSERT INTO team_members(team_id,user_id,team_role,status,invited_by_user_id,invited_at,invitation_generation,version) VALUES (-1,?,'MEMBER','INVITED',?,?,1,1)",
                                f.user(),
                                f.owner(),
                                LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)));
        rejectsSql(
                1062,
                () ->
                        sql(
                                admin,
                                "INSERT INTO team_members(team_id,user_id,team_role,status,invited_by_user_id,invited_at,invitation_generation,version) VALUES (?,?,'MEMBER','INVITED',?,?,1,1)",
                                f.team(),
                                f.user(),
                                f.owner(),
                                LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)));
        rejectsSql(
                1644,
                () ->
                        sql(
                                admin,
                                "UPDATE team_members SET version=0 WHERE id=?",
                                invited.membershipId()));

        Fixture check = fixture();
        SQLException violation =
                assertThrows(
                        SQLException.class,
                        () ->
                                sql(
                                        admin,
                                        "INSERT INTO team_members(team_id,user_id,team_role,status,invited_by_user_id,invited_at,invitation_generation,version) VALUES (?,?,'','INVITED',?,?,1,1)",
                                        check.team(),
                                        check.user(),
                                        check.owner(),
                                        LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)));
        assertEquals(3819, violation.getErrorCode());
        assertEquals("HY000", violation.getSQLState());
        assertTrue(violation.getMessage().contains("ck_team_member_labels"));
        assertEquals(0, count(check, "team_members"));
        assertEquals(0, count(check, "team_membership_audits"));

        assertEquals(Status.INVITED, invite(check).status());
        assertEquals(
                List.of(List.of("MEMBER", "INVITED", "1", "1")),
                rows(
                        admin,
                        "SELECT team_role,status,invitation_generation,version FROM team_members WHERE team_id=?",
                        check.team()));
    }

    @Test
    void allSixOperationsPersistAcceptanceAndGenerationHistory() throws Exception {
        Fixture f = fixture();
        var original = invite(f);
        assertEquals(Status.DECLINED, execute(f, f.user(), Operation.DECLINE, 1, 1).status());
        var second = execute(f, f.owner(), Operation.INVITE, 1, 2);
        assertEquals(original.membershipId(), second.membershipId());
        assertEquals(2, second.invitationGeneration());
        assertEquals(Status.CANCELLED, execute(f, f.owner(), Operation.CANCEL, 2, 3).status());
        execute(f, f.owner(), Operation.INVITE, 2, 4);
        var accepted = execute(f, f.user(), Operation.ACCEPT, 3, 5);
        assertEquals(f.user(), accepted.acceptedByUserId());
        assertEquals(NOW, accepted.acceptedAt());
        assertEquals(Status.LEFT, execute(f, f.user(), Operation.LEAVE, 3, 6).status());
        execute(f, f.owner(), Operation.INVITE, 3, 7);
        execute(f, f.user(), Operation.ACCEPT, 4, 8);
        var removed = execute(f, f.owner(), Operation.REMOVE, 4, 9);
        assertEquals(Status.REMOVED, removed.status());
        assertEquals(10, removed.version());
        assertEquals(NOW, removed.acceptedAt());
        assertEquals(1, count(f, "team_members"));
        assertEquals(10, count(f, "team_membership_audits"));
    }

    @Test
    void initialZeroZeroStaleGenerationAndVersionRejectWithoutMutation() throws Exception {
        Fixture f = fixture();
        login(f.owner());
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.INVITE, 1, 1)));
        assertEquals(0, count(f, "team_members"));
        invite(f);
        execute(f, f.owner(), Operation.CANCEL, 1, 1);
        execute(f, f.owner(), Operation.INVITE, 1, 2);
        var before = state(f);
        login(f.user());
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.ACCEPT, 1, 1)));
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.ACCEPT, 2, 2)));
        assertEquals(before, state(f));
        assertEquals(3, count(f, "team_membership_audits"));
    }

    @Test
    void originalDurableReceiptSurvivesLaterMembershipChangeAndRejectsChangedPayload()
            throws Exception {
        Fixture f = fixture();
        login(f.owner());
        var cmd = command(f, Operation.INVITE, 0, 0);
        var original = unit.writer(CLOCK).execute(cmd);
        execute(f, f.user(), Operation.ACCEPT, 1, 1);
        login(f.owner());
        var before = state(f);
        assertEquals(original, unit.writer(CLOCK).execute(cmd));
        var changed =
                new JpaTeamMembershipWriter.Command(
                        cmd.commandId(),
                        cmd.operation(),
                        cmd.teamId(),
                        cmd.userId(),
                        0,
                        0,
                        "changed");
        assertThrows(ConflictException.class, () -> unit.writer(CLOCK).execute(changed));
        assertEquals(before, state(f));
        assertEquals(2, count(f, "team_membership_audits"));
    }

    List<Object> concurrent(Fixture f, boolean sameId) throws Exception {
        var one = command(f, Operation.INVITE, 0, 0);
        var two = sameId ? one : command(f, Operation.INVITE, 0, 0);
        var firstLocked = new CountDownLatch(1);
        var secondConnected = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var firstConnection = new AtomicLong();
        var secondConnection = new AtomicLong();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var futures = new ArrayList<Future<Object>>();
            for (int index = 0; index < 2; index++) {
                boolean first = index == 0;
                var cmd = first ? one : two;
                var connection = first ? firstConnection : secondConnection;
                futures.add(
                        executor.submit(
                                () -> {
                                    login(f.owner());
                                    EntityManager context =
                                            intercept(
                                                    unit.em,
                                                    (method, args) -> {
                                                        if (method.equals("clear")
                                                                && TransactionSynchronizationManager
                                                                        .isActualTransactionActive()
                                                                && connection.get() == 0) {
                                                            connection.set(
                                                                    ((Number)
                                                                                    unit.em
                                                                                            .createNativeQuery(
                                                                                                    "SELECT CONNECTION_ID()")
                                                                                            .getSingleResult())
                                                                            .longValue());
                                                            assertEquals(
                                                                    "READ-COMMITTED",
                                                                    unit.em
                                                                            .createNativeQuery(
                                                                                    "SELECT @@transaction_isolation")
                                                                            .getSingleResult());
                                                            if (!first) secondConnected.countDown();
                                                        }
                                                        if (first
                                                                && method.equals("refresh")
                                                                && args[0] instanceof Sport) {
                                                            firstLocked.countDown();
                                                            assertTrue(
                                                                    releaseFirst.await(
                                                                            60, TimeUnit.SECONDS),
                                                                    "First locked transaction release timed out");
                                                        }
                                                    });
                                    try {
                                        return unit.writer(context, CLOCK).execute(cmd);
                                    } catch (ConflictException conflict) {
                                        return conflict;
                                    } finally {
                                        SecurityContextHolder.clearContext();
                                    }
                                }));
                if (first)
                    assertTrue(
                            firstLocked.await(10, TimeUnit.SECONDS),
                            "First transaction never acquired Sport lock");
            }
            assertTrue(
                    secondConnected.await(10, TimeUnit.SECONDS),
                    "Second database transaction did not start");
            assertTrue(firstConnection.get() > 0 && secondConnection.get() > 0);
            assertNotEquals(firstConnection.get(), secondConnection.get());

            String query =
                    "SELECT rq.PROCESSLIST_ID,bl.PROCESSLIST_ID,w.REQUESTING_ENGINE_TRANSACTION_ID,w.BLOCKING_ENGINE_TRANSACTION_ID "
                            + "FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l "
                            + "ON l.ENGINE=w.ENGINE AND l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID "
                            + "JOIN performance_schema.threads rq ON rq.THREAD_ID=w.REQUESTING_THREAD_ID "
                            + "JOIN performance_schema.threads bl ON bl.THREAD_ID=w.BLOCKING_THREAD_ID "
                            + "WHERE l.OBJECT_SCHEMA=? AND l.OBJECT_NAME='sports' AND l.INDEX_NAME='PRIMARY' "
                            + "AND l.LOCK_TYPE='RECORD' AND l.LOCK_STATUS='WAITING' AND rq.PROCESSLIST_ID=? AND bl.PROCESSLIST_ID=?";
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            List<List<String>> wait = List.of();
            while (System.nanoTime() < deadline) {
                wait = rows(admin, query, DATABASE, secondConnection.get(), firstConnection.get());
                if (!wait.isEmpty()) break;
                assertFalse(
                        futures.getFirst().isDone(),
                        "First transaction ended before overlap evidence");
                assertFalse(
                        futures.get(1).isDone(),
                        "Second operation completed without observed Sport contention");
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            }
            assertFalse(
                    wait.isEmpty(),
                    "No MySQL Sport row lock-wait edge observed; sequential execution is not accepted");
            for (var edge : wait) {
                assertEquals(secondConnection.get(), Long.parseLong(edge.get(0)));
                assertEquals(firstConnection.get(), Long.parseLong(edge.get(1)));
                assertTrue(Long.parseLong(edge.get(2)) > 0);
                assertTrue(Long.parseLong(edge.get(3)) > 0);
                assertNotEquals(edge.get(2), edge.get(3));
            }
            Files.writeString(
                    evidence.resolve(
                            "sport-lock-wait-"
                                    + (sameId ? "same-command" : "different-commands")
                                    + ".txt"),
                    wait.toString());
            releaseFirst.countDown();
            var results =
                    List.of(
                            futures.get(0).get(30, TimeUnit.SECONDS),
                            futures.get(1).get(30, TimeUnit.SECONDS));
            return results;
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentSameIdUsesSeparateTransactionsAndCommitsOneEffect() throws Exception {
        Fixture f = fixture();
        var results = concurrent(f, true);
        assertInstanceOf(JpaTeamMembershipWriter.Receipt.class, results.getFirst());
        assertEquals(results.getFirst(), results.get(1));
        assertEquals(1, count(f, "team_members"));
        assertEquals(1, count(f, "team_membership_audits"));
    }

    @Test
    void concurrentDifferentInitialCommandsAcceptExactlyOneWithoutDuplicateMembership()
            throws Exception {
        Fixture f = fixture();
        var results = concurrent(f, false);
        assertEquals(
                1,
                results.stream().filter(JpaTeamMembershipWriter.Receipt.class::isInstance).count());
        assertEquals(1, results.stream().filter(ConflictException.class::isInstance).count());
        assertEquals(1, count(f, "team_members"));
        assertEquals(1, count(f, "team_membership_audits"));
    }

    interface Observation {
        void after(String method, Object[] args) throws Exception;
    }

    static EntityManager intercept(EntityManager delegate, Observation observe) {
        return intercept(delegate, (method, args) -> {}, observe);
    }

    static EntityManager intercept(
            EntityManager delegate, Observation before, Observation observe) {
        return (EntityManager)
                Proxy.newProxyInstance(
                        EntityManager.class.getClassLoader(),
                        new Class<?>[] {EntityManager.class},
                        (proxy, method, args) -> {
                            before.after(method.getName(), args);
                            Object result;
                            try {
                                result = method.invoke(delegate, args);
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                            observe.after(method.getName(), args);
                            return result;
                        });
    }

    void auditFailureRollback(boolean existing) throws Exception {
        Fixture f = fixture();
        if (existing) invite(f);
        var before = state(f);
        long priorAudits = count(f, "team_membership_audits");
        var observed = new AtomicBoolean();
        login(f.owner());
        EntityManager context =
                intercept(
                        unit.em,
                        (method, args) -> {
                            if (method.equals("persist")
                                    && args[0] instanceof TeamMembershipAuditEntity) {
                                assertTrue(
                                        observed.get(),
                                        "Membership must have been flushed before audit corruption");
                                ReflectionTestUtils.setField(args[0], "reason", "");
                            }
                        },
                        (method, args) -> {
                            if (method.equals("flush")) {
                                var values =
                                        unit.em
                                                .createNativeQuery(
                                                        "SELECT status FROM team_members WHERE team_id="
                                                                + f.team())
                                                .getResultList();
                                assertEquals(List.of(existing ? "CANCELLED" : "INVITED"), values);
                                observed.set(true);
                            }
                        });
        RankPersistenceException failure =
                assertThrows(
                        RankPersistenceException.class,
                        () ->
                                unit.writer(context, CLOCK)
                                        .execute(
                                                command(
                                                        f,
                                                        existing
                                                                ? Operation.CANCEL
                                                                : Operation.INVITE,
                                                        existing ? 1 : 0,
                                                        existing ? 1 : 0)));
        assertTrue(
                observed.get(),
                "Actual membership mutation must be flushed before INSERT audit fails");
        assertTrue(
                hasSqlCode(failure, 3819), "Actual V11 audit CHECK must reject the corrupt audit");
        assertEquals(before, state(f));
        assertEquals(priorAudits, count(f, "team_membership_audits"));
    }

    static boolean hasSqlCode(Throwable failure, int code) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
            if (cause instanceof SQLException sql && sql.getErrorCode() == code) return true;
        return false;
    }

    @Test
    void auditInsertFailureAfterRealInitialFlushRollsBackFromIndependentConnection()
            throws Exception {
        auditFailureRollback(false);
    }

    @Test
    void auditInsertFailureAfterRealUpdateFlushPreservesOriginalMembership() throws Exception {
        auditFailureRollback(true);
    }

    @Test
    void appendOnlyAuditAndMembershipDeleteTriggersRejectMutation() throws Exception {
        Fixture f = fixture();
        var receipt = invite(f);
        rejectsSql(
                1644,
                () ->
                        sql(
                                admin,
                                "UPDATE team_membership_audits SET reason='tampered' WHERE id=?",
                                receipt.auditId()));
        rejectsSql(
                1644,
                () ->
                        sql(
                                admin,
                                "DELETE FROM team_membership_audits WHERE id=?",
                                receipt.auditId()));
        rejectsSql(
                1644,
                () -> sql(admin, "DELETE FROM team_members WHERE id=?", receipt.membershipId()));
        assertEquals(1, count(f, "team_membership_audits"));
    }

    @Test
    void runtimePrivilegesAreRestrictedIndependentlyOfMigrationRoot() throws Exception {
        assertEquals(RUNTIME + "@%", rows(runtime, "SELECT CURRENT_USER()").getFirst().getFirst());
        assertEquals(
                0,
                number(
                        runtime,
                        "SELECT COUNT(*) FROM information_schema.user_privileges WHERE grantee=? AND privilege_type <> 'USAGE'",
                        "'" + RUNTIME + "'@'%'"));
        assertEquals(
                Set.of(List.of(DATABASE, "SELECT")),
                new HashSet<>(
                        rows(
                                runtime,
                                "SELECT REPLACE(table_schema,CHAR(92),''),privilege_type FROM information_schema.schema_privileges WHERE grantee=?",
                                account(Identity.WRITER))));
        var auditPrivileges =
                rows(
                        runtime,
                        "SELECT privilege_type FROM information_schema.table_privileges WHERE table_schema=DATABASE() AND table_name='team_membership_audits'");
        assertEquals(List.of(List.of("INSERT")), auditPrivileges);
        assertEquals(
                Set.of(
                        List.of("team_members", "INSERT"),
                        List.of("team_members", "UPDATE"),
                        List.of("team_membership_audits", "INSERT")),
                new HashSet<>(
                        rows(
                                runtime,
                                "SELECT table_name,privilege_type FROM information_schema.table_privileges WHERE table_schema=DATABASE()")));
        Fixture f = fixture();
        var receipt = invite(f);
        rejectsSql(
                1142,
                () ->
                        sql(
                                runtime,
                                "UPDATE team_membership_audits SET reason='no' WHERE id=?",
                                receipt.auditId()));
        rejectsSql(
                1142,
                () ->
                        sql(
                                runtime,
                                "DELETE FROM team_membership_audits WHERE id=?",
                                receipt.auditId()));
        rejectsSql(1142, () -> sql(runtime, "ALTER TABLE team_members ADD COLUMN forbidden INT"));
        Files.writeString(
                evidence.resolve("runtime-grants.txt"), rows(runtime, "SHOW GRANTS").toString());
    }

    @Test
    void persistedActorTeamEligibilityAndRevokedRetryFailClosed() throws Exception {
        Fixture f = fixture();
        login(f.outsider());
        assertThrows(
                SecurityException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.INVITE, 0, 0)));
        sql(admin, "UPDATE users SET status='INACTIVE' WHERE id=?", f.user());
        login(f.owner());
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.INVITE, 0, 0)));
        sql(admin, "UPDATE users SET status='ACTIVE' WHERE id=?", f.user());
        sql(admin, "UPDATE teams SET status='INACTIVE' WHERE id=?", f.team());
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.INVITE, 0, 0)));
        sql(admin, "UPDATE teams SET status='ACTIVE' WHERE id=?", f.team());
        var cmd = command(f, Operation.INVITE, 0, 0);
        unit.writer(CLOCK).execute(cmd);
        login(f.outsider());
        for (Operation operation :
                List.of(
                        Operation.ACCEPT,
                        Operation.DECLINE,
                        Operation.CANCEL,
                        Operation.REMOVE,
                        Operation.LEAVE))
            assertThrows(
                    SecurityException.class,
                    () -> unit.writer(CLOCK).execute(command(f, operation, 1, 1)));
        login(f.owner());
        sql(admin, "UPDATE teams SET owner_user_id=? WHERE id=?", f.outsider(), f.team());
        assertThrows(SecurityException.class, () -> unit.writer(CLOCK).execute(cmd));
        sql(admin, "UPDATE teams SET owner_user_id=? WHERE id=?", f.owner(), f.team());
        sql(admin, "UPDATE users SET status='INACTIVE' WHERE id=?", f.owner());
        assertThrows(SecurityException.class, () -> unit.writer(CLOCK).execute(cmd));
        assertEquals(1, count(f, "team_membership_audits"));
    }

    @Test
    void utcMicrosecondsAndSupplementaryUnicodeSurviveIndependentJpaReadAndRetry()
            throws Exception {
        Fixture f = fixture();
        login(f.owner());
        String reason = "  \uD83C\uDFC0 e\u0301  ";
        var cmd =
                new JpaTeamMembershipWriter.Command(
                        UUID.randomUUID().toString(),
                        Operation.INVITE,
                        f.team(),
                        f.user(),
                        0,
                        0,
                        reason);
        var receipt = unit.writer(CLOCK).execute(cmd);
        assertEquals(
                List.of(List.of("2026-11-28 08:00:00.123456", reason)),
                rows(
                        admin,
                        "SELECT DATE_FORMAT(invited_at,'%Y-%m-%d %H:%i:%s.%f'),reason FROM team_membership_audits WHERE id=?",
                        receipt.auditId()));
        unit.tx.execute(
                status -> {
                    unit.em.clear();
                    var audit = unit.em.find(TeamMembershipAuditEntity.class, receipt.auditId());
                    assertEquals(NOW, audit.getOccurredAt());
                    assertEquals(NOW, audit.getInvitedAt());
                    assertEquals(reason, audit.getReason());
                    return null;
                });
        assertEquals(receipt, unit.writer(CLOCK).execute(cmd));
    }

    @Test
    void malformedUnicodeAndAmbientTransactionRejectWithoutAnyMembershipRows() throws Exception {
        Fixture f = fixture();
        login(f.owner());
        for (String reason : List.of("\uD800", "\uDC00"))
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            unit.writer(CLOCK)
                                    .execute(
                                            new JpaTeamMembershipWriter.Command(
                                                    UUID.randomUUID().toString(),
                                                    Operation.INVITE,
                                                    f.team(),
                                                    f.user(),
                                                    0,
                                                    0,
                                                    reason)));
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            assertEquals(
                    "Sport writer requires its own clean transaction",
                    assertThrows(
                                    IllegalStateException.class,
                                    () ->
                                            unit.writer(CLOCK)
                                                    .execute(command(f, Operation.INVITE, 0, 0)))
                            .getMessage());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        assertEquals(0, count(f, "team_members"));
        assertEquals(0, count(f, "team_membership_audits"));
    }

    @Test
    void hugeVersionAndForbiddenDatabaseVersionJumpCannotCorruptMembership() throws Exception {
        Fixture f = fixture();
        var receipt = invite(f);
        var before = state(f);
        login(f.user());
        assertThrows(
                ConflictException.class,
                () -> unit.writer(CLOCK).execute(command(f, Operation.ACCEPT, 1, Long.MAX_VALUE)));
        rejectsSql(
                1644,
                () ->
                        sql(
                                admin,
                                "UPDATE team_members SET version=9223372036854775807 WHERE id=?",
                                receipt.membershipId()));
        assertEquals(before, state(f));
        assertEquals(1, count(f, "team_membership_audits"));
    }

    long structuralHeader(Fixture f) {
        return fixtureUnit.tx.execute(
                status -> {
                    var tournament = new Tournament();
                    tournament.setName("STRUCTURAL FIXTURE ONLY");
                    tournament.setSport(fixtureUnit.em.find(Sport.class, f.sport()));
                    tournament.setCreatedBy(fixtureUnit.em.find(User.class, f.owner()));
                    tournament.setStartDate(LocalDate.of(2026, 12, 1));
                    tournament.setEndDate(LocalDate.of(2026, 12, 2));
                    fixtureUnit.em.persist(tournament);
                    var entry = new TournamentTeam();
                    entry.setTournament(tournament);
                    entry.setTeam(fixtureUnit.em.find(Team.class, f.team()));
                    fixtureUnit.em.persist(entry);
                    fixtureUnit.em.flush();
                    fixtureUnit
                            .em
                            .createNativeQuery(
                                    "INSERT INTO tournament_roster_submissions(tournament_team_id,tournament_id,team_id,submitted_by_user_id,submitted_at,expected_member_count,capture_state,sport_id) VALUES (?,?,?,?,?,1,'CAPTURING',?)")
                            .setParameter(1, entry.getId())
                            .setParameter(2, tournament.getId())
                            .setParameter(3, f.team())
                            .setParameter(4, f.owner())
                            .setParameter(5, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))
                            .setParameter(6, f.sport())
                            .executeUpdate();
                    return entry.getId();
                });
    }

    @Test
    void structuralCapturingHeaderPinsTeamAndTournamentSportThroughCompositeForeignKeys()
            throws Exception {
        Fixture f = fixture(), other = fixture();
        long entry = structuralHeader(f);
        rejectsSql(
                1451,
                () ->
                        sql(
                                admin,
                                "UPDATE teams SET sport_id=? WHERE id=?",
                                other.sport(),
                                f.team()));
        long tournament =
                number(admin, "SELECT tournament_id FROM tournament_teams WHERE id=?", entry);
        rejectsSql(
                1451,
                () ->
                        sql(
                                admin,
                                "UPDATE tournaments SET sport_id=? WHERE id=?",
                                other.sport(),
                                tournament));
        assertEquals(f.sport(), number(admin, "SELECT sport_id FROM teams WHERE id=?", f.team()));
    }

    @Test
    void membershipLeavePreservesRealRankAndStructuralFrozenRosterExactly() throws Exception {
        Fixture f = fixture();
        var invited = invite(f);
        execute(f, f.user(), Operation.ACCEPT, 1, 1);
        var repos = new JpaRepositoryFactory(fixtureUnit.em);
        var rankStore =
                new JpaRankCreationStore(
                        fixtureUnit.em,
                        fixtureUnit.manager,
                        repos.getRepository(SportRepository.class),
                        repos.getRepository(UserRepository.class),
                        repos.getRepository(UserSportRankRepository.class),
                        repos.getRepository(RankSeasonJpaRepository.class),
                        repos.getRepository(UserSeasonEnrollmentJpaRepository.class));
        var rank = new RankCreationCore(rankStore, CLOCK).create(f.user(), f.sport()).rank();
        long entry = structuralHeader(f),
                tournament =
                        number(
                                admin,
                                "SELECT tournament_id FROM tournament_teams WHERE id=?",
                                entry);

        sql(
                admin,
                "INSERT INTO tournament_team_members(tournament_team_id,tournament_id,team_id,user_id,team_member_id,rating_points_snapshot,rank_tier_snapshot,registered_at,membership_generation) VALUES (?,?,?,?,?,?,?,?,1)",
                entry,
                tournament,
                f.team(),
                f.user(),
                invited.membershipId(),
                rank.ratingPoints(),
                rank.rankTier(),
                LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        sql(
                admin,
                "UPDATE tournament_roster_submissions SET capture_state='FROZEN',frozen_at=submitted_at WHERE tournament_team_id=?",
                entry);
        var roster =
                rows(
                        admin,
                        "SELECT * FROM tournament_team_members WHERE tournament_team_id=?",
                        entry);
        var ranking = rows(admin, "SELECT * FROM user_sport_ranks WHERE id=?", rank.id());
        execute(f, f.user(), Operation.LEAVE, 1, 2);
        assertEquals(
                roster,
                rows(
                        admin,
                        "SELECT * FROM tournament_team_members WHERE tournament_team_id=?",
                        entry));
        assertEquals(ranking, rows(admin, "SELECT * FROM user_sport_ranks WHERE id=?", rank.id()));
        assertEquals(
                1,
                number(
                        admin,
                        "SELECT COUNT(*) FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.user(),
                        f.sport()));
        Fixture absent = fixture();
        invite(absent);
        assertEquals(
                0,
                number(
                        admin,
                        "SELECT COUNT(*) FROM user_sport_ranks WHERE sport_id=?",
                        absent.sport()));
    }
}
