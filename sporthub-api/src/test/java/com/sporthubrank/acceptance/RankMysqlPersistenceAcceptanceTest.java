package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.RankMysqlAcceptanceSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.*;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import jakarta.persistence.EntityManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@EnabledIfSystemProperty(named = PROPERTY, matches = CONSENT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RankMysqlPersistenceAcceptanceTest {
    private MySQLContainer<?> mysql;
    private DataSource ds;
    private Unit unit;
    private Path evidence;
    private Throwable primaryFailure;

    @RegisterExtension
    final TestWatcher failures =
            new TestWatcher() {
                @Override
                public void testFailed(ExtensionContext context, Throwable cause) {
                    remember(cause);
                }
            };

    private static final Instant TIME = Instant.parse("2026-11-24T08:30:00.123456Z");

    private MySQLContainer<?> start(String database) {
        requireConsent(System.getProperty(PROPERTY));
        var container =
                new MySQLContainer<>(DockerImageName.parse(IMAGE))
                        .withDatabaseName(database)
                        .withUsername("root")
                        .withPassword(UUID.randomUUID().toString())
                        .withReuse(false);
        try {
            container.start();
            return container;
        } catch (RuntimeException | Error failure) {
            cleanup(failure, null, container::stop);
            throw failure;
        }
    }

    @BeforeAll
    void initialize() throws Throwable {
        requireConsent(System.getProperty(PROPERTY));

        var source = sources();
        evidence =
                Path.of(
                                System.getProperty("basedir", "."),
                                "../.audit-local",
                                "rank-mysql-acceptance-" + UUID.randomUUID())
                        .toAbsolutePath()
                        .normalize();
        Files.createDirectories(evidence);
        var manifest = new StringBuilder("Image=" + IMAGE + "\nFlyway=9.22.3\n");
        for (var file : source)
            manifest.append(file.name())
                    .append(" SHA256=")
                    .append(file.sha256())
                    .append(" parsedStatements=")
                    .append(file.statements().size())
                    .append('\n');
        Files.writeString(evidence.resolve("sources.txt"), manifest);
        try {
            mysql = start("rank_acceptance");
            ds = datasource(mysql, mysql.getUsername(), mysql.getPassword());
            assertEquals("8.0.46", scalar(ds, "SELECT VERSION()"));
            assertEquals("rank_acceptance", scalar(ds, "SELECT DATABASE()"));
            var baseline = flyway(ds, "4", null);
            assertEquals(4, baseline.migrate().migrationsExecuted);
            baseline.validate();
            history(ds, 4);
            Path staged = evidence.resolve("drafts");
            Files.createDirectory(staged);
            for (var file : source)
                if (Arrays.asList(DRAFTS).contains(file.name())) {
                    Files.write(staged.resolve(file.name()), file.bytes());
                    assertArrayEquals(
                            file.bytes(), Files.readAllBytes(staged.resolve(file.name())));
                    for (int n = 0; n < file.statements().size(); n++)
                        Files.writeString(
                                evidence.resolve(file.name() + ".statement-" + (n + 1) + ".txt"),
                                file.statements().get(n));
                }

            requireConsent(System.getProperty(PROPERTY));
            var seasons = flyway(ds, "9", staged);
            var combined = stagedInventory(staged, source);
            actualFlywayInventory(seasons, combined);
            assertEquals(5, seasons.migrate().migrationsExecuted);
            seasons.validate();
            history(ds, 9);
            for (var info : seasons.info().applied())
                Files.writeString(
                        evidence.resolve("history.txt"),
                        info.getVersion()
                                + " checksum="
                                + info.getChecksum()
                                + " state="
                                + info.getState()
                                + "\n",
                        StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND);
            unit = new Unit(ds);
        } catch (Throwable failure) {
            remember(failure);
            try {
                failureEvidence(failure);
            } catch (Throwable reporting) {
                if (reporting != failure) failure.addSuppressed(reporting);
            }
            releaseResources(failure);
            throw failure;
        }
    }

    private void failureEvidence(Throwable failure) throws Exception {
        var text = new StringBuilder("FailureType=" + failure.getClass().getName() + "\n");
        for (Throwable t = failure; t != null; t = t.getCause())
            if (t instanceof SQLException s)
                text.append("SQLState=")
                        .append(s.getSQLState())
                        .append(" vendorCode=")
                        .append(s.getErrorCode())
                        .append('\n');

        Files.writeString(evidence.resolve("failure.txt"), text);
        if (ds != null) {
            for (String query :
                    List.of(
                            "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name",
                            "SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema=DATABASE() ORDER BY trigger_name",
                            "SELECT version,script,success FROM flyway_schema_history ORDER BY installed_rank")) {
                try (var c = ds.getConnection();
                        var st = c.createStatement();
                        var r = st.executeQuery(query)) {
                    var snapshot = new StringBuilder(query + "\n");
                    while (r.next()) {
                        for (int i = 1; i <= r.getMetaData().getColumnCount(); i++)
                            snapshot.append(r.getString(i)).append('|');
                        snapshot.append('\n');
                    }
                    Files.writeString(
                            evidence.resolve("partial-state.txt"),
                            snapshot,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.APPEND);
                } catch (SQLException unavailable) {
                    Files.writeString(
                            evidence.resolve("partial-state.txt"),
                            "Snapshot unavailable SQLState="
                                    + unavailable.getSQLState()
                                    + " code="
                                    + unavailable.getErrorCode()
                                    + "\n",
                            StandardOpenOption.CREATE,
                            StandardOpenOption.APPEND);
                }
            }
        }
    }

    private void remember(Throwable failure) {
        if (primaryFailure == null) primaryFailure = failure;
        else if (failure != primaryFailure) primaryFailure.addSuppressed(failure);
    }

    private Throwable releaseResources(Throwable original) {
        var closingUnit = unit;
        var closingMysql = mysql;
        unit = null;
        mysql = null;
        return cleanup(original, closingUnit, closingMysql == null ? () -> {} : closingMysql::stop);
    }

    @AfterAll
    void releaseEphemeralResources() throws Throwable {
        Throwable outcome = releaseResources(primaryFailure);
        if (primaryFailure == null && outcome != null) throw outcome;
    }

    @Test
    void migratedMetadataHasSignedIdentityKeysChecksAndTriggers() throws Exception {
        history(ds, 9);
        for (String table : List.of("rank_seasons", "user_season_enrollments")) {
            assertEquals(
                    "bigint",
                    scalar(
                            ds,
                            "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name='id'",
                            table));
            assertEquals(
                    1L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name=? AND constraint_type='PRIMARY KEY'",
                            table));
            assertEquals(
                    "InnoDB",
                    scalar(
                            ds,
                            "SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?",
                            table));
        }
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND ((table_name='rank_seasons' AND column_name IN ('id','sport_id','occupied_sport_id')) OR (table_name='user_season_enrollments' AND column_name IN ('id','season_id','sport_id','user_id','user_sport_rank_id'))) AND column_type<>'bigint'"));
        assertEquals(
                "int",
                scalar(
                        ds,
                        "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_season_enrollments' AND column_name='initial_rating'"));
        assertEquals(
                "season_id,sport_id",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY ordinal_position) FROM information_schema.key_column_usage WHERE constraint_schema=DATABASE() AND constraint_name='fk_enrollment_season'"));
        assertEquals(
                "user_sport_rank_id,user_id,sport_id",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY ordinal_position) FROM information_schema.key_column_usage WHERE constraint_schema=DATABASE() AND constraint_name='fk_enrollment_rank'"));
        assertEquals(
                3L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='user_season_enrollments' AND update_rule='RESTRICT' AND delete_rule='RESTRICT'"));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND index_name='uk_rank_season_occupied' AND non_unique=0"));
        assertEquals(
                "season_id,user_id",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_season_enrollments' AND index_name='uk_season_enrollment_user' AND non_unique=0"));
        assertEquals(
                "sport_id,season_number",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND index_name='uk_rank_season_number' AND non_unique=0"));
        String occupied =
                scalar(
                                ds,
                                "SELECT generation_expression FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND column_name='occupied_sport_id'")
                        .toString();
        assertTrue(
                occupied.contains("ACTIVE")
                        && occupied.contains("CLOSING")
                        && occupied.contains("sport_id"));
        assertEquals(
                14L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name IN ('rank_seasons','user_season_enrollments') AND constraint_type='CHECK' AND enforced='YES'"));
        assertEquals(
                3L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND event_object_table IN ('rank_seasons','user_season_enrollments')"));
        assertEquals(
                6L,
                number(
                        ds,
                        "SELECT datetime_precision FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_season_enrollments' AND column_name='enrolled_at'"));
    }

    @Test
    void genuineSeasonCreateActivateStartCompleteClosePersistsWithUtcAndRealEvidence()
            throws Exception {
        RankSeasonMysqlAcceptanceScenarios.lifecycle(unit, ds, evidence);
    }

    @Test
    void realFinalizePersistsPreResetStandingsAndExactRetryWithoutSecondReset() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.finalizeAndRetry(unit, ds, evidence);
    }

    @Test
    void finalizeFailureAfterFlushedSnapshotsAndResetRollsBackActualDatabase() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.finalizeRollback(unit, ds, evidence);
    }

    @Test
    void realEmptySeasonVoidAHasImmutableReceiptAndIdempotentRetry() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.voidEmpty(unit, ds, evidence, true);
    }

    @Test
    void realEmptySeasonVoidBHasImmutableReceiptAndIdempotentRetry() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.voidEmpty(unit, ds, evidence, false);
    }

    @Test
    void ratedActivityAndResultSequencePreventVoidWithoutMutation() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.rejectRatedVoid(unit, ds);
    }

    @Test
    void missingCompletionEndBlocksFinalizeAndVoidWithoutMutation() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.rejectIncompleteCompletion(unit, ds, "end");
    }

    @Test
    void missingCompletionAuthorBlocksFinalizeAndVoidWithoutMutation() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.rejectIncompleteCompletion(unit, ds, "author");
    }

    @Test
    void invalidCompletionChronologyBlocksFinalizeAndVoidWithoutMutation() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.rejectIncompleteCompletion(
                unit, ds, "chronology");
    }

    @Test
    void missingBaselineRejectsVoidWithoutRepairOrTerminalMutation() throws Exception {
        RankSeasonTerminalMysqlAcceptanceScenarios.rejectMissingBaseline(unit, ds);
    }

    @Test
    void provenanceFailureRollsBackActualMatchRankHistoryAndSequence() throws Exception {
        RankSeasonMysqlAcceptanceScenarios.rollback(unit, ds, evidence);
    }

    @Test
    void concurrentCompletionUsesIndependentTransactionsAndPersistsExactlyOnce() throws Exception {
        RankSeasonMysqlAcceptanceScenarios.concurrentCompletion(unit, ds, evidence);
    }

    @Test
    void activationRollbackAfterFlushedBaselinesProofAndAuditIsAtomic() throws Exception {
        RankSeasonMysqlAcceptanceScenarios.activationRollback(unit, ds, evidence);
    }

    @Test
    void activationAndNewRankCreationSerializeAtSportBarrier() throws Exception {
        RankSeasonMysqlAcceptanceScenarios.activationRankRace(unit, ds, evidence);
    }

    @Test
    void v8TerminalSchemaHasImmutableConstraintsAndSixForeignKeys() throws Exception {
        for (String table :
                List.of(
                        "user_season_rank_results",
                        "rank_season_finalization_audits",
                        "rank_season_void_audits")) {
            assertEquals(
                    "InnoDB",
                    scalar(
                            ds,
                            "SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?",
                            table));
            assertEquals(
                    "bigint",
                    scalar(
                            ds,
                            "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name='id'",
                            table));
            assertEquals(
                    1L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name=? AND constraint_type='PRIMARY KEY'",
                            table));
        }
        assertEquals(
                "int",
                scalar(
                        ds,
                        "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_season_rank_results' AND column_name='final_rating'"));
        assertEquals(
                "int",
                scalar(
                        ds,
                        "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_season_rank_results' AND column_name='next_season_initial_rating'"));
        assertEquals(
                6L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name IN ('user_season_rank_results','rank_season_finalization_audits','rank_season_void_audits') AND update_rule='RESTRICT' AND delete_rule='RESTRICT'"));
        for (String name :
                List.of(
                        "uk_season_result_user",
                        "uk_season_result_position",
                        "uk_season_finalize_receipt",
                        "uk_season_void_receipt"))
            assertEquals(
                    1L,
                    number(
                            ds,
                            "SELECT COUNT(DISTINCT table_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name=? AND non_unique=0",
                            name),
                    name);
        assertEquals(
                "season_id,user_id",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name='uk_season_result_user'"));
        assertEquals(
                "season_id,final_position",
                scalar(
                        ds,
                        "SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name='uk_season_result_position'"));
        assertEquals(
                10L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name IN ('user_season_rank_results','rank_season_finalization_audits','rank_season_void_audits') AND constraint_type='CHECK' AND enforced='YES'"));
        for (String tableAndField :
                List.of(
                        "user_season_rank_results:archived_at",
                        "rank_season_finalization_audits:finalized_at",
                        "rank_season_void_audits:voided_at",
                        "rank_season_void_audits:created_at")) {
            var key = tableAndField.split(":");
            assertEquals(
                    6L,
                    number(
                            ds,
                            "SELECT datetime_precision FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND column_name=?",
                            key[0],
                            key[1]));
        }
        for (String trigger :
                List.of(
                        "tr_season_result_immutable",
                        "tr_finalize_audit_immutable",
                        "tr_void_audit_immutable")) {
            assertEquals(
                    "UPDATE",
                    scalar(
                            ds,
                            "SELECT event_manipulation FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name=?",
                            trigger));
            assertEquals(
                    "BEFORE",
                    scalar(
                            ds,
                            "SELECT action_timing FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name=?",
                            trigger));
            assertTrue(
                    scalar(
                                    ds,
                                    "SELECT action_statement FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name=?",
                                    trigger)
                            .toString()
                            .contains("SIGNAL SQLSTATE '45000'"),
                    trigger);
        }

        long[] identity = unit.identities();
        long season = season(identity[1], 73, "UPCOMING");
        LocalDateTime at = LocalDateTime.of(2026, 11, 27, 8, 10, 0, 123456000);
        try (var connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO user_season_rank_results "
                                        + "(season_id,user_id,final_rating,final_tier,final_position,ranked_matches,wins,losses,draws,next_season_initial_rating,archived_at) "
                                        + "VALUES (?,?,-17,'IRON',1,0,0,0,0,-9,?)")) {
                    insert.setLong(1, season);
                    insert.setLong(2, identity[0]);
                    insert.setObject(3, at);
                    assertEquals(1, insert.executeUpdate());
                }
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO rank_season_finalization_audits "
                                        + "(season_id,sport_id,actor_user_id,previous_version,new_version,policy_id,outcome,evidence_fingerprint,snapshot_fingerprint,snapshot_count,finalized_at) "
                                        + "VALUES (?,?,?,2,3,'RANK_SEASON_FINALIZATION_V1','FINALIZED',?,?,1,?)")) {
                    insert.setLong(1, season);
                    insert.setLong(2, identity[1]);
                    insert.setLong(3, identity[0]);
                    insert.setString(4, "A".repeat(64));
                    insert.setString(5, "B".repeat(64));
                    insert.setObject(6, at);
                    assertEquals(1, insert.executeUpdate());
                }
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO rank_season_void_audits "
                                        + "(season_id,sport_id,actor_user_id,previous_status,previous_version,policy_id,empty_classification,reason,evidence_fingerprint,voided_at,created_at) "
                                        + "VALUES (?,?,?,'CLOSING',2,'EMPTY_SEASON_VOID_V1','A','schema-only rollback probe',?,?,?)")) {
                    insert.setLong(1, season);
                    insert.setLong(2, identity[1]);
                    insert.setLong(3, identity[0]);
                    insert.setString(4, "A".repeat(64));
                    insert.setObject(5, at);
                    insert.setObject(6, at);
                    assertEquals(1, insert.executeUpdate());
                }
                for (String table :
                        List.of(
                                "user_season_rank_results",
                                "rank_season_finalization_audits",
                                "rank_season_void_audits")) {
                    try (var update =
                            connection.prepareStatement(
                                    "UPDATE " + table + " SET id=id WHERE season_id=?")) {
                        update.setLong(1, season);
                        var rejected =
                                assertThrows(
                                        SQLException.class,
                                        update::executeUpdate,
                                        table + " immutable UPDATE");
                        assertEquals(1644, rejected.getErrorCode(), table);
                    }
                }
            } finally {
                connection.rollback();
            }
        }
        for (String table :
                List.of(
                        "user_season_rank_results",
                        "rank_season_finalization_audits",
                        "rank_season_void_audits"))
            assertEquals(
                    0L,
                    number(ds, "SELECT COUNT(*) FROM " + table + " WHERE season_id=?", season),
                    table + " synthetic receipt leaked");
    }

    @Test
    void seasonChecksIdentityOccupiedSportAndProofMutationRejectInvalidRows() throws Exception {
        long[] ids = unit.identities();
        long upcoming = season(ids[1], 1, "UPCOMING");
        rejects(1062, () -> season(ids[1], 1, "UPCOMING"));

        season(ids[1], 2, "CLOSING");
        rejects(1062, () -> season(ids[1], 3, "CLOSING"));
        rejects(1452, () -> season(Long.MAX_VALUE, 1, "UPCOMING"));
        rejects(3819, () -> season(ids[1], 0, "UPCOMING"));
        rejects(3819, () -> season(ids[1], 4, "upcoming"));
        for (String assignment :
                List.of("end_at=start_at", "version=0", "result_sequence=-1", "reset_ratio=0.25"))
            rejects(
                    3819,
                    () ->
                            execute(
                                    ds,
                                    "UPDATE rank_seasons SET " + assignment + " WHERE id=?",
                                    upcoming));
        rejects(
                1644,
                () ->
                        execute(
                                ds,
                                "UPDATE rank_seasons SET enrollment_activated_at=start_at WHERE id=?",
                                upcoming));
        assertNull(
                scalar(
                        ds,
                        "SELECT enrollment_activated_at FROM rank_seasons WHERE id=?",
                        upcoming));
    }

    @Test
    void enrollmentConstraintsUtcAndRuntimeDeletePolicyUseUpcomingBaselinesOnly() throws Exception {
        long[] ids = unit.identities();
        long season = season(ids[1], 1, "UPCOMING");
        var created = new RankCreationCore(unit.store, Clock.systemUTC());

        assertThrows(ConflictException.class, () -> created.create(ids[0], ids[1]));
        long rank = fixtureRank(ids[0], ids[1], -17, 3);
        long[] other = unit.identities();

        rejects(
                1452,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank + 1000000,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1452,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                other[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1644,
                () ->
                        enrollment(
                                season,
                                other[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                3819,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "BRONZE",
                                3,
                                3));
        rejects(
                3819,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "IRON",
                                3,
                                -1));
        rejects(
                3819,
                () ->
                        enrollment(
                                season, ids[1], ids[0], rank, "FRESH_START", 2, -17, "IRON", 3, 3));
        rejects(
                3819,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "legacy_carry_forward",
                                2,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1644,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                1,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1644,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                0,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1644,
                () -> enrollment(season, ids[1], ids[0], rank, "NEW_RANK", 2, 0, "IRON", 0, 0));
        rejects(
                3819,
                () ->
                        execute(
                                ds,
                                "INSERT INTO user_season_enrollments (season_id,sport_id,user_id,user_sport_rank_id,activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES (?,?,?,?,2,-17,'IRON',3,3,0,0,'LEGACY_CARRY_FORWARD',?,?)",
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                LocalDateTime.ofInstant(TIME, ZoneOffset.UTC),
                                LocalDateTime.ofInstant(TIME.plusSeconds(1), ZoneOffset.UTC)));
        Enrollment baseline =
                new Enrollment(
                        season,
                        ids[1],
                        ids[0],
                        rank,
                        2,
                        -17,
                        "IRON",
                        3,
                        3,
                        0,
                        0,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        TIME,
                        TIME);
        diagnoseUpcomingBaseline(baseline);
        long enrollment;
        try {
            enrollment =
                    unit.tx.execute(
                            status -> {
                                var entity = UserSeasonEnrollmentEntity.from(baseline);
                                unit.em.persist(entity);
                                unit.em.flush();
                                return entity.getId();
                            });
        } catch (RuntimeException failure) {
            var diagnostic =
                    new StringBuilder("JPA insert FAILED; fixture/mapping/trigger unchanged.\n");
            for (Throwable cause = failure; cause != null; cause = cause.getCause())
                if (cause instanceof SQLException sql)
                    diagnostic
                            .append("SQLState=")
                            .append(sql.getSQLState())
                            .append(" vendorCode=")
                            .append(sql.getErrorCode())
                            .append('\n');
            try {
                Files.writeString(evidence.resolve("legacy-jpa-outcome.txt"), diagnostic);
            } catch (Exception reporting) {
                failure.addSuppressed(reporting);
            }
            throw failure;
        }
        rejects(
                1062,
                () ->
                        enrollment(
                                season,
                                ids[1],
                                ids[0],
                                rank,
                                "LEGACY_CARRY_FORWARD",
                                2,
                                -17,
                                "IRON",
                                3,
                                3));
        rejects(
                1644,
                () ->
                        execute(
                                ds,
                                "UPDATE user_season_enrollments SET initial_rating=initial_rating WHERE id=?",
                                enrollment));
        assertEquals(
                3L, number(ds, "SELECT ranked_matches FROM user_sport_ranks WHERE id=?", rank));
        assertEquals(
                -17L, number(ds, "SELECT rating_points FROM user_sport_ranks WHERE id=?", rank));
        unit.tx.execute(
                status -> {
                    assertEquals(
                            baseline,
                            unit.em.find(UserSeasonEnrollmentEntity.class, enrollment).snapshot());
                    return null;
                });
        try (var c = ds.getConnection();
                var st = c.createStatement()) {
            st.execute("SET time_zone='+07:00'");
            try (var r =
                    st.executeQuery(
                            "SELECT enrolled_at FROM user_season_enrollments WHERE id="
                                    + enrollment)) {
                assertTrue(r.next());
                assertEquals(
                        LocalDateTime.ofInstant(TIME, ZoneOffset.UTC),
                        r.getObject(1, LocalDateTime.class));
            }
        }

        long[] fresh = unit.identities();
        long freshSeason = season(fresh[1], 1, "UPCOMING");
        long freshRank = fixtureRank(fresh[0], fresh[1], 0, 0);
        enrollment(freshSeason, fresh[1], fresh[0], freshRank, "FRESH_START", 2, 0, "IRON", 0, 0);
        rejects(
                1644,
                () ->
                        execute(
                                ds,
                                "INSERT INTO user_season_enrollments (season_id,sport_id,user_id,user_sport_rank_id,activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES (?,?,?,?,2,0,'IRON',0,0,0,0,'FRESH_START',?,?)",
                                freshSeason,
                                fresh[1],
                                fresh[0],
                                freshRank,
                                LocalDateTime.of(2026, 11, 24, 10, 0),
                                LocalDateTime.of(2026, 11, 24, 10, 0)));
        runtimeDeleteDenied(enrollment);
    }

    @Test
    void noSeasonCreatesRealInitialRankWithoutEnrollment() throws Exception {
        long[] ids = unit.identities();
        assertTrue(unit.store.findRank(ids[0], ids[1]).isEmpty());
        var core = new RankCreationCore(unit.store, Clock.systemUTC());
        var result = core.create(ids[0], ids[1]);
        assertTrue(result.createdByRequest());
        assertTrue(result.rank().id() > 0);
        assertTrue(RankCreationPolicy.isPersistedInitialRank(result.rank(), ids[0], ids[1]));
        assertEquals(1L, rankCount(ds, ids));
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM user_season_enrollments WHERE user_id=? AND sport_id=?",
                        ids[0],
                        ids[1]));
        assertThrows(ConflictException.class, () -> core.create(ids[0], ids[1]));
        assertEquals(result.rank(), unit.store.findRank(ids[0], ids[1]).orElseThrow());
        unit.tx.execute(
                status -> {
                    var rank =
                            unit.em.find(
                                    com.sporthub.entity.UserSportRank.class, result.rank().id());
                    rank.setRatingPoints(-17);
                    rank.setRankedMatches(3);
                    rank.setWins(1);
                    rank.setLosses(2);
                    return null;
                });
        var lifetime = unit.store.findRank(ids[0], ids[1]).orElseThrow();
        assertThrows(ConflictException.class, () -> core.create(ids[0], ids[1]));
        assertEquals(lifetime, unit.store.findRank(ids[0], ids[1]).orElseThrow());
    }

    @Test
    void simultaneousAbsentPrechecksReturnOneTrueAndOneFalse() throws Exception {
        long[] ids = unit.identities();
        var barrier = new CyclicBarrier(2);
        var transactions = new ConcurrentLinkedQueue<TransactionWitness>();
        var store =
                new ForwardStore(unit.store) {
                    @Override
                    public Optional<Rank> findRank(long user, long sport) {
                        var absent = super.findRank(user, sport);
                        assertTrue(absent.isEmpty());
                        try {
                            barrier.await(15, TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                        return absent;
                    }

                    @Override
                    public <T> T inSportTransaction(long sport, Function<LockedSport, T> action) {
                        return delegate.inSportTransaction(
                                sport,
                                locked -> {
                                    assertTrue(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive());
                                    assertEquals(
                                            TransactionDefinition.ISOLATION_READ_COMMITTED,
                                            TransactionSynchronizationManager
                                                    .getCurrentTransactionIsolationLevel());
                                    var holder =
                                            (EntityManagerHolder)
                                                    TransactionSynchronizationManager.getResource(
                                                            unit.emf);
                                    assertNotNull(holder);
                                    EntityManager actual = holder.getEntityManager();
                                    assertTrue(actual.getTransaction().isActive());
                                    Object[] row =
                                            (Object[])
                                                    actual.createNativeQuery(
                                                                    "SELECT CONNECTION_ID(), @@transaction_isolation")
                                                            .getSingleResult();
                                    assertEquals("READ-COMMITTED", row[1]);
                                    transactions.add(
                                            new TransactionWitness(
                                                    actual,
                                                    ((Number) row[0]).longValue(),
                                                    Thread.currentThread().threadId()));

                                    return action.apply(locked);
                                });
                    }
                };
        var core = new RankCreationCore(store, Clock.systemUTC());
        var threads = Executors.newFixedThreadPool(2);
        try {
            var first = threads.submit(() -> core.create(ids[0], ids[1]));
            var second = threads.submit(() -> core.create(ids[0], ids[1]));
            var a = first.get(30, TimeUnit.SECONDS);
            var b = second.get(30, TimeUnit.SECONDS);
            assertNotEquals(a.createdByRequest(), b.createdByRequest());
            assertEquals(a.rank(), b.rank());
            assertTrue(RankCreationPolicy.isPersistedInitialRank(a.rank(), ids[0], ids[1]));
            assertEquals(1L, rankCount(ds, ids));
            assertEquals(a.rank(), unit.store.findRank(ids[0], ids[1]).orElseThrow());
            assertEquals(2, transactions.size());
            var witnesses = new ArrayList<>(transactions);
            assertNotSame(witnesses.get(0).entityManager(), witnesses.get(1).entityManager());
            assertNotEquals(witnesses.get(0).connectionId(), witnesses.get(1).connectionId());
            assertNotEquals(witnesses.get(0).threadId(), witnesses.get(1).threadId());
            Files.writeString(
                    evidence.resolve("concurrency.txt"),
                    witnesses.stream()
                            .map(
                                    w ->
                                            "thread="
                                                    + w.threadId()
                                                    + " connectionId="
                                                    + w.connectionId()
                                                    + " emIdentity="
                                                    + System.identityHashCode(w.entityManager())
                                                    + " active=true isolation=READ-COMMITTED")
                            .collect(java.util.stream.Collectors.joining("\n")));
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void injectedFailureAfterRealFlushedInsertRollsBackWithoutReceipt() throws Exception {
        long[] ids = unit.identities();
        var observed = new AtomicBoolean();
        var receiptReturned = new AtomicBoolean();
        var core =
                new RankCreationCore(
                        new ForwardStore(unit.store) {
                            @Override
                            public <T> T inSportTransaction(
                                    long sport, Function<LockedSport, T> action) {
                                return delegate.inSportTransaction(
                                        sport,
                                        locked -> {
                                            action.apply(locked);
                                            unit.em.flush();
                                            assertTrue(
                                                    TransactionSynchronizationManager
                                                            .isActualTransactionActive());
                                            assertEquals(
                                                    1L,
                                                    ((Number)
                                                                    unit.em
                                                                            .createNativeQuery(
                                                                                    "SELECT COUNT(*) FROM user_sport_ranks WHERE user_id=:u AND sport_id=:s")
                                                                            .setParameter(
                                                                                    "u", ids[0])
                                                                            .setParameter(
                                                                                    "s", ids[1])
                                                                            .getSingleResult())
                                                            .longValue());
                                            observed.set(true);
                                            throw new InjectedFailure();
                                        });
                            }
                        },
                        Clock.systemUTC());
        assertThrows(
                InjectedFailure.class,
                () -> {
                    core.create(ids[0], ids[1]);
                    receiptReturned.set(true);
                });
        assertFalse(receiptReturned.get());
        assertTrue(observed.get());
        assertEquals(0L, rankCount(ds, ids));
        assertTrue(unit.store.findRank(ids[0], ids[1]).isEmpty());
    }

    @Test
    void genuinelyMissingSeasonTableIsNotTreatedAsNoSeasons() throws Exception {

        try (var missing = start("rank_missing_season")) {
            var source = datasource(missing, missing.getUsername(), missing.getPassword());
            flyway(source, "4", null).migrate();
            history(source, 4);
            try (var incomplete = new Unit(source, false)) {
                long[] ids = incomplete.identities();
                var failure =
                        assertThrows(
                                RankPersistenceException.class,
                                () ->
                                        new RankCreationCore(incomplete.store, Clock.systemUTC())
                                                .create(ids[0], ids[1]));
                assertEquals(RankPersistenceException.Kind.MISSING_SCHEMA, failure.kind());
                assertEquals(0L, rankCount(source, ids));
            }
        }
    }

    private void runtimeDeleteDenied(long id) throws Exception {
        String password = UUID.randomUUID().toString();
        execute(ds, "CREATE USER 'rank_runtime'@'%' IDENTIFIED BY '" + password + "'");
        execute(
                ds,
                "GRANT SELECT, INSERT ON rank_acceptance.user_season_enrollments TO 'rank_runtime'@'%'");
        var runtime = datasource(mysql, "rank_runtime", password);
        assertEquals(
                1L, number(runtime, "SELECT COUNT(*) FROM user_season_enrollments WHERE id=?", id));
        rejects(1142, () -> execute(runtime, "DELETE FROM user_season_enrollments WHERE id=?", id));
        assertEquals(1L, number(ds, "SELECT COUNT(*) FROM user_season_enrollments WHERE id=?", id));
        Files.writeString(
                evidence.resolve("runtime-delete-policy.txt"),
                "Synthetic rank_runtime account: DELETE rejected (1142), row preserved.\n"
                        + "Real SportHub runtime identity and effective DELETE privileges: NOT VERIFIED.\n");
    }

    private void diagnoseUpcomingBaseline(Enrollment baseline) throws Exception {
        LocalDateTime enrolled = LocalDateTime.ofInstant(baseline.enrolledAt(), ZoneOffset.UTC);
        LocalDateTime created = LocalDateTime.ofInstant(baseline.createdAt(), ZoneOffset.UTC);
        var text =
                new StringBuilder(
                                "Intended fixture predicates; actual JPA wire binding is characterized offline.\n")
                        .append("JVM=")
                        .append(ZoneId.systemDefault())
                        .append(" hibernate.jdbc.time_zone=")
                        .append(unit.emf.getProperties().get("hibernate.jdbc.time_zone"))
                        .append('\n')
                        .append("source=")
                        .append(baseline.enrollmentSource().name())
                        .append(" activationVersion=")
                        .append(baseline.activationVersion())
                        .append(" enrolledAt=")
                        .append(enrolled)
                        .append(" createdAt=")
                        .append(created)
                        .append('\n');
        try (var c = ds.getConnection()) {
            var driver = c.unwrap(com.mysql.cj.jdbc.JdbcConnection.class).getPropertySet();
            text.append("connectionTimeZone=")
                    .append(driver.getStringProperty("connectionTimeZone").getValue())
                    .append(" forceConnectionTimeZoneToSession=")
                    .append(
                            driver.getBooleanProperty("forceConnectionTimeZoneToSession")
                                    .getValue())
                    .append('\n');
            String query =
                    "SELECT status,version,start_at,end_at,@@session.time_zone AS session_zone,"
                            + " sport_id=? AS sport_match,status='UPCOMING' AS upcoming,"
                            + " ? IN ('FRESH_START','LEGACY_CARRY_FORWARD') AS activation_source,"
                            + " ?=version+1 AS activation_version_match,? >= start_at AS at_or_after_start,"
                            + " ? < end_at AS before_end,?=? AS equal_timestamps FROM rank_seasons WHERE id=?";
            try (var p = c.prepareStatement(query)) {
                bind(
                        p,
                        baseline.sportId(),
                        baseline.enrollmentSource().name(),
                        baseline.activationVersion(),
                        enrolled,
                        enrolled,
                        enrolled,
                        created,
                        baseline.seasonId());
                try (var row = p.executeQuery()) {
                    assertTrue(row.next());
                    for (int i = 1; i <= 5; i++)
                        text.append(row.getMetaData().getColumnLabel(i))
                                .append('=')
                                .append(row.getString(i))
                                .append('\n');
                    for (int i = 6; i <= 12; i++)
                        text.append(row.getMetaData().getColumnLabel(i))
                                .append('=')
                                .append(row.getBoolean(i) ? "PASS" : "FAIL")
                                .append('\n');
                    Files.writeString(evidence.resolve("legacy-fixture-predicates.txt"), text);
                    assertEquals("UPCOMING", row.getString("status"));
                    assertEquals(1, row.getInt("version"));
                    assertEquals(
                            LocalDateTime.of(2026, 11, 24, 8, 0),
                            row.getObject("start_at", LocalDateTime.class));
                    assertEquals(
                            LocalDateTime.of(2026, 11, 24, 9, 0),
                            row.getObject("end_at", LocalDateTime.class));
                    for (int i = 6; i <= 12; i++)
                        assertTrue(row.getBoolean(i), row.getMetaData().getColumnLabel(i));
                }
            }
            c.setAutoCommit(false);
            try {
                String insert =
                        "INSERT INTO user_season_enrollments (season_id,sport_id,user_id,user_sport_rank_id,"
                                + "activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,"
                                + "baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
                try (var p = c.prepareStatement(insert)) {
                    bind(
                            p,
                            baseline.seasonId(),
                            baseline.sportId(),
                            baseline.userId(),
                            baseline.userSportRankId(),
                            baseline.activationVersion(),
                            baseline.initialRating(),
                            baseline.initialRankTier(),
                            baseline.baselineRankedMatches(),
                            baseline.baselineWins(),
                            baseline.baselineLosses(),
                            baseline.baselineDraws(),
                            baseline.enrollmentSource().name(),
                            enrolled,
                            created);
                    assertEquals(1, p.executeUpdate());
                }
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    c.rollback();
                } catch (SQLException rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
            c.rollback();
        }
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=? AND user_id=?",
                        baseline.seasonId(),
                        baseline.userId()));
        Files.writeString(
                evidence.resolve("legacy-jdbc-comparison.txt"),
                "Exact LEGACY_CARRY_FORWARD JDBC fixture accepted, then rolled back; zero rows remain.\n"
                        + "JPA insert follows separately with identical baseline values; no mapping or time adjustment.\n");
    }

    private long season(long sport, int number, String status) throws Exception {
        return insert(
                ds,
                "INSERT INTO rank_seasons(sport_id,season_number,name,start_at,end_at,status,created_at) VALUES (?,?, 'acceptance', '2026-11-24 08:00:00','2026-11-24 09:00:00',?,'2026-11-24 08:00:00')",
                sport,
                number,
                status);
    }

    private long fixtureRank(long user, long sport, int rating, int matches) throws Exception {
        return insert(
                ds,
                "INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws) VALUES (?,?,?,'IRON',?,?,0,0)",
                user,
                sport,
                rating,
                matches,
                matches);
    }

    private long enrollment(
            long season,
            long sport,
            long user,
            long rank,
            String source,
            int version,
            int rating,
            String tier,
            int matches,
            int wins)
            throws Exception {
        return insert(
                ds,
                "INSERT INTO user_season_enrollments(season_id,sport_id,user_id,user_sport_rank_id,activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES (?,?,?,?,?,?,?,?,?,0,0,?,?,?)",
                season,
                sport,
                user,
                rank,
                version,
                rating,
                tier,
                matches,
                wins,
                source,
                LocalDateTime.ofInstant(TIME, ZoneOffset.UTC),
                LocalDateTime.ofInstant(TIME, ZoneOffset.UTC));
    }

    private static long rankCount(DataSource source, long[] ids) throws Exception {
        return number(
                source,
                "SELECT COUNT(*) FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                ids[0],
                ids[1]);
    }

    static Object scalar(DataSource source, String sql, Object... args) throws SQLException {
        try (var c = source.getConnection();
                var p = c.prepareStatement(sql)) {
            bind(p, args);
            try (var r = p.executeQuery()) {
                assertTrue(r.next());
                return r.getObject(1);
            }
        }
    }

    static long number(DataSource source, String sql, Object... args) throws SQLException {
        return ((Number) scalar(source, sql, args)).longValue();
    }

    private static void execute(DataSource source, String sql, Object... args) throws SQLException {
        try (var c = source.getConnection();
                var p = c.prepareStatement(sql)) {
            bind(p, args);
            p.executeUpdate();
        }
    }

    private static long insert(DataSource source, String sql, Object... args) throws SQLException {
        try (var c = source.getConnection();
                var p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(p, args);
            p.executeUpdate();
            try (var keys = p.getGeneratedKeys()) {
                assertTrue(keys.next());
                return keys.getLong(1);
            }
        }
    }

    private static void bind(PreparedStatement p, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
    }

    private interface SqlAction {
        void run() throws Exception;
    }

    private static void rejects(int code, SqlAction action) {
        var failure = assertThrows(SQLException.class, action::run);
        assertEquals(code, failure.getErrorCode(), failure.getSQLState());
    }

    private static class InjectedFailure extends RuntimeException {}

    private record TransactionWitness(
            EntityManager entityManager, long connectionId, long threadId) {}

    private static class ForwardStore implements RankCreationStore {
        final RankCreationStore delegate;

        ForwardStore(RankCreationStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<Rank> findRank(long user, long sport) {
            return delegate.findRank(user, sport);
        }

        @Override
        public <T> T inSportTransaction(long sport, Function<LockedSport, T> action) {
            return delegate.inSportTransaction(sport, action);
        }
    }
}
