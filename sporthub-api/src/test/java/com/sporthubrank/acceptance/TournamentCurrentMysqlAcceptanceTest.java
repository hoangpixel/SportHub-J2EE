package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.TournamentCurrentMysqlSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.config.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.parallel.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

@EnabledIfSystemProperty(named = PROPERTY, matches = CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class TournamentCurrentMysqlAcceptanceTest {
    MySQLContainer<?> mysql;
    BoundDataSource bootstrap, migrator, fixture, runtime;
    Unit unit;
    SortedMap<String, byte[]> sources;
    List<SeasonRegistrationCandidate.Applied> prefix;
    final AtomicBoolean failed = new AtomicBoolean();

    @RegisterExtension
    final TestWatcher stopAfterFirstFailure =
            new TestWatcher() {
                @Override
                public void testFailed(ExtensionContext context, Throwable cause) {
                    failed.set(true);
                }
            };

    @BeforeEach
    void stopGate() {
        Assumptions.assumeFalse(failed.get(), "STOP_AFTER_FIRST_LIVE_FAILURE");
    }

    record F(
            long sport,
            long season,
            long owner,
            long player,
            long other,
            long team,
            long tournament) {}

    @BeforeAll
    void install() throws Exception {
        sources = sources();
        consent();

        silenceDatabaseLoggers();
        String phase = "DOCKER_TESTCONTAINERS_STARTUP";
        var diagnosticSecrets = new ArrayList<String>();
        try {
            mysql = container();
            diagnosticSecrets.add(mysql.getPassword());
            mysql.start();
            phase = "TARGET_IDENTITY";
            var target = new Target(mysql);
            bootstrap = datasource(target, Identity.BOOTSTRAP, mysql.getPassword());
            phase = "BOOTSTRAP_CONNECTION";
            assertEquals(
                    0,
                    number(
                            bootstrap,
                            "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"));
            assertEquals(
                    List.of("utf8mb4", "utf8mb4_0900_ai_ci"),
                    rows(
                                    bootstrap,
                                    "SELECT DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()")
                            .getFirst());
            var passwords = new EnumMap<Identity, String>(Identity.class);
            for (var id : List.of(Identity.MIGRATOR, Identity.FIXTURE, Identity.RUNTIME))
                passwords.put(id, UUID.randomUUID().toString().replace("-", ""));
            diagnosticSecrets.addAll(passwords.values());
            phase = "IDENTITY_PROVISIONING_AND_GRANTS";
            provision(bootstrap, passwords);
            migrator = datasource(target, Identity.MIGRATOR, passwords.get(Identity.MIGRATOR));
            verifyGrants(migrator);
            for (int stage : List.of(7, 8, 9)) {
                phase = "INSTALL_VALIDATE_COMPARE_STAGE_" + stage;
                var flyway = flyway(migrator, sources, stage);
                assertEquals(stage == 7 ? 7 : 1, flyway.migrate().migrationsExecuted);
                flyway.validate();
                var actual = history(migrator);
                historyStage(sources, actual, stage);
                if (stage == 7) prefix = List.copyOf(actual);
                else assertEquals(prefix, actual.subList(0, 7));
                TournamentCurrentMysqlMetadata.verify(
                        new org.springframework.jdbc.core.JdbcTemplate(migrator)::queryForList,
                        TournamentCurrentMysqlMetadata.model(sources, stage));
            }
            phase = "FIXTURE_RUNTIME_GRANTS";
            scenarioGrants(bootstrap);
            fixture = datasource(target, Identity.FIXTURE, passwords.get(Identity.FIXTURE));
            runtime = datasource(target, Identity.RUNTIME, passwords.get(Identity.RUNTIME));
            verifyGrants(fixture);
            verifyGrants(runtime);
            bootstrap.retire();
            migrator.retire();
            phase = "HIBERNATE_VALIDATE";
            unit = new Unit(runtime);
        } catch (Exception | Error error) {
            var diagnostic = setupFailure(phase, error, diagnosticSecrets);
            try {
                close();
            } catch (Exception | Error cleanup) {
                diagnostic.addSuppressed(setupFailure("TEARDOWN", cleanup, diagnosticSecrets));
            }
            throw diagnostic;
        }
    }

    final Map<ch.qos.logback.classic.Logger, ch.qos.logback.classic.Level> levels = new HashMap<>();

    void silenceDatabaseLoggers() {
        for (String name :
                List.of(
                        "org.flywaydb",
                        "org.hibernate",
                        "org.springframework.jdbc",
                        "com.mysql",
                        "org.testcontainers",
                        "tc.mysql:8.0.46")) {
            var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(name);
            levels.put(logger, logger.getLevel());
            logger.setLevel(ch.qos.logback.classic.Level.OFF);
        }
    }

    @AfterAll
    void close() {
        try {
            if (unit != null) {
                unit.close();
                unit = null;
            }
        } finally {
            for (var ds : Arrays.asList(bootstrap, migrator, fixture, runtime))
                if (ds != null) ds.retire();
            if (mysql != null) {
                mysql.stop();
                mysql = null;
            }
            levels.forEach(ch.qos.logback.classic.Logger::setLevel);
        }
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    static void login(long id) {
        var user =
                new CustomUserDetails(
                        id, "disposable-fixture", "fixture@example.invalid", "", true, List.of());
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    long user(Connection c) throws Exception {
        String tag = uuid();
        return insert(
                c,
                "INSERT INTO users(username,email,status,credential_version) VALUES(?,?,'ACTIVE',0)",
                tag,
                tag + "@example.invalid");
    }

    long sport(Connection c) throws Exception {
        return insert(
                c,
                "INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES(?,'ACTIVE',?,30)",
                uuid(),
                Timestamp.from(NOW));
    }

    void grants(Connection c, long actor) throws Exception {
        long role =
                insert(
                        c,
                        "INSERT INTO roles(name) VALUES(?)",
                        "fixture_" + uuid().substring(0, 20));
        for (String code : List.of("REGISTER_TOURNAMENT", "MANAGE_TOURNAMENTS")) {
            sql(
                    c,
                    "INSERT IGNORE INTO permissions(code,description) VALUES(?,?)",
                    code,
                    "isolated test fixture");
            long permission =
                    ((Number)
                                    rows(c, "SELECT id FROM permissions WHERE code=?", code)
                                            .getFirst()
                                            .getFirst())
                            .longValue();
            sql(
                    c,
                    "INSERT INTO role_permissions(role_id,permission_id) VALUES(?,?)",
                    role,
                    permission);
        }
        sql(c, "INSERT INTO user_roles(user_id,role_id) VALUES(?,?)", actor, role);
    }

    long season(Connection c, long sport, long owner) throws Exception {
        Timestamp at = Timestamp.from(NOW.minusSeconds(3600));
        long id =
                insert(
                        c,
                        "INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,version,created_at) VALUES(?,1,'Fixture Season',?,?,'UPCOMING',1,?)",
                        sport,
                        Timestamp.from(Instant.parse("2026-11-01T00:00:00Z")),
                        Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")),
                        at);
        sql(
                c,
                "INSERT INTO rank_season_lifecycle_audits(season_id,sport_id,previous_status,new_status,previous_version,new_version,source,actor_user_id,occurred_at) VALUES(?,?,NULL,'UPCOMING',0,1,'MANUAL',?,?)",
                id,
                sport,
                owner,
                at);
        sql(
                c,
                "UPDATE rank_seasons SET status='ACTIVE',version=2,enrollment_activated_at=?,updated_at=? WHERE id=?",
                at,
                at,
                id);
        sql(
                c,
                "INSERT INTO rank_season_lifecycle_audits(season_id,sport_id,previous_status,new_status,previous_version,new_version,source,actor_user_id,occurred_at) VALUES(?,?,'UPCOMING','ACTIVE',1,2,'MANUAL',?,?)",
                id,
                sport,
                owner,
                at);
        return id;
    }

    void rank(Connection c, long user, long sport, long season) throws Exception {
        long id =
                insert(
                        c,
                        "INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws) VALUES(?,?,0,'IRON',0,0,0,0)",
                        user,
                        sport);
        sql(
                c,
                "INSERT INTO user_season_enrollments(season_id,sport_id,user_id,user_sport_rank_id,activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES(?,?,?,?,2,0,'IRON',0,0,0,0,'NEW_RANK',?,?)",
                season,
                sport,
                user,
                id,
                Timestamp.from(NOW.minusSeconds(60)),
                Timestamp.from(NOW.minusSeconds(60)));
    }

    F fixture(boolean membership, boolean rank, boolean matching) throws Exception {
        return fixture(null, membership, rank, matching);
    }

    F fixture(F shared, boolean membership, boolean ranked, boolean matching) throws Exception {
        F f;
        try (var c = fixture.getConnection()) {
            c.setAutoCommit(false);
            try {
                long sport = shared == null ? sport(c) : shared.sport,
                        owner = user(c),
                        player = user(c),
                        other = user(c);
                grants(c, owner);
                long season = shared == null ? season(c, sport, owner) : shared.season;
                long team =
                        insert(
                                c,
                                "INSERT INTO teams(name,status,owner_user_id,sport_id) VALUES(?,'ACTIVE',?,?)",
                                uuid(),
                                owner,
                                matching ? sport : sport(c));
                long tournament;
                if (shared != null) tournament = shared.tournament;
                else {
                    tournament =
                            insert(
                                    c,
                                    "INSERT INTO tournaments(name,start_date,end_date,registration_start,registration_end,max_teams,entry_fee,bracket_type,auto_generate_bracket,break_duration_minutes,is_ranked,rank_eligibility_rule,status,created_by,sport_id,min_players_per_team,max_players_per_team) VALUES(?,?,?,?,?,1,0,'SINGLE_ELIMINATION',0,5,1,'ALL_MEMBERS','UPCOMING',?,?,1,1)",
                                    uuid(),
                                    java.sql.Date.valueOf("2026-12-10"),
                                    java.sql.Date.valueOf("2026-12-11"),
                                    java.sql.Date.valueOf("2026-11-01"),
                                    java.sql.Date.valueOf("2026-12-01"),
                                    owner,
                                    sport);
                    sql(
                            c,
                            "INSERT INTO tournament_season_bindings(tournament_id,season_id,sport_id,created_by,bound_at,close_version) VALUES(?,?,?,?,?,1)",
                            tournament,
                            season,
                            sport,
                            owner,
                            Timestamp.from(NOW));
                }
                if (ranked) {
                    rank(c, player, sport, season);
                    rank(c, other, sport, season);
                }
                c.commit();
                f = new F(sport, season, owner, player, other, team, tournament);
            } catch (Exception failure) {
                c.rollback();
                throw failure;
            }
        }
        if (membership) {
            accept(f, f.player);
            accept(f, f.other);
        }
        return f;
    }

    void accept(F f, long user) {
        login(f.owner);
        unit.membership()
                .execute(
                        new JpaTeamMembershipWriter.Command(
                                uuid(), Operation.INVITE, f.team, user, 0, 0, null));
        login(user);
        unit.membership()
                .execute(
                        new JpaTeamMembershipWriter.Command(
                                uuid(), Operation.ACCEPT, f.team, user, 1, 1, null));
        login(f.owner);
    }

    Command submitCommand(F f) {
        return new Command(uuid(), "SUBMIT", f.tournament, f.team, 0, List.of(f.player), null);
    }

    Receipt submit(F f, Command command) {
        return unit.writer(unit.em).execute(f.owner, f.tournament, command);
    }

    Command approveCommand(Receipt submitted) {
        return new Command(
                uuid(),
                "APPROVE",
                Long.parseLong(submitted.registrationId()),
                0,
                submitted.version(),
                List.of(),
                null);
    }

    long reviewer(F f) throws Exception {
        return number(fixture, "SELECT created_by FROM tournaments WHERE id=?", f.tournament);
    }

    Receipt approve(F f, Receipt submitted) throws Exception {
        return unit.writer(unit.em).execute(reviewer(f), f.tournament, approveCommand(submitted));
    }

    long official(Receipt receipt) throws Exception {
        return number(
                fixture,
                "SELECT tournament_team_id FROM tournament_official_entries WHERE request_id=?",
                Long.parseLong(receipt.registrationId()));
    }

    long count(F f, String table) throws Exception {
        return number(
                fixture, "SELECT COUNT(*) FROM " + table + " WHERE tournament_id=?", f.tournament);
    }

    void noApproval(F f) throws Exception {
        for (String name :
                List.of(
                        "tournament_teams",
                        "tournament_approved_rosters",
                        "tournament_approved_players",
                        "tournament_official_entries")) assertEquals(0, count(f, name), name);
        assertEquals(
                0,
                number(
                        fixture,
                        "SELECT COUNT(*) FROM registration_workflow_commands a JOIN tournament_registration_requests r ON r.id=a.request_id WHERE r.tournament_id=? AND a.operation='APPROVE'",
                        f.tournament));
        assertEquals(
                0,
                number(
                        fixture,
                        "SELECT COUNT(*) FROM tournament_materialization_receipts x JOIN tournament_official_entries e ON e.materialization_command_id=x.command_id WHERE e.tournament_id=?",
                        f.tournament));
    }

    @Test
    void schemaHistoryGrantsHibernateAndSeasonRepository() throws Exception {
        assertEquals(prefix, history(fixture).subList(0, 7));
        historyStage(sources, history(fixture), 9);
        verifyGrants(runtime);
        assertThrows(
                SQLException.class,
                () ->
                        sql(
                                runtime,
                                "UPDATE user_sport_ranks SET rating_points=rating_points WHERE 1=0"));
        assertThrows(
                SQLException.class,
                () -> sql(runtime, "UPDATE matches SET status=status WHERE 1=0"));
        var f = fixture(true, true, true);
        var repo = new JpaRepositoryFactory(unit.em).getRepository(RankSeasonJpaRepository.class);
        new TransactionTemplate(unit.manager)
                .executeWithoutResult(
                        tx -> {
                            assertEquals(
                                    List.of(f.season),
                                    repo
                                            .lockLive(
                                                    f.sport,
                                                    List.of(
                                                            com.sporthub.domain.ranking
                                                                    .RankCreationPolicy.SeasonStatus
                                                                    .ACTIVE))
                                            .stream()
                                            .map(RankSeasonEntity::getId)
                                            .toList());
                            assertEquals(
                                    1,
                                    repo.lockRequestedAndLive(
                                                    f.sport,
                                                    f.season,
                                                    List.of(
                                                            com.sporthub.domain.ranking
                                                                    .RankCreationPolicy.SeasonStatus
                                                                    .ACTIVE))
                                            .size());
                            assertEquals(1, repo.findBySportIdOrderByIdAsc(f.sport).size());
                        });
    }

    @Test
    void submitIsPendingWithoutFreezeOrCapacityAndApprovalMaterializesExactRetry()
            throws Exception {
        F f = fixture(true, true, true);
        var command = submitCommand(f);
        var submitted = submit(f, command);
        assertEquals("PENDING", submitted.status());
        noApproval(f);
        assertEquals(submitted, submit(f, command));
        var review = approveCommand(submitted);
        Receipt approved = unit.writer(unit.em).execute(f.owner, f.tournament, review);
        assertEquals("APPROVED", approved.status());
        assertEquals(2, approved.version());
        long entry = official(approved);
        assertTrue(entry > 0);
        var mapping =
                rows(
                                fixture,
                                "SELECT request_id,tournament_team_id,approve_command_id,materialization_command_id FROM tournament_official_entries WHERE request_id=?",
                                Long.parseLong(approved.registrationId()))
                        .getFirst();
        assertEquals(review.commandId(), mapping.get(2));
        assertNotEquals(review.commandId(), mapping.get(3));
        var before =
                rows(
                        fixture,
                        "SELECT * FROM tournament_approved_players WHERE request_id=?",
                        Long.parseLong(approved.registrationId()));
        assertEquals(approved, unit.writer(unit.em).execute(f.owner, f.tournament, review));
        assertEquals(
                before,
                rows(
                        fixture,
                        "SELECT * FROM tournament_approved_players WHERE request_id=?",
                        Long.parseLong(approved.registrationId())));
        assertEquals(1, count(f, "tournament_teams"));
        assertEquals(1, count(f, "tournament_official_entries"));
        assertEquals(
                NOW,
                utc(
                        rows(
                                        fixture,
                                        "SELECT materialized_at FROM tournament_official_entries WHERE request_id=?",
                                        Long.parseLong(approved.registrationId()))
                                .getFirst()
                                .getFirst()));
        new TransactionTemplate(unit.manager)
                .executeWithoutResult(
                        tx -> {
                            var reader = new WorkflowRosterReader(unit.em, unit.writer(unit.em));
                            assertEquals(List.of(f.player), reader.roster(entry));
                        });
    }

    @Test
    void generatedCanonicalSequenceIsIndependentOfRequestIdentity() throws Exception {
        F f = fixture(true, true, true);
        var submitted = submit(f, submitCommand(f));
        F spare = fixture(true, true, true);
        long request = Long.parseLong(submitted.registrationId());
        while (number(fixture, "SELECT COALESCE(MAX(id),0) FROM tournament_teams") <= request) {
            try (var c = fixture.getConnection()) {
                long team =
                        insert(
                                c,
                                "INSERT INTO teams(name,status,owner_user_id,sport_id) VALUES(?,'ACTIVE',?,?)",
                                uuid(),
                                spare.owner,
                                spare.sport);
                insert(
                        c,
                        "INSERT INTO tournament_teams(tournament_id,team_id,registration_status) VALUES(?,?,'PENDING')",
                        spare.tournament,
                        team);
            }
        }
        var approved = approve(f, submitted);
        assertNotEquals(request, official(approved));
    }

    @Test
    void amendAndRejectRetainOriginalHistoryWithoutMaterialization() throws Exception {
        F f = fixture(true, true, true);
        var submitted = submit(f, submitCommand(f));
        var amend =
                new Command(
                        uuid(),
                        "AMEND",
                        Long.parseLong(submitted.registrationId()),
                        0,
                        1,
                        List.of(f.other),
                        null);
        var amended = unit.writer(unit.em).execute(f.owner, f.tournament, amend);
        assertEquals(2, amended.nominationVersion());
        var reject =
                new Command(
                        uuid(),
                        "REJECT",
                        Long.parseLong(submitted.registrationId()),
                        0,
                        2,
                        List.of(),
                        "Not selected");
        var rejected = unit.writer(unit.em).execute(f.owner, f.tournament, reject);
        assertEquals("REJECTED", rejected.status());
        noApproval(f);
        assertEquals(rejected, unit.writer(unit.em).execute(f.owner, f.tournament, reject));
        assertThrows(
                RuntimeException.class,
                () ->
                        unit.writer(unit.em)
                                .execute(f.owner, f.tournament, approveCommand(rejected)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MEMBERSHIP", "RANK", "SPORT", "OWNER", "INACTIVE", "GRANT"})
    void eligibilityAndPersistedAuthorizationRejectUnsafeRequests(String mode) throws Exception {
        F f = fixture(!mode.equals("MEMBERSHIP"), !mode.equals("RANK"), !mode.equals("SPORT"));
        if (mode.equals("INACTIVE"))
            sql(fixture, "UPDATE users SET status='INACTIVE' WHERE id=?", f.owner);
        if (mode.equals("GRANT")) sql(fixture, "DELETE FROM user_roles WHERE user_id=?", f.owner);
        if (mode.equals("RANK")) {
            var request = submit(f, submitCommand(f));
            assertThrows(RuntimeException.class, () -> approve(f, request));
        } else
            assertThrows(
                    RuntimeException.class,
                    () ->
                            unit.writer(unit.em)
                                    .execute(
                                            mode.equals("OWNER") ? f.other : f.owner,
                                            f.tournament,
                                            submitCommand(f)));
        noApproval(f);
    }

    @Test
    void closureBlocksNewSubmissionAndAmendmentButPreservesReviewAndExactRetry() throws Exception {
        F f = fixture(true, true, true), late = fixture(f, true, true, true);
        var pending = submit(f, submitCommand(f));
        var command =
                new Command(uuid(), "CLOSE_REGISTRATION", f.tournament, 0, 1, List.of(), null);
        var closed = unit.writer(unit.em).closeRegistration(f.owner, f.tournament, command);
        assertEquals(
                closed, unit.writer(unit.em).closeRegistration(f.owner, f.tournament, command));
        assertThrows(RuntimeException.class, () -> submit(late, submitCommand(late)));
        assertThrows(
                RuntimeException.class,
                () ->
                        unit.writer(unit.em)
                                .execute(
                                        f.owner,
                                        f.tournament,
                                        new Command(
                                                uuid(),
                                                "AMEND",
                                                Long.parseLong(pending.registrationId()),
                                                0,
                                                1,
                                                List.of(f.other),
                                                null)));
        assertEquals("APPROVED", approve(f, pending).status());
    }

    @Test
    void staleVersionChangedPayloadAndRevokedRetryFailClosed() throws Exception {
        F f = fixture(true, true, true);
        var c = submitCommand(f);
        var r = submit(f, c);
        assertThrows(
                RuntimeException.class,
                () ->
                        submit(
                                f,
                                new Command(
                                        c.commandId(),
                                        "SUBMIT",
                                        f.tournament,
                                        f.team,
                                        0,
                                        List.of(f.other),
                                        null)));
        var approved = approve(f, r);
        assertThrows(
                RuntimeException.class,
                () -> unit.writer(unit.em).execute(f.owner, f.tournament, approveCommand(r)));
        sql(fixture, "DELETE FROM user_roles WHERE user_id=?", f.owner);
        assertThrows(SecurityException.class, () -> submit(f, c));
        assertEquals(1, count(f, "tournament_official_entries"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "REGISTRATION",
                "SNAPSHOT",
                "FREEZE",
                "AUDIT",
                "OFFICIAL_ENTRY",
                "MAPPING",
                "FLUSH",
                "TRIGGER",
                "COMMIT"
            })
    void failureRollsBackPhysicalRowsAtOwningBoundary(String stage) throws Exception {
        F f = fixture(true, true, true);
        Receipt pending = stage.equals("REGISTRATION") ? null : submit(f, submitCommand(f));
        Command command = pending == null ? submitCommand(f) : approveCommand(pending);
        AtomicBoolean once = new AtomicBoolean();
        if (stage.equals("COMMIT")) unit.manager.failBeforeCommit.set(true);
        EntityManager observed =
                intercept(
                        unit.em,
                        (method, args, value) -> {
                            String sql = args.length > 0 ? args[0].toString() : "";
                            boolean hit =
                                    method.equals("executeUpdate")
                                            && (stage.equals("REGISTRATION")
                                                            && sql.startsWith(
                                                                    "INSERT INTO tournament_registration_requests")
                                                    || stage.equals("SNAPSHOT")
                                                            && sql.startsWith(
                                                                    "INSERT INTO tournament_approved_players")
                                                    || stage.equals("FREEZE")
                                                            && sql.startsWith(
                                                                    "UPDATE tournament_approved_rosters SET capture_state")
                                                    || stage.equals("AUDIT")
                                                            && sql.startsWith(
                                                                    "INSERT INTO registration_workflow_commands")
                                                    || stage.equals("OFFICIAL_ENTRY")
                                                            && sql.startsWith(
                                                                    "INSERT INTO tournament_teams")
                                                    || stage.equals("MAPPING")
                                                            && sql.startsWith(
                                                                    "INSERT INTO tournament_official_entries"));
                            if (stage.equals("TRIGGER")
                                    && method.equals("executeUpdate")
                                    && sql.startsWith("INSERT INTO tournament_approved_rosters")
                                    && once.compareAndSet(false, true)) {
                                unit.em
                                        .createNativeQuery(
                                                "UPDATE tournament_approved_rosters SET capture_state='FROZEN' WHERE request_id=:id")
                                        .setParameter("id", command.targetId())
                                        .executeUpdate();
                            }
                            if ((hit || stage.equals("FLUSH") && method.equals("flush"))
                                    && once.compareAndSet(false, true))
                                throw new IllegalStateException("INJECTED_BEFORE_OWNER_COMMIT");
                        });
        assertThrows(
                RuntimeException.class,
                () -> unit.writer(observed).execute(f.owner, f.tournament, command));
        noApproval(f);
        if (pending == null) assertEquals(0, count(f, "tournament_registration_requests"));
        else
            assertEquals(
                    List.of("PENDING", 1L),
                    rows(
                                    fixture,
                                    "SELECT status,version FROM tournament_registration_requests WHERE id=?",
                                    Long.parseLong(pending.registrationId()))
                            .getFirst());
        assertNotNull(unit.writer(unit.em).execute(f.owner, f.tournament, command));
    }

    @Test
    void lostAcknowledgmentAfterRealCommitReconcilesOriginalMaterialization() throws Exception {
        F f = fixture(true, true, true);
        var r = submit(f, submitCommand(f));
        var c = approveCommand(r);
        unit.manager.loseAcknowledgment.set(true);
        assertThrows(
                RuntimeException.class,
                () -> unit.writer(unit.em).execute(f.owner, f.tournament, c));
        assertEquals(1, count(f, "tournament_official_entries"));
        var first =
                rows(
                        fixture,
                        "SELECT materialization_command_id FROM tournament_official_entries WHERE tournament_id=?",
                        f.tournament);
        var receipt = unit.writer(unit.em).execute(f.owner, f.tournament, c);
        assertEquals(c.commandId(), receipt.commandId());
        assertEquals(
                first,
                rows(
                        fixture,
                        "SELECT materialization_command_id FROM tournament_official_entries WHERE tournament_id=?",
                        f.tournament));
    }

    @Test
    void immutableMappingReceiptFrozenSnapshotAndCanonicalIdentityAreEnforced() throws Exception {
        F f = fixture(true, true, true);
        var approved = approve(f, submit(f, submitCommand(f)));
        long request = Long.parseLong(approved.registrationId()), entry = official(approved);
        for (String sql :
                List.of(
                        "UPDATE tournament_official_entries SET team_id=team_id+1 WHERE request_id=?",
                        "DELETE FROM tournament_official_entries WHERE request_id=?",
                        "UPDATE tournament_approved_players SET membership_generation=membership_generation+1 WHERE request_id=?",
                        "DELETE FROM tournament_approved_rosters WHERE request_id=?"))
            assertThrows(SQLException.class, () -> sql(fixture, sql, request));
        assertThrows(
                SQLException.class,
                () ->
                        sql(
                                fixture,
                                "UPDATE tournament_teams SET team_id=team_id+1 WHERE id=?",
                                entry));
        assertThrows(
                SQLException.class,
                () ->
                        sql(
                                fixture,
                                "UPDATE tournament_materialization_receipts SET command_fingerprint=REPEAT('a',64) WHERE command_id=(SELECT materialization_command_id FROM tournament_official_entries WHERE request_id=?)",
                                request));
    }

    @Test
    void currentMembershipChangesNeverRecaptureFrozenGeneration() throws Exception {
        F f = fixture(true, true, true);
        var submitted = submit(f, submitCommand(f));
        var command = approveCommand(submitted);
        var receipt = unit.writer(unit.em).execute(f.owner, f.tournament, command);
        var before =
                rows(
                        fixture,
                        "SELECT * FROM tournament_approved_players WHERE request_id=?",
                        Long.parseLong(receipt.registrationId()));
        login(f.player);
        unit.membership()
                .execute(
                        new JpaTeamMembershipWriter.Command(
                                uuid(), Operation.LEAVE, f.team, f.player, 1, 2, null));
        assertEquals(receipt, unit.writer(unit.em).execute(f.owner, f.tournament, command));
        assertEquals(
                before,
                rows(
                        fixture,
                        "SELECT * FROM tournament_approved_players WHERE request_id=?",
                        Long.parseLong(receipt.registrationId())));
    }

    @Test
    void legacyPairRemainsQuarantined() throws Exception {
        F f = fixture(true, true, true);
        var r = submit(f, submitCommand(f));
        sql(
                fixture,
                "INSERT INTO tournament_teams(tournament_id,team_id,registration_status) VALUES(?,?,'APPROVED')",
                f.tournament,
                f.team);
        assertThrows(RuntimeException.class, () -> approve(f, r));
        assertEquals(0, count(f, "tournament_official_entries"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MISSING", "CORRUPT"})
    void untrustedSubmitHistoryCannotAuthorizeApproval(String mode) throws Exception {
        F f = fixture(true, true, true);
        long request;
        try (var c = fixture.getConnection()) {
            c.setAutoCommit(false);
            request =
                    insert(
                            c,
                            "INSERT INTO tournament_registration_requests(tournament_id,team_id,sport_id,season_id,is_ranked,version,nomination_version,status,submitted_by,submitted_at) VALUES(?,?,?,?,1,1,1,'PENDING',?,?)",
                            f.tournament,
                            f.team,
                            f.sport,
                            f.season,
                            f.owner,
                            Timestamp.from(NOW));
            sql(
                    c,
                    "INSERT INTO tournament_registration_nominations(request_id,nomination_version,user_id,nominated_by,nominated_at) VALUES(?,1,?,?,?)",
                    request,
                    f.player,
                    f.owner,
                    Timestamp.from(NOW));
            if (mode.equals("CORRUPT"))
                sql(
                        c,
                        "INSERT INTO registration_workflow_commands(command_id,operation,command_fingerprint,actor_user_id,request_id,expected_version,resulting_version,receipt_json,occurred_at) VALUES(?,'SUBMIT',REPEAT('A',64),?,?,0,1,'{}',?)",
                        uuid(),
                        f.owner,
                        request,
                        Timestamp.from(NOW));
            c.commit();
        }
        Command command = new Command(uuid(), "APPROVE", request, 0, 1, List.of(), null);
        assertThrows(
                RuntimeException.class,
                () -> unit.writer(unit.em).execute(f.owner, f.tournament, command));
        noApproval(f);
    }

    @Test
    void lowercaseHashAndWrongCompositeScopeCannotBeInserted() throws Exception {
        F f = fixture(true, true, true);
        var submitted = submit(f, submitCommand(f));
        assertThrows(
                SQLException.class,
                () ->
                        sql(
                                fixture,
                                "INSERT INTO tournament_approved_rosters(request_id,tournament_id,team_id,sport_id,season_id,is_ranked,nomination_version,approval_version,approved_by,approved_at,member_count,capture_state,roster_fingerprint) VALUES(?,?,?,?,?,1,1,2,?,?,1,'CAPTURING',REPEAT('a',64))",
                                Long.parseLong(submitted.registrationId()),
                                f.tournament,
                                f.team,
                                f.sport,
                                f.season,
                                f.owner,
                                Timestamp.from(NOW)));
        assertThrows(
                SQLException.class,
                () ->
                        sql(
                                fixture,
                                "INSERT INTO tournament_official_entries(request_id,tournament_team_id,tournament_id,team_id,sport_id,season_id,approve_command_id,approval_version,roster_fingerprint,materialization_command_id,materialized_at) VALUES(?,999999,?,?,?,?,?,2,REPEAT('A',64),?,?)",
                                Long.parseLong(submitted.registrationId()),
                                f.tournament,
                                f.team + 9999,
                                f.sport,
                                f.season,
                                uuid(),
                                uuid(),
                                Timestamp.from(NOW)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMMIT", "ROLLBACK", "SAME_COMMAND", "SAME_REQUEST"})
    void realSportLockWaitArbitratesFinalApprovalSlotAndMaterialization(String mode)
            throws Exception {
        F first = fixture(true, true, true),
                second = mode.startsWith("SAME_") ? first : fixture(first, true, true, true);
        var aRequest = submit(first, submitCommand(first));
        var bRequest = mode.startsWith("SAME_") ? aRequest : submit(second, submitCommand(second));
        var aCommand = approveCommand(aRequest);
        var bCommand = mode.equals("SAME_COMMAND") ? aCommand : approveCommand(bRequest);
        CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicLong aThread = new AtomicLong(), bThread = new AtomicLong();
        AtomicBoolean paused = new AtomicBoolean();
        var pool = Executors.newFixedThreadPool(2);
        EntityManager gated =
                intercept(
                        unit.em,
                        (method, args, value) -> {
                            if (method.equals("find")
                                    && args.length > 0
                                    && args[0] == com.sporthub.entity.Sport.class
                                    && paused.compareAndSet(false, true)) {
                                locked.countDown();
                                try {
                                    if (!release.await(15, TimeUnit.SECONDS))
                                        throw new IllegalStateException(
                                                "LOCK_TEST_RELEASE_TIMEOUT");
                                } catch (InterruptedException error) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException("INTERRUPTED");
                                }
                            }
                            if (mode.equals("ROLLBACK")
                                    && method.equals("executeUpdate")
                                    && args[0].toString()
                                            .startsWith("INSERT INTO tournament_official_entries"))
                                throw new IllegalStateException("INJECTED_WINNER_ROLLBACK");
                        });
        try {
            Future<Receipt> a =
                    pool.submit(
                            () -> {
                                aThread.set(Thread.currentThread().threadId());
                                return unit.writer(gated)
                                        .execute(first.owner, first.tournament, aCommand);
                            });
            assertTrue(locked.await(10, TimeUnit.SECONDS));
            Future<Receipt> b =
                    pool.submit(
                            () -> {
                                bThread.set(Thread.currentThread().threadId());
                                return unit.writer(unit.em)
                                        .execute(first.owner, first.tournament, bCommand);
                            });
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean wait = false;
            while (System.nanoTime() < until) {
                if (b.isDone()) get(b);
                Long blocker = runtime.connections.get(aThread.get()),
                        requester = runtime.connections.get(bThread.get());
                if (blocker != null
                        && requester != null
                        && number(
                                        fixture,
                                        "SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.threads r ON r.THREAD_ID=w.REQUESTING_THREAD_ID JOIN performance_schema.threads b ON b.THREAD_ID=w.BLOCKING_THREAD_ID WHERE r.PROCESSLIST_ID=? AND b.PROCESSLIST_ID=?",
                                        requester,
                                        blocker)
                                > 0) {
                    wait = true;
                    break;
                }
                Thread.sleep(25);
            }
            assertTrue(wait, "ACTUAL_PERFORMANCE_SCHEMA_WAIT_REQUIRED");
            release.countDown();
            if (mode.equals("ROLLBACK")) {
                assertThrows(RuntimeException.class, () -> get(a));
                assertNotNull(get(b));
            } else {
                Receipt winner = get(a);
                if (mode.equals("SAME_COMMAND")) assertEquals(winner, get(b));
                else assertThrows(RuntimeException.class, () -> get(b));
            }
            assertEquals(1, count(first, "tournament_teams"));
            assertEquals(1, count(first, "tournament_official_entries"));
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        }
    }

    static <T> T get(Future<T> future) throws Exception {
        try {
            return future.get(20, TimeUnit.SECONDS);
        } catch (ExecutionException error) {
            if (error.getCause() instanceof RuntimeException r) throw r;
            if (error.getCause() instanceof Error e) throw e;
            throw error;
        }
    }

    static Instant utc(Object value) {
        if (value instanceof Timestamp t) return t.toLocalDateTime().toInstant(ZoneOffset.UTC);
        if (value instanceof LocalDateTime d) return d.toInstant(ZoneOffset.UTC);
        throw new IllegalStateException("UTC_TIMESTAMP_REQUIRED");
    }
}
