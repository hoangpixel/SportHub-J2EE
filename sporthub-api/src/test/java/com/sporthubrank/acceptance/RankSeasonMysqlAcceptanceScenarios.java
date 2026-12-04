package com.sporthubrank.acceptance;

import static org.junit.jupiter.api.Assertions.*;
import static com.sporthubrank.acceptance.RankMysqlAcceptanceSupport.*;
import static com.sporthubrank.acceptance.RankMysqlPersistenceAcceptanceTest.*;
import com.sporthub.domain.ranking.SeasonLifecyclePolicy.Create;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

final class RankSeasonMysqlAcceptanceScenarios {
    static final Instant START = Instant.parse("2026-11-27T08:00:00Z"),
            END = START.plusSeconds(3600);
    static final Instant ACTIVE_AT = START.plusSeconds(600).plusNanos(123456000);

    record Fixture(
            long actor,
            String username,
            long sport,
            long a,
            long b,
            long match,
            long teamA,
            long teamB) {
        MatchResultRequest result() {
            return new MatchResultRequest(11, 7, List.of(a), List.of(b));
        }
    }

    static final class TestClock extends Clock {
        final AtomicReference<Instant> value = new AtomicReference<>(ACTIVE_AT);

        @Override
        public Instant instant() {
            return value.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) throw new IllegalArgumentException();
            return this;
        }
    }

    record Writers(JpaSeasonLifecycleWriter seasons, MatchLifecycleService matches) {}

    static <T> T persist(Unit u, T entity) {
        u.em.persist(entity);
        return entity;
    }

    static User user(Unit u) {
        var row = new User();
        row.setUsername("j7g-" + UUID.randomUUID());
        row.setEmail(row.getUsername() + "@test.invalid");
        return persist(u, row);
    }

    static Fixture fixture(Unit u) {
        return fixture(u, true);
    }

    static Fixture fixture(Unit u, boolean withRanks) {
        requireConsent(System.getProperty(PROPERTY));
        return u.tx.execute(
                status -> {
                    var actor = user(u);
                    var a = user(u);
                    var b = user(u);
                    var sport = new Sport();
                    sport.setName("j7g-" + UUID.randomUUID());
                    sport.setDefaultMatchDurationMinutes(15);
                    persist(u, sport);
                    var grants =
                            u.em.createQuery(
                                            "select p from Permission p where p.code=:code",
                                            Permission.class)
                                    .setParameter("code", "MANAGE_RANK_SEASONS")
                                    .getResultList();
                    Permission permission;
                    if (grants.isEmpty()) {
                        permission = new Permission();
                        permission.setCode("MANAGE_RANK_SEASONS");
                        persist(u, permission);
                    } else permission = grants.getFirst();
                    var role = new Role();
                    role.setName("j7g-" + UUID.randomUUID().toString().substring(0, 20));
                    persist(u, role);
                    var rp = new RolePermission();
                    rp.setId(new RolePermissionId(role.getId(), permission.getId()));
                    rp.setRole(role);
                    rp.setPermission(permission);
                    persist(u, rp);
                    var ur = new UserRole();
                    ur.setId(new UserRoleId(actor.getId(), role.getId()));
                    ur.setUser(actor);
                    ur.setRole(role);
                    persist(u, ur);
                    for (var player : withRanks ? List.of(a, b) : List.<User>of()) {
                        var rank = new UserSportRank();
                        rank.setUser(player);
                        rank.setSport(sport);
                        if (player == b) {
                            rank.setRatingPoints(-17);
                            rank.setRankedMatches(3);
                            rank.setWins(1);
                            rank.setLosses(2);
                        }
                        persist(u, rank);
                    }
                    var tournament = new Tournament();
                    tournament.setName("J7G fixture");
                    tournament.setSport(sport);
                    tournament.setCreatedBy(actor);
                    tournament.setStartDate(LocalDate.of(2026, 11, 27));
                    tournament.setEndDate(tournament.getStartDate());
                    tournament.setMinPlayersPerTeam(1);
                    tournament.setMaxPlayersPerTeam(1);
                    persist(u, tournament);
                    var entries = new ArrayList<TournamentTeam>();
                    for (var player : List.of(a, b)) {
                        var team = new Team();
                        team.setName("J7G fixture team");
                        team.setOwnerUser(player);
                        team.setSport(sport);
                        persist(u, team);
                        var entry = new TournamentTeam();
                        entry.setTeam(team);
                        entry.setTournament(tournament);
                        entry.setRegistrationStatus("APPROVED");
                        persist(u, entry);
                        entries.add(entry);
                    }
                    var round = new TournamentRound();
                    round.setName("Final");
                    round.setRoundNumber(1);
                    round.setTournament(tournament);
                    persist(u, round);
                    var venue = new Venue();
                    venue.setName("J7G fixture");
                    venue.setAddress("Isolated container fixture");
                    venue.setOwner(actor);
                    persist(u, venue);
                    var court = new Court();
                    court.setName("J7G fixture");
                    court.setVenue(venue);
                    court.setSport(sport);
                    persist(u, court);
                    var match = new Match();
                    match.setTournament(tournament);
                    match.setRound(round);
                    match.setMatchNumber(1);
                    match.setTeam1TournamentTeam(entries.get(0));
                    match.setTeam2TournamentTeam(entries.get(1));
                    match.setCourt(court);
                    match.setScheduledStartAt(LocalDateTime.ofInstant(START, ZoneOffset.UTC));
                    match.setScheduledEndAt(LocalDateTime.ofInstant(END, ZoneOffset.UTC));
                    match.setStatus("SCHEDULED");
                    persist(u, match);
                    u.em.flush();
                    return new Fixture(
                            actor.getId(),
                            actor.getUsername(),
                            sport.getId(),
                            a.getId(),
                            b.getId(),
                            match.getId(),
                            entries.get(0).getId(),
                            entries.get(1).getId());
                });
    }

    static Writers writers(Unit u, Fixture f, TestClock clock, EntityManager em) {
        var repos = new JpaRepositoryFactory(em);
        var runner =
                new JpaSportTransactionRunner(
                        em,
                        u.manager,
                        repos.getRepository(SportRepository.class),
                        repos.getRepository(RankSeasonJpaRepository.class),
                        repos.getRepository(UserRepository.class),
                        repos.getRepository(UserSportRankRepository.class));
        var store =
                new JpaSeasonLifecycleStore(
                        runner,
                        em,
                        repos.getRepository(UserSeasonEnrollmentJpaRepository.class),
                        repos.getRepository(RankSeasonLifecycleAuditJpaRepository.class));
        var users = repos.getRepository(UserRepository.class);
        var elo = new EloService();
        var rankService =
                new RankService(
                        repos.getRepository(UserSportRankRepository.class),
                        users,
                        repos.getRepository(SportRepository.class),
                        em);

        Map<Long, List<Long>> roster = Map.of(f.teamA(), List.of(f.a()), f.teamB(), List.of(f.b()));
        TournamentRosterGateway fixtureRoster =
                id -> {
                    if (!roster.containsKey(id))
                        throw new ConflictException("Outside J7G fixture roster");
                    return roster.get(id);
                };
        var service =
                new MatchLifecycleService(
                        repos.getRepository(MatchRepository.class),
                        users,
                        rankService,
                        elo,
                        new MatchHistoryService(
                                repos.getRepository(MatchParticipantRepository.class), users),
                        fixtureRoster,
                        em,
                        new StaticListableBeanFactory().getBeanProvider(MatchSchedulePolicy.class));
        var coordinator = new JpaMatchSeasonCoordinator(runner, em, clock);
        service.configureSeasonCoordinator(coordinator);
        return new Writers(JpaSeasonLifecycleWriter.manual(store, em, clock, coordinator), service);
    }

    static long activate(Writers w, Fixture f) {
        long season =
                w.seasons()
                        .create(new Create(f.sport(), 1, "J7G", START, END), f.actor())
                        .seasonId();
        assertTrue(w.seasons().activate(f.sport(), season, 1, f.actor()).changed());
        return season;
    }

    static void lifecycle(Unit u, DataSource ds, Path evidence) throws Exception {
        var f = fixture(u);
        var clock = new TestClock();
        var w = writers(u, f, clock, u.em);
        var create = w.seasons().create(new Create(f.sport(), 1, "J7G", START, END), f.actor());
        long season = create.seasonId();
        assertTrue(season > 0);
        assertEquals("UPCOMING", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", season));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=? AND new_status='UPCOMING'",
                        season));
        assertFalse(
                w.seasons()
                        .create(new Create(f.sport(), 1, " J7G ", START, END), f.actor())
                        .changed());
        assertThrows(
                ConflictException.class,
                () ->
                        w.seasons()
                                .create(
                                        new Create(f.sport(), 1, "Different", START, END),
                                        f.actor()));
        assertThrows(ConflictException.class, () -> w.matches().start(f.match()));
        assertNull(scalar(ds, "SELECT rank_season_id FROM matches WHERE id=?", f.match()));
        assertTrue(w.seasons().activate(f.sport(), season, 1, f.actor()).changed());
        assertFalse(w.seasons().activate(f.sport(), season, 1, f.actor()).changed());
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=? AND enrollment_source='FRESH_START' AND initial_rating=0 AND baseline_ranked_matches=0",
                        season));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=? AND enrollment_source='LEGACY_CARRY_FORWARD' AND initial_rating=-17 AND baseline_ranked_matches=3 AND baseline_wins=1 AND baseline_losses=2",
                        season));
        assertEquals(
                ACTIVE_AT,
                u.tx.execute(
                        s -> u.em.find(RankSeasonEntity.class, season).getEnrollmentActivatedAt()));
        assertEquals(
                "2026-11-27 08:10:00.123456",
                scalar(
                        ds,
                        "SELECT CAST(enrollment_activated_at AS CHAR) FROM rank_seasons WHERE id=?",
                        season));
        assertEquals(
                ACTIVE_AT,
                u.tx.execute(
                        s ->
                                u.em.createQuery(
                                                "select e from UserSeasonEnrollmentEntity e where e.seasonId=:season and e.userId=:user",
                                                UserSeasonEnrollmentEntity.class)
                                        .setParameter("season", season)
                                        .setParameter("user", f.a())
                                        .getSingleResult()
                                        .getEnrolledAt()));
        var started = w.matches().start(f.match());
        assertEquals(LocalDateTime.ofInstant(ACTIVE_AT, ZoneOffset.UTC), started.actualStartAt());
        assertEquals(
                season, number(ds, "SELECT rank_season_id FROM matches WHERE id=?", f.match()));
        assertEquals(2L, number(ds, "SELECT start_version FROM matches WHERE id=?", f.match()));
        assertEquals(
                JpaMatchSeasonCoordinator.POLICY,
                scalar(ds, "SELECT policy_id FROM matches WHERE id=?", f.match()));
        rejectsCode(
                ds,
                1452,
                "UPDATE matches SET rank_season_id=9223372036854775807 WHERE id=?",
                f.match());
        rejectsCode(
                ds,
                1644,
                "UPDATE rank_season_lifecycle_audits SET new_version=new_version WHERE season_id=?",
                season);
        rejectsCode(
                ds,
                1062,
                "INSERT INTO rank_season_lifecycle_audits(season_id,sport_id,previous_status,new_status,previous_version,new_version,source,actor_user_id,occurred_at) VALUES(?,?,NULL,'UPCOMING',0,1,'MANUAL',?,?)",
                season,
                f.sport(),
                f.actor(),
                Timestamp.from(ACTIVE_AT));
        clock.value.set(END.plusSeconds(1));
        assertThrows(
                ConflictException.class, () -> w.seasons().close(f.sport(), season, 2, f.actor()));
        assertEquals("ACTIVE", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", season));
        var completed = w.matches().complete(f.match(), f.result(), f.username());
        assertEquals(
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), completed.actualEndAt());
        assertEquals(started.actualStartAt(), completed.actualStartAt());
        assertEquals(
                "2026-11-27 08:10:00.123456",
                scalar(
                        ds,
                        "SELECT CAST(actual_start_at AS CHAR) FROM matches WHERE id=?",
                        f.match()));
        assertEquals(
                "2026-11-27 09:00:01.000000",
                scalar(
                        ds,
                        "SELECT DATE_FORMAT(result_recorded_at,'%Y-%m-%d %H:%i:%s.%f') FROM matches WHERE id=?",
                        f.match()));

        u.tx.execute(
                status -> {
                    var reloaded = u.em.find(Match.class, f.match());
                    assertEquals(
                            started.actualStartAt(),
                            reloaded.getActualStartAt(),
                            "Fresh JPA Match start round-trip");
                    assertEquals(
                            completed.actualEndAt(),
                            reloaded.getActualEndAt(),
                            "Fresh JPA Match end round-trip");
                    assertEquals(completed.resultEnteredAt(), reloaded.getResultEnteredAt());
                    assertEquals(completed.ratingProcessedAt(), reloaded.getRatingProcessedAt());
                    return null;
                });
        assertCompleted(ds, f, season);
        assertThrows(
                ConflictException.class,
                () -> w.matches().complete(f.match(), f.result(), f.username()));
        assertCompleted(ds, f, season);
        assertTrue(w.seasons().close(f.sport(), season, 2, f.actor()).changed());
        assertEquals("CLOSING", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", season));
        assertEquals(3L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", season));
        assertEquals(
                3L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=?",
                        season));
        assertCompleted(ds, f, season);
        Files.writeString(
                evidence.resolve("j7g-lifecycle.txt"),
                "V1-V9; genuine Create/Activate/START/COMPLETE/Close=PASS\nUTC microseconds=PASS\nIN_PROGRESS close blocked; duplicate create/activation/completion checked\nRoster=explicit two-team fixture port; production roster dependency NOT VERIFIED\n");
    }

    static void activationRollback(Unit u, DataSource ds, Path evidence) throws Exception {
        var f = fixture(u);
        var clock = new TestClock();
        var initial = writers(u, f, clock, u.em);
        long season =
                initial.seasons()
                        .create(new Create(f.sport(), 1, "J7G", START, END), f.actor())
                        .seasonId();
        var armed = new AtomicBoolean();
        var observed = new AtomicBoolean();
        var explicitFlushes = new AtomicInteger();
        EntityManager failing =
                proxy(
                        u.em,
                        (method, args, result) -> {
                            if (armed.get()
                                    && method.getName().equals("flush")
                                    && explicitFlushes.incrementAndGet() == 3) {
                                assertTrue(
                                        TransactionSynchronizationManager
                                                .isActualTransactionActive());
                                assertEquals(
                                        "ACTIVE",
                                        u.em.createNativeQuery(
                                                        "SELECT status FROM rank_seasons WHERE id=:id")
                                                .setParameter("id", season)
                                                .getSingleResult());
                                assertEquals(
                                        2L,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT version FROM rank_seasons WHERE id=:id")
                                                                .setParameter("id", season)
                                                                .getSingleResult())
                                                .longValue());
                                assertEquals(
                                        2L,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=:id")
                                                                .setParameter("id", season)
                                                                .getSingleResult())
                                                .longValue());
                                assertEquals(
                                        2L,
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=:id")
                                                                .setParameter("id", season)
                                                                .getSingleResult())
                                                .longValue());
                                observed.set(true);
                                throw new InjectedFailure();
                            }
                            return result;
                        });
        var w = writers(u, f, clock, failing);
        armed.set(true);
        assertThrows(
                InjectedFailure.class, () -> w.seasons().activate(f.sport(), season, 1, f.actor()));
        assertTrue(observed.get(), "Failure must happen after all three real flushes");
        assertEquals(3, explicitFlushes.get());

        assertEquals("UPCOMING", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", season));
        assertEquals(1L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", season));
        assertNull(
                scalar(ds, "SELECT enrollment_activated_at FROM rank_seasons WHERE id=?", season));
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=?",
                        season));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT COUNT(*) FROM rank_season_lifecycle_audits WHERE season_id=?",
                        season));
        assertEquals(0L, number(ds, "SELECT result_sequence FROM rank_seasons WHERE id=?", season));
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.a(),
                        f.sport()));
        assertEquals(
                -17L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.b(),
                        f.sport()));
        Files.writeString(
                evidence.resolve("j7g-activation-rollback.txt"),
                "Flushed baselines + ACTIVE proof + activation audit observed before injected failure. "
                        + "Independent connections confirm complete rollback to UPCOMING. PASS\n");
    }

    static void activationRankRace(Unit u, DataSource ds, Path evidence) throws Exception {
        var f = fixture(u);
        var clock = new TestClock();
        long newcomer =
                u.tx.execute(
                        status -> {
                            var player = user(u);
                            u.em.flush();
                            return player.getId();
                        });
        var witnesses = new ConcurrentLinkedQueue<String>();
        EntityManager activationEm = observeSportLock(u, "activation", witnesses);
        EntityManager rankEm = observeSportLock(u, "rank", witnesses);
        var w = writers(u, f, clock, activationEm);
        var repos = new JpaRepositoryFactory(rankEm);
        var rankStore =
                new JpaRankCreationStore(
                        rankEm,
                        u.manager,
                        repos.getRepository(SportRepository.class),
                        repos.getRepository(UserRepository.class),
                        repos.getRepository(UserSportRankRepository.class),
                        repos.getRepository(RankSeasonJpaRepository.class),
                        repos.getRepository(UserSeasonEnrollmentJpaRepository.class));
        var rankCore =
                new com.sporthub.domain.ranking.RankCreationCore(
                        rankStore, Clock.fixed(ACTIVE_AT.plusSeconds(1), ZoneOffset.UTC));
        long season =
                w.seasons()
                        .create(new Create(f.sport(), 1, "J7G", START, END), f.actor())
                        .seasonId();
        witnesses.clear();
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        try {
            Future<Boolean> activation =
                    pool.submit(
                            () -> {
                                gate.await();
                                return w.seasons()
                                        .activate(f.sport(), season, 1, f.actor())
                                        .changed();
                            });
            Future<Boolean> creation =
                    pool.submit(
                            () -> {
                                gate.await();
                                try {
                                    return rankCore.create(newcomer, f.sport()).createdByRequest();
                                } catch (ConflictException upcoming) {
                                    return false;
                                }
                            });
            gate.countDown();
            assertTrue(activation.get(30, TimeUnit.SECONDS));
            boolean created = creation.get(30, TimeUnit.SECONDS);
            assertEquals(
                    "ACTIVE", scalar(ds, "SELECT status FROM rank_seasons WHERE id=?", season));
            assertEquals(2L, number(ds, "SELECT version FROM rank_seasons WHERE id=?", season));
            assertEquals(
                    2L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=? AND enrollment_source IN ('FRESH_START','LEGACY_CARRY_FORWARD')",
                            season));
            assertEquals(
                    created ? 1L : 0L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                            newcomer,
                            f.sport()));
            assertEquals(
                    created ? 1L : 0L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=? AND user_id=? AND enrollment_source='NEW_RANK' AND activation_version=2",
                            season,
                            newcomer));
            assertEquals(
                    created ? 3L : 2L,
                    number(
                            ds,
                            "SELECT COUNT(*) FROM user_season_enrollments WHERE season_id=?",
                            season));
            assertEquals(2, witnesses.size(), "Both writers must acquire the Sport lock");
            var rows = new ArrayList<>(witnesses);
            String[] a =
                    rows.stream()
                            .filter(s -> s.startsWith("activation:"))
                            .findFirst()
                            .orElseThrow()
                            .split(":");
            String[] b =
                    rows.stream()
                            .filter(s -> s.startsWith("rank:"))
                            .findFirst()
                            .orElseThrow()
                            .split(":");
            assertNotEquals(a[1], b[1], "Independent threads");
            assertNotEquals(a[2], b[2], "Independent SQL connections");
            assertNotEquals(a[3], b[3], "Independent transaction EntityManagers");
            Files.writeString(
                    evidence.resolve("j7g-activation-rank-race.txt"),
                    String.join("\n", rows)
                            + "\nActivation=ACTIVE; new Rank="
                            + created
                            + "; matching NEW_RANK enrollment="
                            + created
                            + ". PASS\n");
        } finally {
            pool.shutdownNow();
        }
    }

    private static EntityManager observeSportLock(
            Unit u, String label, ConcurrentLinkedQueue<String> witnesses) {
        return proxy(
                u.em,
                (method, args, result) -> {
                    if (method.getName().equals("refresh")
                            && args != null
                            && args.length > 0
                            && args[0] instanceof Sport
                            && TransactionSynchronizationManager.isActualTransactionActive()) {
                        var holder =
                                (org.springframework.orm.jpa.EntityManagerHolder)
                                        TransactionSynchronizationManager.getResource(u.emf);
                        assertNotNull(holder, "Transaction EntityManager missing");
                        long connection =
                                ((Number)
                                                u.em.createNativeQuery("SELECT CONNECTION_ID()")
                                                        .getSingleResult())
                                        .longValue();
                        witnesses.add(
                                label
                                        + ":"
                                        + Thread.currentThread().threadId()
                                        + ":"
                                        + connection
                                        + ":"
                                        + System.identityHashCode(holder.getEntityManager()));
                    }
                    return result;
                });
    }

    static void assertCompleted(DataSource ds, Fixture f, long season) throws Exception {
        assertEquals("COMPLETED", scalar(ds, "SELECT status FROM matches WHERE id=?", f.match()));
        assertEquals(1L, number(ds, "SELECT result_sequence FROM matches WHERE id=?", f.match()));
        assertEquals(1L, number(ds, "SELECT result_sequence FROM rank_seasons WHERE id=?", season));
        assertEquals(
                2L,
                number(ds, "SELECT COUNT(*) FROM match_participants WHERE match_id=?", f.match()));
        assertEquals(
                15L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.a(),
                        f.sport()));
        assertEquals(
                -32L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.b(),
                        f.sport()));
        assertEquals(
                1L,
                number(
                        ds,
                        "SELECT ranked_matches FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.a(),
                        f.sport()));
        assertEquals(
                4L,
                number(
                        ds,
                        "SELECT ranked_matches FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.b(),
                        f.sport()));
    }

    static void rollback(Unit u, DataSource ds, Path evidence) throws Exception {
        var f = fixture(u);
        var clock = new TestClock();
        var observed = new AtomicBoolean();
        EntityManager failing =
                proxy(
                        u.em,
                        (method, args, result) -> {
                            if (method.getName().equals("createNativeQuery")
                                    && args[0] instanceof String sql
                                    && sql.startsWith("UPDATE matches SET result_sequence")) {
                                Query actual = (Query) result;
                                return Proxy.newProxyInstance(
                                        Query.class.getClassLoader(),
                                        new Class<?>[] {Query.class},
                                        (p, m, a) -> {
                                            if (m.getName().equals("setParameter")) {
                                                invoke(actual, m, a);
                                                return p;
                                            }
                                            if (m.getName().equals("executeUpdate")) {
                                                assertTrue(
                                                        TransactionSynchronizationManager
                                                                .isActualTransactionActive());
                                                assertEquals(
                                                        2L,
                                                        ((Number)
                                                                        u.em.createNativeQuery(
                                                                                        "SELECT COUNT(*) FROM match_participants WHERE match_id=:id")
                                                                                .setParameter(
                                                                                        "id",
                                                                                        f.match())
                                                                                .getSingleResult())
                                                                .longValue());
                                                assertEquals(
                                                        "COMPLETED",
                                                        u.em.createNativeQuery(
                                                                        "SELECT status FROM matches WHERE id=:id")
                                                                .setParameter("id", f.match())
                                                                .getSingleResult());
                                                assertEquals(
                                                        15,
                                                        ((Number)
                                                                        u.em.createNativeQuery(
                                                                                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=:id AND sport_id=:sport")
                                                                                .setParameter(
                                                                                        "id", f.a())
                                                                                .setParameter(
                                                                                        "sport",
                                                                                        f.sport())
                                                                                .getSingleResult())
                                                                .intValue());
                                                observed.set(true);
                                                throw new InjectedFailure();
                                            }
                                            return invoke(actual, m, a);
                                        });
                            }
                            return result;
                        });
        var w = writers(u, f, clock, failing);
        long season = activate(w, f);
        w.matches().start(f.match());
        assertThrows(
                InjectedFailure.class,
                () -> w.matches().complete(f.match(), f.result(), f.username()));
        assertTrue(observed.get());

        assertEquals("IN_PROGRESS", scalar(ds, "SELECT status FROM matches WHERE id=?", f.match()));
        assertEquals(
                "2026-11-27 08:10:00.123456",
                scalar(
                        ds,
                        "SELECT CAST(actual_start_at AS CHAR) FROM matches WHERE id=?",
                        f.match()));
        assertNull(scalar(ds, "SELECT actual_end_at FROM matches WHERE id=?", f.match()));
        assertEquals(0L, number(ds, "SELECT team1_score FROM matches WHERE id=?", f.match()));
        assertEquals(0L, number(ds, "SELECT team2_score FROM matches WHERE id=?", f.match()));
        assertNull(
                scalar(ds, "SELECT winner_tournament_team_id FROM matches WHERE id=?", f.match()));
        assertNull(scalar(ds, "SELECT result_recorded_by FROM matches WHERE id=?", f.match()));
        assertNull(scalar(ds, "SELECT result_sequence FROM matches WHERE id=?", f.match()));
        assertNull(scalar(ds, "SELECT result_recorded_at FROM matches WHERE id=?", f.match()));
        assertNull(scalar(ds, "SELECT rating_processed_at FROM matches WHERE id=?", f.match()));
        assertEquals(
                0L,
                number(ds, "SELECT COUNT(*) FROM match_participants WHERE match_id=?", f.match()));
        assertEquals(0L, number(ds, "SELECT result_sequence FROM rank_seasons WHERE id=?", season));
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.a(),
                        f.sport()));
        assertEquals(
                -17L,
                number(
                        ds,
                        "SELECT rating_points FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.b(),
                        f.sport()));
        assertEquals(
                0L,
                number(
                        ds,
                        "SELECT ranked_matches FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.a(),
                        f.sport()));
        assertEquals(
                3L,
                number(
                        ds,
                        "SELECT ranked_matches FROM user_sport_ranks WHERE user_id=? AND sport_id=?",
                        f.b(),
                        f.sport()));
        Files.writeString(
                evidence.resolve("j7g-rollback.txt"),
                "Real flushed Match/Rank/history observed before provenance failure; independent post-rollback connections verify original state; no success returned. PASS\n");
    }

    static void concurrentCompletion(Unit u, DataSource ds, Path evidence) throws Exception {
        var f = fixture(u);
        var clock = new TestClock();
        var witnesses = new ConcurrentLinkedQueue<String>();
        var observing =
                proxy(
                        u.em,
                        (method, args, result) -> {
                            if (method.getName().equals("refresh")
                                    && args[0] instanceof Sport
                                    && TransactionSynchronizationManager
                                            .isActualTransactionActive()) {
                                var holder =
                                        (org.springframework.orm.jpa.EntityManagerHolder)
                                                TransactionSynchronizationManager.getResource(
                                                        u.emf);
                                long connection =
                                        ((Number)
                                                        u.em.createNativeQuery(
                                                                        "SELECT CONNECTION_ID()")
                                                                .getSingleResult())
                                                .longValue();
                                witnesses.add(
                                        Thread.currentThread().threadId()
                                                + ":"
                                                + connection
                                                + ":"
                                                + System.identityHashCode(
                                                        holder.getEntityManager()));
                            }
                            return result;
                        });
        var a = writers(u, f, clock, observing);
        var b = writers(u, f, clock, observing);
        long season = activate(a, f);
        a.matches().start(f.match());
        witnesses.clear();
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CountDownLatch(1);
        try {
            var tasks = new ArrayList<Future<Boolean>>();
            for (var writer : List.of(a, b))
                tasks.add(
                        pool.submit(
                                () -> {
                                    gate.await();
                                    try {
                                        writer.matches()
                                                .complete(f.match(), f.result(), f.username());
                                        return true;
                                    } catch (ConflictException duplicate) {
                                        return false;
                                    }
                                }));
            gate.countDown();
            boolean first = tasks.get(0).get(30, TimeUnit.SECONDS),
                    second = tasks.get(1).get(30, TimeUnit.SECONDS);
            assertNotEquals(first, second);
            assertCompleted(ds, f, season);
            assertEquals(2, witnesses.size());
            var rows = new ArrayList<>(witnesses);
            var x = rows.get(0).split(":");
            var y = rows.get(1).split(":");
            assertNotEquals(x[0], y[0]);
            assertNotEquals(x[1], y[1]);
            assertNotEquals(x[2], y[2]);
            Files.writeString(
                    evidence.resolve("j7g-concurrency.txt"),
                    "thread:connection:EntityManager\n"
                            + String.join("\n", rows)
                            + "\nOne committed completion, one conflict; persisted sequence/history/ratings exactly once. PASS\n");
        } finally {
            pool.shutdownNow();
        }
    }

    interface Intercept {
        Object after(Method method, Object[] args, Object result) throws Throwable;
    }

    static EntityManager proxy(EntityManager target, Intercept hook) {
        return (EntityManager)
                Proxy.newProxyInstance(
                        EntityManager.class.getClassLoader(),
                        new Class<?>[] {EntityManager.class},
                        (p, m, args) -> hook.after(m, args, invoke(target, m, args)));
    }

    static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    static void rejectsCode(DataSource ds, int code, String sql, Object... args) {
        var failure =
                assertThrows(
                        SQLException.class,
                        () -> {
                            try (var c = ds.getConnection();
                                    var p = c.prepareStatement(sql)) {
                                for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
                                p.executeUpdate();
                            }
                        });
        assertEquals(code, failure.getErrorCode(), failure.getSQLState());
    }

    static final class InjectedFailure extends RuntimeException {}
}
