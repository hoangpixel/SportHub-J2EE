package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthubrank.acceptance.RankMysqlAcceptanceSupport.*;
import static com.sporthubrank.acceptance.RankMysqlPersistenceAcceptanceTest.*;
import static com.sporthubrank.acceptance.RankSeasonMysqlAcceptanceScenarios.*;

import com.sporthub.domain.ranking.SeasonEvidencePort.Status;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.EloPolicy;
import com.sporthubrank.persistence.UserSeasonEnrollmentEntity;
import jakarta.persistence.EntityManager;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

final class RankSeasonTerminalMysqlAcceptanceScenarios {
    private static final String ACK = "FINALIZE_SEASON_V1", REASON = "No ranked activity";
    private static final Instant TERMINAL_AT = END.plusSeconds(2).plusNanos(123456000);

    private record RankRow(
            long user, int rating, String tier, int matches, int wins, int losses, int draws) {}

    private record Ready(Fixture f, TestClock clock, Writers w, long season) {}

    private static void grantFinalize(Unit u, Fixture f) {
        u.tx.execute(
                status -> {
                    var found =
                            u.em.createQuery(
                                            "select p from Permission p where p.code=:code",
                                            Permission.class)
                                    .setParameter("code", "FINALIZE_RANK_SEASONS")
                                    .getResultList();
                    Permission permission;
                    if (found.isEmpty()) {
                        permission = new Permission();
                        permission.setCode("FINALIZE_RANK_SEASONS");
                        persist(u, permission);
                    } else permission = found.getFirst();
                    var role = new Role();
                    role.setName("j7h-" + UUID.randomUUID().toString().substring(0, 20));
                    persist(u, role);
                    var rp = new RolePermission();
                    rp.setId(new RolePermissionId(role.getId(), permission.getId()));
                    rp.setRole(role);
                    rp.setPermission(permission);
                    persist(u, rp);
                    var actor = u.em.find(User.class, f.actor());
                    var ur = new UserRole();
                    ur.setId(new UserRoleId(actor.getId(), role.getId()));
                    ur.setUser(actor);
                    ur.setRole(role);
                    persist(u, ur);
                    return null;
                });
    }

    private static Ready ready(Unit u, boolean rated, boolean ranks, boolean oddTie) {
        var f = fixture(u, ranks);
        grantFinalize(u, f);
        if (oddTie)
            u.tx.execute(
                    status -> {
                        for (int i = 0; i < 2; i++) {
                            var r = new UserSportRank();
                            r.setUser(user(u));
                            r.setSport(u.em.find(Sport.class, f.sport()));
                            r.setRatingPoints(-17);
                            r.setRankTier("IRON");
                            r.setRankedMatches(3);
                            r.setWins(1);
                            r.setLosses(2);
                            persist(u, r);
                        }
                        return null;
                    });
        var clock = new TestClock();
        var w = writers(u, f, clock, u.em);
        long season = activate(w, f);
        if (rated) {
            w.matches().start(f.match());
            clock.value.set(END.plusSeconds(1));
            w.matches().complete(f.match(), f.result(), f.username());
        }
        clock.value.set(TERMINAL_AT);
        assertTrue(w.seasons().close(f.sport(), season, 2, f.actor()).changed());
        return new Ready(f, clock, w, season);
    }

    private static List<RankRow> ranks(DataSource ds, long sport) throws Exception {
        try (var c = ds.getConnection();
                var p =
                        c.prepareStatement(
                                "SELECT user_id,rating_points,rank_tier,ranked_matches,wins,losses,draws FROM user_sport_ranks WHERE sport_id=? ORDER BY user_id")) {
            p.setLong(1, sport);
            try (var r = p.executeQuery()) {
                var rows = new ArrayList<RankRow>();
                while (r.next())
                    rows.add(
                            new RankRow(
                                    r.getLong(1),
                                    r.getInt(2),
                                    r.getString(3),
                                    r.getInt(4),
                                    r.getInt(5),
                                    r.getInt(6),
                                    r.getInt(7)));
                return rows;
            }
        }
    }

    private static long count(DataSource ds, String table, long season) throws Exception {

        return number(ds, "SELECT COUNT(*) FROM " + table + " WHERE season_id=?", season);
    }

