package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.tournament.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import java.sql.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

final class V12MysqlFixture {
    final BoundDataSource ds;
    final V12MysqlUnit unit;
    final long sport, season, actor, tournament, court;
    final boolean ranked;
    final TournamentStartWriter.Result start;
    final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    static String uuid() {
        return UUID.randomUUID().toString();
    }

    static void login(long actor, String username) {
        var user =
                new CustomUserDetails(
                        actor, username, username + "@example.invalid", "", true, List.of());
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    static long user(Connection c) throws Exception {
        String tag = "v12_" + uuid();
        return insert(
                c,
                "INSERT INTO users(username,email,status,credential_version) VALUES(?,?,'ACTIVE',0)",
                tag,
                tag + "@example.invalid");
    }

    V12MysqlFixture(BoundDataSource ds, V12MysqlUnit unit, boolean ranked, int teams)
            throws Exception {
        ds.target.check();
        this.ds = ds;
        this.unit = unit;
        this.ranked = ranked;
        try (var c = ds.getConnection()) {
            actor = user(c);
            sport =
                    insert(
                            c,
                            "INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),30)",
                            "V12_" + uuid());
            long role =
                    insert(
                            c,
                            "INSERT INTO roles(name) VALUES(?)",
                            "v12_" + uuid().substring(0, 20));
            for (String code :
                    List.of(
                            "MANAGE_RANK_SEASONS",
                            "MANAGE_TOURNAMENTS",
                            "REGISTER_TOURNAMENT",
                            "MANAGE_MATCHES")) {
                sql(
                        c,
                        "INSERT IGNORE INTO permissions(code,description) VALUES(?,?)",
                        code,
                        "disposable V12 fixture grant");
                sql(
                        c,
                        "INSERT INTO role_permissions(role_id,permission_id) SELECT ?,id FROM permissions WHERE code=?",
                        role,
                        code);
            }
            sql(c, "INSERT INTO user_roles(user_id,role_id) VALUES(?,?)", actor, role);
        }
        Instant now = Instant.now();
        var created =
                unit.seasons.create(
                        actor,
                        new SeasonWorkflowV2.CreateCommand(
                                uuid(),
                                sport,
                                1,
                                "V12 Season",
                                now.minusSeconds(86400).truncatedTo(ChronoUnit.MICROS),
                                now.plusSeconds(30 * 86400L).truncatedTo(ChronoUnit.MICROS)));
        season = Long.parseLong(created.seasonId());
        unit.seasons.activate(actor, sport, season, new SeasonWorkflowV2.ActionCommand(uuid(), 1));
        try (var c = ds.getConnection()) {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            tournament =
                    insert(
                            c,
                            "INSERT INTO tournaments(name,start_date,end_date,registration_start,registration_end,max_teams,entry_fee,bracket_type,auto_generate_bracket,break_duration_minutes,is_ranked,rank_eligibility_rule,status,created_by,sport_id,min_players_per_team,max_players_per_team,match_duration_minutes) VALUES(?,?,?,?,?,?,0,'SINGLE_ELIMINATION',0,5,?,'ALL_MEMBERS','UPCOMING',?,?,1,1,30)",
                            "V12_" + uuid(),
                            java.sql.Date.valueOf(today),
                            java.sql.Date.valueOf(today.plusDays(1)),
                            java.sql.Date.valueOf(today.minusDays(1)),
                            java.sql.Date.valueOf(today.plusDays(1)),
                            teams,
                            ranked,
                            actor,
                            sport);
            sql(
                    c,
                    "INSERT INTO tournament_management_state(tournament_id,version,four_team_mode,twelve_team_mode,has_final,has_third_place,tie_breaker) VALUES(?,1,'Knockout','ThreeGroups',1,1,'H2hFirst')",
                    tournament);
            sql(
                    c,
                    "INSERT INTO tournament_season_bindings(tournament_id,season_id,sport_id,created_by,bound_at,close_version) VALUES(?,?,?,?,UTC_TIMESTAMP(6),1)",
                    tournament,
                    season,
                    sport,
                    actor);
            long venue =
                    insert(
                            c,
                            "INSERT INTO venues(name,status,address,owner_id) VALUES(?,'ACTIVE','Disposable fixture',?)",
                            "V12 fixture venue " + uuid(),
                            actor);
            court =
                    insert(
                            c,
                            "INSERT INTO courts(venue_id,sport_id,name,status) VALUES(?,?,?,'AVAILABLE')",
                            venue,
                            sport,
                            "V12 fixture court");
        }
        for (int i = 0; i < teams; i++) {
            long owner, player, team;
            try (var c = ds.getConnection()) {
                owner = user(c);
                player = user(c);
                sql(
                        c,
                        "INSERT INTO user_roles(user_id,role_id) SELECT ?,role_id FROM user_roles WHERE user_id=?",
                        owner,
                        actor);
                team =
                        insert(
                                c,
                                "INSERT INTO teams(name,status,owner_user_id,sport_id) VALUES(?,'ACTIVE',?,?)",
                                "V12 Team " + uuid(),
                                owner,
                                sport);
                if (ranked) {
                    long rank =
                            insert(
                                    c,
                                    "INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws) VALUES(?,?,0,'IRON',0,0,0,0)",
                                    player,
                                    sport);
                    sql(
                            c,
                            "INSERT INTO user_season_enrollments(season_id,sport_id,user_id,user_sport_rank_id,activation_version,initial_rating,initial_rank_tier,baseline_ranked_matches,baseline_wins,baseline_losses,baseline_draws,enrollment_source,enrolled_at,created_at) VALUES(?,?,?,?,2,0,'IRON',0,0,0,0,'NEW_RANK',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",
                            season,
                            sport,
                            player,
                            rank);
                }
            }
            login(owner, username(owner));
            unit.memberships.execute(
                    new JpaTeamMembershipWriter.Command(
                            uuid(), Operation.INVITE, team, player, 0, 0, null));
            login(player, username(player));
            unit.memberships.execute(
                    new JpaTeamMembershipWriter.Command(
                            uuid(), Operation.ACCEPT, team, player, 1, 1, null));
            var pending =
                    unit.registrations.execute(
                            owner,
                            tournament,
                            new SeasonRegistrationProtocol.Command(
                                    uuid(), "SUBMIT", tournament, team, 0, List.of(player), null));
            unit.registrations.execute(
                    actor,
                    tournament,
                    new SeasonRegistrationProtocol.Command(
                            uuid(),
                            "APPROVE",
                            Long.parseLong(pending.registrationId()),
                            0,
                            pending.version(),
                            List.of(),
                            null));
        }
        unit.registrations.closeRegistration(
                actor,
                tournament,
                new SeasonRegistrationProtocol.Command(
                        uuid(), "CLOSE_REGISTRATION", tournament, 0, 1, List.of(), null));
        start = unit.starts.start(actor, tournament, new TournamentStartWriter.Command(uuid(), 1));
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                lockSport(c);
                for (var f : start.fixtures())
                    sql(
                            c,
                            "INSERT INTO tournament_match_states(match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,version,last_command_id) VALUES(?,?,?,?,?,?,?,1,NULL)",
                            Long.parseLong(f.id()),
                            tournament,
                            f.number(),
                            sport,
                            season,
                            start.commandId(),
                            start.generationFingerprint());
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
        SecurityContextHolder.clearContext();
    }

    String username(long user) throws SQLException {
        try (var c = ds.getConnection();
                var s = c.prepareStatement("SELECT username FROM users WHERE id=?")) {
            s.setLong(1, user);
            try (var r = s.executeQuery()) {
                require(r.next(), "V12_FIXTURE_USER_REQUIRED");
                return r.getString(1);
            }
        }
    }

    void login() throws SQLException {
        login(actor, username(actor));
    }

    void lockSport(Connection c) throws SQLException {
        try (var s = c.prepareStatement("SELECT id FROM sports WHERE id=? FOR UPDATE")) {
            s.setLong(1, sport);
            try (var r = s.executeQuery()) {
                require(r.next(), "V12_SPORT_LOCK_REQUIRED");
            }
        }
    }

    long first() {
        return Long.parseLong(start.fixtures().getFirst().id());
    }

    List<Long> players(long entry) throws SQLException {
        try (var c = ds.getConnection();
                var s =
                        c.prepareStatement(
                                "SELECT p.user_id FROM tournament_approved_players p JOIN tournament_official_entries e ON e.request_id=p.request_id WHERE e.tournament_team_id=? ORDER BY p.user_id")) {
            s.setLong(1, entry);
            try (var r = s.executeQuery()) {
                var result = new ArrayList<Long>();
                while (r.next()) result.add(r.getLong(1));
                return List.copyOf(result);
            }
        }
    }

    TournamentMatchResultCommand result(long match, int home, int away) throws SQLException {
        long a = number(ds, "SELECT tournament_team1_id FROM matches WHERE id=?", match),
                b = number(ds, "SELECT tournament_team2_id FROM matches WHERE id=?", match);
        return new TournamentMatchResultCommand(
                uuid(),
                number(ds, "SELECT version FROM tournament_match_states WHERE match_id=?", match),
                home,
                away,
                players(a),
                players(b));
    }

    void attest(long match) throws Exception {
        login();
        unit.fairPlay.recordForTournament(
                tournament,
                match,
                new JpaTournamentFairPlayRecorder.Command(
                        uuid(),
                        number(
                                ds,
                                "SELECT version FROM tournament_match_states WHERE match_id=?",
                                match),
                        0,
                        -1));
    }

    void startedSqlFixture(long match) throws Exception {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            try {
                lockSport(c);
                operation(c, match, true);
                operation(c, match, false);
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    void operation(Connection c, long match, boolean schedule) throws Exception {
        long v, a, b;
        String previous;
        try (var s =
                c.prepareStatement(
                        "SELECT s.version,s.last_command_id,m.tournament_team1_id,m.tournament_team2_id FROM tournament_match_states s JOIN matches m ON m.id=s.match_id WHERE m.id=? FOR UPDATE")) {
            s.setLong(1, match);
            try (var r = s.executeQuery()) {
                require(r.next(), "V12_FIXTURE_STATE_REQUIRED");
                v = r.getLong(1);
                previous = r.getString(2);
                a = r.getLong(3);
                b = r.getLong(4);
                require(a > 0 && b > 0 && a != b, "V12_RESOLVED_SIDES_REQUIRED");
            }
        }
        int fixture =
                start.fixtures().stream()
                        .filter(f -> f.id().equals(Long.toString(match)))
                        .findFirst()
                        .orElseThrow()
                        .number();
        String id = uuid(), op = schedule ? "SCHEDULE" : "START";
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS), end = at.plusSeconds(1800);
        Long assignedCourt = schedule ? court : null;
        String canonical =
                json(
                        Arrays.asList(
                                PROTOCOL,
                                op,
                                id,
                                Long.toString(actor),
                                Long.toString(tournament),
                                Long.toString(match),
                                Integer.toString(fixture),
                                Long.toString(sport),
                                Long.toString(season),
                                start.commandId(),
                                start.generationFingerprint(),
                                Long.toString(v),
                                previous,
                                null,
                                Long.toString(a),
                                Long.toString(b),
                                null,
                                null,
                                null,
                                null,
                                assignedCourt == null ? null : assignedCourt.toString(),
                                schedule ? utc(at) : null,
                                schedule ? utc(end) : null,
                                List.of(),
                                List.of()));
        String hash = digest(canonical),
                proof =
                        json(
                                List.of(
                                        "MATCH_LIFECYCLE_EVIDENCE_V2",
                                        canonical,
                                        start.generationFingerprint(),
                                        utc(at)));
        sql(
                c,
                "INSERT INTO tournament_match_commands(command_id,protocol,operation,match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,actor_user_id,expected_version,resulting_version,previous_command_id,request_fingerprint,evidence_fingerprint,team1_entry_id,team2_entry_id,court_id,scheduled_start_at,scheduled_end_at,evidence_json,occurred_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,CAST(? AS JSON),?)",
                id,
                PROTOCOL,
                op,
                match,
                tournament,
                fixture,
                sport,
                season,
                start.commandId(),
                start.generationFingerprint(),
                actor,
                v,
                v + 1,
                previous,
                hash,
                digest(proof),
                a,
                b,
                assignedCourt,
                schedule ? Timestamp.from(at) : null,
                schedule ? Timestamp.from(end) : null,
                proof,
                Timestamp.from(at));
        if (schedule)
            sql(
                    c,
                    "UPDATE matches SET status='SCHEDULED',court_id=?,scheduled_start_at=?,scheduled_end_at=? WHERE id=?",
                    court,
                    Timestamp.from(at),
                    Timestamp.from(end),
                    match);
        else {
            sql(
                    c,
                    "UPDATE matches SET status='IN_PROGRESS',actual_start_at=? WHERE id=?",
                    Timestamp.from(at),
                    match);
            sql(
                    c,
                    "UPDATE matches SET rank_season_id=?,start_version=2,policy_id=? WHERE id=?",
                    season,
                    JpaMatchSeasonCoordinator.policy(ranked),
                    match);
        }
        sql(
                c,
                "UPDATE tournament_match_states SET version=?,last_command_id=? WHERE match_id=?",
                v + 1,
                id,
                match);
        var receipt =
                new TournamentResultWorkflow.Receipt(
                        PROTOCOL,
                        id,
                        hash,
                        Long.toString(tournament),
                        Long.toString(match),
                        start.commandId(),
                        start.generationFingerprint(),
                        Long.toString(v + 1));
        sql(
                c,
                "INSERT INTO tournament_match_receipts(command_id,match_id,receipt_json,receipt_fingerprint) VALUES(?,?,CAST(? AS JSON),?)",
                id,
                match,
                json(receipt),
                digest(
                        json(
                                List.of(
                                        PROTOCOL,
                                        id,
                                        hash,
                                        Long.toString(tournament),
                                        Long.toString(match),
                                        start.commandId(),
                                        start.generationFingerprint(),
                                        Long.toString(v + 1)))));
    }

    static String utc(Instant value) {
        return new java.time.format.DateTimeFormatterBuilder()
                .appendInstant(6)
                .toFormatter()
                .format(value);
    }
}