    private static void unchanged(DataSource ds, Ready r, List<RankRow> before) throws Exception {
        assertEquals(
                "CLOSING", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(3L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(before, ranks(ds, r.f().sport()));
        for (var table :
                List.of(
                        "user_season_rank_results",
                        "rank_season_finalization_audits",
                        "rank_season_void_audits"))
            assertEquals(0L, count(ds, table, r.season()), table);
    }

    private static String fingerprint(Ready r, boolean finalize) {
        var e =
                r.w().seasons()
                        .terminalEvidence(r.f().sport(), r.season(), r.f().actor(), finalize);
        assertEquals(Status.VERIFIED, e.scope().status());
        assertEquals(r.f().sport(), e.scope().sportId());
        assertEquals(r.season(), e.scope().seasonId());
        assertEquals(3, e.scope().version());
        assertNotNull(e.fingerprint());
        assertTrue(e.fingerprint().matches("[0-9A-F]{64}"));
        return e.fingerprint();
    }

    static void finalizeAndRetry(Unit u, DataSource ds, Path evidence) throws Exception {
        var r = ready(u, true, true, true);
        var f = r.f();
        var before = ranks(ds, f.sport());
        String fp = fingerprint(r, true);
        assertEquals(fp, fingerprint(r, true), "Stable canonical evidence");
        var receipt = r.w().seasons().finalizeSeason(f.sport(), r.season(), 3, f.actor(), fp, ACK);
        assertTrue(receipt.changed());
        assertNotNull(receipt.auditId());
        assertTrue(receipt.auditId() > 0);
        assertEquals(
                "CLOSED", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(4L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(
                "2026-11-27 09:00:02.123456",
                scalar(
                        ds,
                        "SELECT DATE_FORMAT(closed_at,'%Y-%m-%d %H:%i:%s.%f') FROM rank_seasons WHERE id=?",
                        r.season()));
        var sorted =
                before.stream()
                        .sorted(
                                Comparator.comparingInt(RankRow::rating)
                                        .reversed()
                                        .thenComparingLong(RankRow::user))
                        .toList();
        assertEquals(4, sorted.size());
        assertEquals(
                2L,
                sorted.stream().filter(v -> v.rating() == -17).count(),
                "Negative odd tie is exercised");
        for (int i = 0; i < sorted.size(); i++) {
            var expected = sorted.get(i);
            long season = r.season(), user = expected.user();
            assertEquals(
                    expected.rating(),
                    number(
                            ds,
                            "SELECT final_rating FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                            season,
                            user));
            assertEquals(
                    expected.tier(),
                    scalar(
                            ds,
                            "SELECT final_tier FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                            season,
                            user));
            assertEquals(
                    i + 1L,
                    number(
                            ds,
                            "SELECT final_position FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                            season,
                            user));
            int reset = Math.floorDiv(expected.rating(), 2);
            assertEquals(
                    reset,
                    number(
                            ds,
                            "SELECT next_season_initial_rating FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                            season,
                            user));
            assertEquals(
                    reset,
                    number(
                            ds,
                            "SELECT rating_points FROM user_sport_ranks WHERE sport_id=? AND user_id=?",
                            f.sport(),
                            user));
            assertEquals(
                    EloPolicy.tier(reset),
                    scalar(
                            ds,
                            "SELECT rank_tier FROM user_sport_ranks WHERE sport_id=? AND user_id=?",
                            f.sport(),
                            user));
            String[] counters = {"ranked_matches", "wins", "losses", "draws"};
            int[] values = {
                expected.matches(), expected.wins(), expected.losses(), expected.draws()
            };
            for (int j = 0; j < counters.length; j++) {
                long baseline =
                        number(
                                ds,
                                "SELECT baseline_"
                                        + counters[j]
                                        + " FROM user_season_enrollments WHERE season_id=? AND user_id=?",
                                season,
                                user);
                assertEquals(
                        values[j] - baseline,
                        number(
                                ds,
                                "SELECT "
                                        + counters[j]
                                        + " FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                                season,
                                user));
                assertEquals(
                        values[j],
                        number(
                                ds,
                                "SELECT "
                                        + counters[j]
                                        + " FROM user_sport_ranks WHERE sport_id=? AND user_id=?",
                                f.sport(),
                                user));
            }
            assertEquals(
                    "2026-11-27 09:00:02.123456",
                    scalar(
                            ds,
                            "SELECT DATE_FORMAT(archived_at,'%Y-%m-%d %H:%i:%s.%f') FROM user_season_rank_results WHERE season_id=? AND user_id=?",
                            season,
                            user));
        }
        assertEquals(4L, count(ds, "user_season_rank_results", r.season()));
        assertEquals(1L, count(ds, "rank_season_finalization_audits", r.season()));
        assertEquals(0L, count(ds, "rank_season_void_audits", r.season()));
        for (var entry :
                Map.of(
                                "actor_user_id",
                                f.actor(),
                                "sport_id",
                                f.sport(),
                                "previous_version",
                                3L,
                                "new_version",
                                4L,
                                "snapshot_count",
                                4L)
                        .entrySet())
            assertEquals(
                    entry.getValue().longValue(),
                    number(
                            ds,
                            "SELECT "
                                    + entry.getKey()
                                    + " FROM rank_season_finalization_audits WHERE season_id=?",
                            r.season()));
        assertEquals(
                fp,
                scalar(
                        ds,
                        "SELECT evidence_fingerprint FROM rank_season_finalization_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                "RANK_SEASON_FINALIZATION_V1",
                scalar(
                        ds,
                        "SELECT policy_id FROM rank_season_finalization_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                "FINALIZED",
                scalar(
                        ds,
                        "SELECT outcome FROM rank_season_finalization_audits WHERE season_id=?",
                        r.season()));
        Object snapshotHash =
                scalar(
                        ds,
                        "SELECT snapshot_fingerprint FROM rank_season_finalization_audits WHERE season_id=?",
                        r.season());
        assertTrue(snapshotHash.toString().matches("[0-9A-F]{64}"));
        var after = ranks(ds, f.sport());
        r.clock().value.set(TERMINAL_AT.plusSeconds(30));
        var retry = r.w().seasons().finalizeSeason(f.sport(), r.season(), 3, f.actor(), fp, ACK);
        assertFalse(retry.changed());
        assertEquals(receipt.auditId(), retry.auditId());
        assertEquals(4, retry.version());
        assertThrows(
                ConflictException.class,
                () -> r.w().seasons().finalizeSeason(f.sport(), r.season(), 2, f.actor(), fp, ACK));
        String changed = (fp.startsWith("0") ? "1" : "0") + fp.substring(1);
        assertThrows(
                ConflictException.class,
                () ->
                        r.w().seasons()
                                .finalizeSeason(f.sport(), r.season(), 3, f.actor(), changed, ACK));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        r.w().seasons()
                                .finalizeSeason(f.sport(), r.season(), 3, f.actor(), fp, "WRONG"));
        assertEquals(after, ranks(ds, f.sport()));
        assertEquals(4L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(4L, count(ds, "user_season_rank_results", r.season()));
        assertEquals(1L, count(ds, "rank_season_finalization_audits", r.season()));
        assertEquals(
                snapshotHash,
                scalar(
                        ds,
                        "SELECT snapshot_fingerprint FROM rank_season_finalization_audits WHERE season_id=?",
                        r.season()));
        rejectsCode(
                ds,
                1644,
                "UPDATE rank_season_finalization_audits SET snapshot_count=snapshot_count WHERE season_id=?",
                r.season());
        rejectsCode(
                ds,
                1644,
                "UPDATE user_season_rank_results SET final_rating=final_rating WHERE season_id=?",
                r.season());
        Files.writeString(
                evidence.resolve("j7h-finalize-retry.txt"),
                "Real finalization, pre-reset snapshots, negative odd ties/floor, lifetime counters, immutable receipts, UTC and exact retry=PASS\nRoster=test fixture port only\n");
    }

    static void finalizeRollback(Unit u, DataSource ds, Path evidence) throws Exception {
        var r = ready(u, true, true, false);
        var f = r.f();
        var before = ranks(ds, f.sport());
        String fp = fingerprint(r, true);
        var flushes = new AtomicInteger();
        var observed = new AtomicBoolean();
        EntityManager failing =
                proxy(
                        u.em,
                        (method, args, result) -> {
                            if (method.getName().equals("flush")
                                    && flushes.incrementAndGet() == 2) {
                                assertTrue(
                                        TransactionSynchronizationManager
                                                .isActualTransactionActive());
                                assertEquals(
                                        2L,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT COUNT(*) FROM user_season_rank_results WHERE season_id=:id")
                                                                .setParameter("id", r.season())
                                                                .getSingleResult())
                                                .longValue());
                                assertEquals(
                                        "CLOSED",
                                        u.em.createNativeQuery(
                                                        "SELECT status FROM rank_seasons WHERE id=:id")
                                                .setParameter("id", r.season())
                                                .getSingleResult());
                                assertEquals(
                                        4,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT version FROM rank_seasons WHERE id=:id")
                                                                .setParameter("id", r.season())
                                                                .getSingleResult())
                                                .intValue());
                                assertEquals(
                                        1L,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT COUNT(*) FROM rank_season_finalization_audits WHERE season_id=:id")
                                                                .setParameter("id", r.season())
                                                                .getSingleResult())
                                                .longValue());
                                for (var rank : before)
                                    assertEquals(
                                            Math.floorDiv(rank.rating(), 2),
                                            ((Number)
                                                            u.em.createNativeQuery(
                                                                            "SELECT rating_points FROM user_sport_ranks WHERE sport_id=:sport AND user_id=:user")
                                                                    .setParameter(
                                                                            "sport", f.sport())
                                                                    .setParameter(
                                                                            "user", rank.user())
                                                                    .getSingleResult())
                                                    .intValue());
                                observed.set(true);
                                throw new InjectedFailure();
                            }
                            return result;
                        });
        var w = writers(u, f, r.clock(), failing);
        assertThrows(
                InjectedFailure.class,
                () -> w.seasons().finalizeSeason(f.sport(), r.season(), 3, f.actor(), fp, ACK));
        assertTrue(
                observed.get(),
                "Must witness real snapshots/reset/audit AFTER flush, BEFORE commit");
        assertEquals(2, flushes.get());
        unchanged(ds, r, before);
        assertNull(scalar(ds, "SELECT closed_at FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(fp, fingerprint(r, true), "Rollback restores canonical evidence");
        Files.writeString(
                evidence.resolve("j7h-finalize-rollback.txt"),
                "Observed real flushed snapshots + reset ranks + CLOSED/version + audit before injected failure. Independent post-rollback connections: original CLOSING/version/ranks/counters; no terminal inventory. PASS\n");
    }

    static void voidEmpty(Unit u, DataSource ds, Path evidence, boolean withRanks)
            throws Exception {
        var r = ready(u, false, withRanks, false);
        var f = r.f();
        var before = ranks(ds, f.sport());
        assertEquals(withRanks ? 2 : 0, before.size());
        String fp = fingerprint(r, false);
        assertEquals(
                withRanks ? "A" : "B",
                r.w().seasons()
                        .terminalEvidence(f.sport(), r.season(), f.actor(), false)
                        .classification()
                        .name());
        assertThrows(
                ConflictException.class,
                () -> r.w().seasons().voidSeason(f.sport(), r.season(), 2, f.actor(), fp, REASON));
        unchanged(ds, r, before);
        var receipt =
                r.w().seasons()
                        .voidSeason(f.sport(), r.season(), 3, f.actor(), fp, "  " + REASON + "  ");
        assertTrue(receipt.changed());
        assertNotNull(receipt.auditId());
        assertTrue(receipt.auditId() > 0);
        assertEquals(
                "VOIDED", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(4L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(
                REASON,
                scalar(
                        ds,
                        "SELECT reason FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                withRanks ? "A" : "B",
                scalar(
                        ds,
                        "SELECT empty_classification FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                fp,
                scalar(
                        ds,
                        "SELECT evidence_fingerprint FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                "EMPTY_SEASON_VOID_V1",
                scalar(
                        ds,
                        "SELECT policy_id FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                "CLOSING",
                scalar(
                        ds,
                        "SELECT previous_status FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                f.actor(),
                number(
                        ds,
                        "SELECT actor_user_id FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                f.sport(),
                number(
                        ds,
                        "SELECT sport_id FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                3L,
                number(
                        ds,
                        "SELECT previous_version FROM rank_season_void_audits WHERE season_id=?",
                        r.season()));
        assertEquals(
                "2026-11-27 09:00:02.123456",
                scalar(
                        ds,
                        "SELECT DATE_FORMAT(voided_at,'%Y-%m-%d %H:%i:%s.%f') FROM rank_seasons WHERE id=?",
                        r.season()));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM rank_season_void_audits a JOIN rank_seasons s ON s.id=a.season_id WHERE s.id=? AND a.voided_at=s.voided_at AND a.created_at=a.voided_at",
                        r.season()));
        r.clock().value.set(TERMINAL_AT.plusSeconds(30));
        var retry = r.w().seasons().voidSeason(f.sport(), r.season(), 3, f.actor(), fp, REASON);
        assertFalse(retry.changed());
        assertEquals(receipt.auditId(), retry.auditId());
        assertEquals(4, retry.version());
        assertThrows(
                ConflictException.class,
                () ->
                        r.w().seasons()
                                .voidSeason(
                                        f.sport(), r.season(), 3, f.actor(), fp, "Changed reason"));
        assertThrows(
                ConflictException.class,
                () -> r.w().seasons().voidSeason(f.sport(), r.season(), 2, f.actor(), fp, REASON));
        assertEquals(before, ranks(ds, f.sport()));
        assertEquals(4L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", r.season()));
        assertEquals(1L, count(ds, "rank_season_void_audits", r.season()));
        assertEquals(0L, count(ds, "user_season_rank_results", r.season()));
        assertEquals(0L, count(ds, "rank_season_finalization_audits", r.season()));
        rejectsCode(
                ds,
                1644,
                "UPDATE rank_season_void_audits SET reason=reason WHERE season_id=?",
                r.season());
        Files.writeString(
                evidence.resolve("j7h-void-" + (withRanks ? "A" : "B") + ".txt"),
                "Genuine empty activation/closing/VOID; normalized reason, immutable audit, independent persisted state and exact retry=PASS\nNo Rank mutation or final snapshots; no runtime DELETE privilege claim\n");
    }

    static void rejectRatedVoid(Unit u, DataSource ds) throws Exception {
        var r = ready(u, true, true, false);
        var before = ranks(ds, r.f().sport());
        String actualCompletionFp = fingerprint(r, true);
        assertEquals(
                1L, number(ds, "SELECT result_sequence FROM rank_seasons WHERE id=?", r.season()));
        var empty =
                r.w().seasons().terminalEvidence(r.f().sport(), r.season(), r.f().actor(), false);
        assertNotEquals(Status.VERIFIED, empty.scope().status());
        assertNull(empty.fingerprint());
        assertThrows(
                ConflictException.class,
                () ->
                        r.w().seasons()
                                .voidSeason(
                                        r.f().sport(),
                                        r.season(),
                                        3,
                                        r.f().actor(),
                                        actualCompletionFp,
                                        REASON));
        unchanged(ds, r, before);
    }

    static void rejectIncompleteCompletion(Unit u, DataSource ds, String field) throws Exception {
        var r = ready(u, true, true, false);
        var f = r.f();
        var before = ranks(ds, f.sport());
        String acceptedBeforeCorruption = fingerprint(r, true);

        u.tx.execute(
                status -> {
                    var m = u.em.find(Match.class, f.match());
                    switch (field) {
                        case "end" -> m.setActualEndAt(null);
                        case "author" -> m.setResultEnteredBy(null);
                        case "chronology" ->
                                m.setActualEndAt(m.getActualStartAt().minusNanos(1000));
                        default ->
                                throw new IllegalArgumentException("Unsupported negative fixture");
                    }
                    u.em.flush();
                    return null;
                });
        var actual = r.w().seasons().terminalEvidence(f.sport(), r.season(), f.actor(), true);
        assertNotEquals(Status.VERIFIED, actual.scope().status());
        assertNull(actual.fingerprint());
        assertThrows(
                ConflictException.class,
                () ->
                        r.w().seasons()
                                .finalizeSeason(
                                        f.sport(),
                                        r.season(),
                                        3,
                                        f.actor(),
                                        acceptedBeforeCorruption,
                                        ACK));
        var empty = r.w().seasons().terminalEvidence(f.sport(), r.season(), f.actor(), false);
        assertNotEquals(Status.VERIFIED, empty.scope().status());
        assertNull(empty.fingerprint());
        assertThrows(
                ConflictException.class,
                () ->
                        r.w().seasons()
                                .voidSeason(
                                        f.sport(),
                                        r.season(),
                                        3,
                                        f.actor(),
                                        acceptedBeforeCorruption,
                                        REASON));
        unchanged(ds, r, before);
    }

    static void rejectMissingBaseline(Unit u, DataSource ds) throws Exception {
        var r = ready(u, false, true, false);
        var f = r.f();
        var before = ranks(ds, f.sport());
        String fp = fingerprint(r, false);

        u.tx.execute(
                status -> {
                    var rows =
                            u.em.createQuery(
                                            "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                            UserSeasonEnrollmentEntity.class)
                                    .setParameter("season", r.season())
                                    .setParameter("user", f.a())
                                    .getResultList();
                    assertEquals(1, rows.size());
                    u.em.remove(rows.getFirst());
                    u.em.flush();
                    return null;
                });
        assertEquals(1L, count(ds, "user_season_enrollments", r.season()));
        assertThrows(
                ConflictException.class,
                () -> r.w().seasons().voidSeason(f.sport(), r.season(), 3, f.actor(), fp, REASON));
        assertThrows(
                ConflictException.class,
                () -> r.w().seasons().terminalEvidence(f.sport(), r.season(), f.actor(), false));
        unchanged(ds, r, before);
    }
}
