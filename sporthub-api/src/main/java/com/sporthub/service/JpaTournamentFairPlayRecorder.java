package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.entity.Match;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.digest;

public final class JpaTournamentFairPlayRecorder {
    public static final String PROTOCOL = "FAIR_PLAY_ATTEST_V1", POLICY = "MANAGER_FINAL_TOTALS_V1";

    public record Command(String commandId, long expectedMatchVersion, Integer home, Integer away) {
        public Command {
            UUID id;
            try {
                id = UUID.fromString(commandId);
            } catch (Exception bad) {
                throw new IllegalArgumentException("UUID_V4_REQUIRED");
            }
            if (!id.toString().equals(commandId)
                    || id.version() != 4
                    || id.variant() != 2
                    || expectedMatchVersion <= 0
                    || expectedMatchVersion == Long.MAX_VALUE
                    || home == null
                    || away == null
                    || home > 0
                    || away > 0)
                throw new IllegalArgumentException("EXPLICIT_FINAL_TOTALS_REQUIRED");
        }
    }

    public record Receipt(
            String protocol,
            String commandId,
            String matchId,
            String tournamentId,
            String fingerprint,
            String auditFingerprint,
            String finalizedAt,
            String version) {}

    private final EntityManager em;
    private final MatchLifecycleService lifecycle;
    private final JpaTransactionManager manager;
    private final JpaTournamentResultStore ledger;
    private final ObjectMapper json = new ObjectMapper();

    public JpaTournamentFairPlayRecorder(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            JpaTournamentResultStore.InstalledSchema schema) {
        this(em, lifecycle, rosters, schema, false);
    }

    JpaTournamentFairPlayRecorder(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            JpaTournamentResultStore.InstalledSchema schema,
            boolean snapshot) {
        this.em = Objects.requireNonNull(em);
        this.lifecycle = Objects.requireNonNull(lifecycle);
        ledger = new JpaTournamentResultStore(em, lifecycle, rosters, schema, null, snapshot);
        manager = (JpaTransactionManager) lifecycle.seasonTransactionManager();
    }

    public Receipt record(long match, Command input) {
        return recordScoped(null, match, input);
    }

    public Receipt recordForTournament(long tournament, long match, Command input) {
        if (tournament <= 0) throw new IllegalArgumentException("TOURNAMENT_REQUIRED");
        return recordScoped(tournament, match, input);
    }

    private Receipt recordScoped(Long tournament, long match, Command input) {
        if (match <= 0 || input == null)
            throw new IllegalArgumentException("MATCH_COMMAND_REQUIRED");
        ledger.requireSchema();
        String principal = principal();
        long actor =
                ledger.one(
                                "SELECT id FROM users WHERE username=:name AND BINARY status='ACTIVE'",
                                "name",
                                principal)
                        .n("id");
        return lifecycle.attestationCommand(
                match,
                principal,
                new MatchLifecycleService.AttestationHooks<>() {
                    public Optional<Receipt> reconcile(Runnable authenticate) {

                        var existing =
                                ledger.rows(
                                        "SELECT command_id FROM tournament_fair_play_reports WHERE command_id=:c",
                                        "c",
                                        input.commandId());
                        if (existing.isEmpty()) return Optional.empty();
                        authenticate.run();
                        return participant(
                                () -> {
                                    long permission = authenticateCurrent(principal, actor);
                                    var report = report(input.commandId(), false);
                                    need(
                                            report.n("attesting_permission_id") == permission,
                                            "ATTESTING_PERMISSION_MISMATCH");
                                    checkPayload(report, match, actor, input);
                                    var context =
                                            context(match, false, input.expectedMatchVersion());
                                    if (tournament != null)
                                        need(
                                                context.state().n("tournament_id") == tournament,
                                                "TOURNAMENT_PATH_MISMATCH");
                                    verifyReport(report, context, input, actor);
                                    return Optional.of(receipt(report));
                                });
                    }

                    public Receipt write(Match locked, Instant occurred) {
                        return participant(
                                () -> {
                                    ledger.requireSchema();
                                    long permission = authenticateCurrent(principal, actor);
                                    need(locked.getId() == match, "LOCKED_MATCH_MISMATCH");
                                    var context =
                                            context(match, true, input.expectedMatchVersion());
                                    if (tournament != null)
                                        need(
                                                context.state().n("tournament_id") == tournament,
                                                "TOURNAMENT_PATH_MISMATCH");
                                    need(
                                            ledger.rows(
                                                            "SELECT command_id FROM tournament_fair_play_reports WHERE match_id=:m FOR UPDATE",
                                                            "m",
                                                            match)
                                                    .isEmpty(),
                                            "FINAL_REPORT_ALREADY_EXISTS");
                                    var s = context.state();
                                    var p = context.proof();
                                    ledger.update(
                                            "INSERT INTO tournament_fair_play_reports(command_id,match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,expected_match_version,team1_entry_id,team2_entry_id,home_fair_play,away_fair_play,actor_user_id,attesting_permission_id,policy_version,finalized_at,request_fingerprint,audit_fingerprint) VALUES(:c,:m,:t,:f,:sport,:season,:start,:generation,:version,:a,:b,:home,:away,:actor,:permission,:policy,UTC_TIMESTAMP(6),REPEAT('0',64),REPEAT('0',64))",
                                            "c",
                                            input.commandId(),
                                            "m",
                                            match,
                                            "t",
                                            s.n("tournament_id"),
                                            "f",
                                            s.n("fixture_number"),
                                            "sport",
                                            s.n("sport_id"),
                                            "season",
                                            s.n("season_id"),
                                            "start",
                                            p.receipt().commandId(),
                                            "generation",
                                            p.receipt().generationFingerprint(),
                                            "version",
                                            input.expectedMatchVersion(),
                                            "a",
                                            context.match().n("tournament_team1_id"),
                                            "b",
                                            context.match().n("tournament_team2_id"),
                                            "home",
                                            input.home(),
                                            "away",
                                            input.away(),
                                            "actor",
                                            actor,
                                            "permission",
                                            permission,
                                            "policy",
                                            POLICY);
                                    em.flush();
                                    var report = report(input.commandId(), true);
                                    checkPayload(report, match, actor, input);
                                    verifyReport(report, context, input, actor);
                                    need(
                                            report.n("attesting_permission_id") == permission,
                                            "ATTESTING_PERMISSION_MISMATCH");
                                    Receipt response = response(report);
                                    String encoded = encode(response);
                                    ledger.update(
                                            "INSERT INTO tournament_fair_play_receipts(command_id,match_id,receipt_json,receipt_fingerprint) VALUES(:c,:m,CAST(:receipt AS JSON),:hash)",
                                            "c",
                                            input.commandId(),
                                            "m",
                                            match,
                                            "receipt",
                                            encoded,
                                            "hash",
                                            receiptHash(response));
                                    em.flush();
                                    var again = report(input.commandId(), true);
                                    verifyReport(again, context, input, actor);
                                    need(
                                            again.s("request_fingerprint")
                                                            .equals(report.s("request_fingerprint"))
                                                    && again.s("audit_fingerprint")
                                                            .equals(report.s("audit_fingerprint"))
                                                    && again.s("finalized_utc")
                                                            .equals(report.s("finalized_utc")),
                                            "REPORT_CHANGED_DURING_READBACK");
                                    Receipt persisted = receipt(again);
                                    authenticateCurrent(principal, actor);
                                    return persisted;
                                });
                    }
                });
    }

    JpaTournamentResultStore.FairPlay verifiedFact(
            long tournament, long match, String commandId, long expectedVersion, boolean fresh) {
        return participant(() -> verifyFact(tournament, match, commandId, expectedVersion, fresh));
    }

    JpaTournamentResultStore.FairPlay verifiedFactSnapshot(
            long tournament, long match, String commandId, long expectedVersion) {
        CompetitionReadSnapshot.require(em, manager);
        ledger.requireSchema();
        return verifyFact(tournament, match, commandId, expectedVersion, false);
    }

    private JpaTournamentResultStore.FairPlay verifyFact(
            long tournament, long match, String commandId, long expectedVersion, boolean fresh) {
        return verifyFact(tournament, match, commandId, expectedVersion, fresh, null);
    }

    // The frame has checked storage, the original start and this match's command chain.
    JpaTournamentResultStore.FairPlay verifiedFrameFact(
            long tournament, long match, String commandId, long expectedVersion,
            JpaTournamentResultStore.VerifiedFrameMatch evidence) {
        return verifyFact(tournament, match, commandId, expectedVersion, false,
                Objects.requireNonNull(evidence));
    }

    private JpaTournamentResultStore.FairPlay verifyFact(
            long tournament, long match, String commandId, long expectedVersion, boolean fresh,
            JpaTournamentResultStore.VerifiedFrameMatch evidence) {
        var r = report(commandId, false);
        need(
                r.n("tournament_id") == tournament
                        && r.n("match_id") == match
                        && r.n("expected_match_version") == expectedVersion,
                "FAIR_PLAY_SOURCE_SCOPE_MISMATCH");
        var input =
                new Command(
                        r.s("command_id"),
                        r.n("expected_match_version"),
                        Math.toIntExact(r.n("home_fair_play")),
                        Math.toIntExact(r.n("away_fair_play")));
        var context = evidence == null
                ? context(match, fresh, expectedVersion)
                : verifyContext(match, false, expectedVersion, evidence.proof, evidence.state,
                        evidence.physical, evidence.lastCommand);
        verifyReport(r, context, input, r.n("actor_user_id"));
        need(
                r.n("actor_user_id") > 0 && r.n("attesting_permission_id") > 0,
                "ORIGINAL_ATTESTER_REQUIRED");
        var permission =
                ledger.one(
                        "SELECT code FROM permissions WHERE id=:id",
                        "id",
                        r.n("attesting_permission_id"));
        need(
                permission.s("code").equals("MANAGE_MATCHES"),
                "ORIGINAL_ATTESTING_PERMISSION_MISMATCH");
        var starts =
                ledger.rows(
                        "SELECT * FROM tournament_match_commands WHERE match_id=:m AND resulting_version=:version AND operation='START'",
                        "m",
                        match,
                        "version",
                        expectedVersion);
        need(starts.size() == 1, "ORIGINAL_ATTESTATION_START_REQUIRED");
        var started = starts.getFirst();
        ledger.receipt(started);
        need(
                started.n("tournament_id") == tournament
                        && started.n("team1_entry_id") == r.n("team1_entry_id")
                        && started.n("team2_entry_id") == r.n("team2_entry_id")
                        && started.s("start_command_id").equals(r.s("start_command_id"))
                        && started.s("generation_fingerprint")
                                .equals(r.s("generation_fingerprint")),
                "ATTESTATION_START_IDENTITY_MISMATCH");
        var receipt = receipt(r);
        var proof =
                List.of(
                        "FAIR_PLAY_SOURCE_V1",
                        r.s("command_id"),
                        Long.toString(tournament),
                        Long.toString(match),
                        Long.toString(r.n("fixture_number")),
                        Long.toString(r.n("sport_id")),
                        Long.toString(r.n("season_id")),
                        r.s("start_command_id"),
                        r.s("generation_fingerprint"),
                        Long.toString(expectedVersion),
                        Long.toString(r.n("team1_entry_id")),
                        Long.toString(r.n("team2_entry_id")),
                        r.s("policy_version"),
                        Integer.toString(input.home()),
                        Integer.toString(input.away()),
                        Long.toString(r.n("actor_user_id")),
                        Long.toString(r.n("attesting_permission_id")),
                        r.s("finalized_utc"),
                        r.s("request_fingerprint"),
                        r.s("audit_fingerprint"),
                        receiptHash(receipt));
        return new JpaTournamentResultStore.FairPlay(
                input.home(), input.away(), encode(proof), commandId);
    }

    private <T> T participant(java.util.function.Supplier<T> action) {
        return new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            ledger.requireSchema();
                            return action.get();
                        });
    }

    private static String principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null
                || !auth.isAuthenticated()
                || auth instanceof AnonymousAuthenticationToken
                || auth.getName() == null
                || auth.getName().isBlank())
            throw new SecurityException("AUTHENTICATED_MATCH_MANAGER_REQUIRED");
        return auth.getName();
    }

    private long authenticateCurrent(String username, long actor) {
        need(principal().equals(username), "AUTHENTICATED_PRINCIPAL_CHANGED");
        need(
                ledger.rows(
                                        "SELECT id FROM users WHERE id=:actor AND username=:name AND BINARY status='ACTIVE'",
                                        "actor",
                                        actor,
                                        "name",
                                        username)
                                .size()
                        == 1,
                "ACTIVE_AUTHENTICATED_ACTOR_REQUIRED");
        var grants =
                ledger.rows(
                        "SELECT p.id AS permission_id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='MANAGE_MATCHES' ORDER BY p.id FOR SHARE",
                        "actor",
                        actor);
        var ids = new HashSet<Long>();
        grants.forEach(g -> ids.add(g.n("permission_id")));
        if (ids.size() != 1) throw new SecurityException("PERSISTED_MANAGE_MATCHES_REQUIRED");
        return ids.iterator().next();
    }

    record Context(
            JpaTournamentResultStore.StartProof proof,
            JpaTournamentResultStore.Row state,
            JpaTournamentResultStore.Row match) {}

    private Context context(long match, boolean fresh, long expected) {
        var physical = ledger.one("SELECT * FROM matches WHERE id=:m", "m", match);
        var proof = ledger.startProof(physical.n("tournament_id"));
        var state =
                ledger.one(
                        "SELECT * FROM tournament_match_states WHERE match_id=:m"
                                + (fresh ? " FOR UPDATE" : ""),
                        "m",
                        match);
        need(ledger.verifyChain(state).equals(physical.s("status")), "GENUINE_MATCH_START_REQUIRED");
        var last = ledger.one(
                "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                "c",
                state.s("last_command_id"));
        ledger.receipt(last);
        return verifyContext(match, fresh, expected, proof, state, physical, last);
    }

    private Context verifyContext(
            long match, boolean fresh, long expected, JpaTournamentResultStore.StartProof proof,
            JpaTournamentResultStore.Row state, JpaTournamentResultStore.Row physical,
            JpaTournamentResultStore.Row last) {
        need(
                state.n("match_id") == match
                        && state.n("tournament_id") == physical.n("tournament_id")
                        && state.n("sport_id") == proof.header().n("sport_id")
                        && state.n("season_id") == proof.header().n("season_id")
                        && state.s("start_command_id").equals(proof.receipt().commandId())
                        && state.s("generation_fingerprint")
                                .equals(proof.receipt().generationFingerprint()),
                "ORIGINAL_START_SCOPE_MISMATCH");
        var fixture =
                proof.receipt().fixtures().stream()
                        .filter(f -> f.id().equals(Long.toString(match)))
                        .findFirst()
                        .orElseThrow(() -> new ConflictException("MATCH_NOT_IN_ORIGINAL_START"));
        need(
                state.n("fixture_number") == fixture.number()
                        && physical.n("match_number") == fixture.matchNumber()
                        && physical.n("round_id")
                                == Long.parseLong(
                                        proof.receipt().rounds().stream()
                                                .filter(r -> r.number() == fixture.round())
                                                .findFirst()
                                                .orElseThrow()
                                                .id()),
                "ORIGINAL_FIXTURE_IDENTITY_MISMATCH");
        long a = physical.n("tournament_team1_id"), b = physical.n("tournament_team2_id");
        need(
                a != b
                        && proof.receipt().entrants().stream()
                                .anyMatch(e -> e.entryId().equals(Long.toString(a)))
                        && proof.receipt().entrants().stream()
                                .anyMatch(e -> e.entryId().equals(Long.toString(b))),
                "ORIGINAL_OFFICIAL_ENTRIES_REQUIRED");
        need(
                state.n("version") >= expected
                        && physical.n("rank_season_id") == state.n("season_id")
                        && physical.n("start_version") > 1
                        && ledger.policy(state.n("tournament_id")).equals(physical.s("policy_id"))
                        && physical.nullable("actual_start_at") != null,
                "GENUINE_MATCH_START_REQUIRED");
        need(
                Objects.equals(last.num("team1_entry_id"), a)
                        && Objects.equals(last.num("team2_entry_id"), b),
                "MATCH_SIDE_HISTORY_MISMATCH");
        if (fresh)
            need(
                    state.n("version") == expected
                            && physical.s("status").equals("IN_PROGRESS")
                            && last.s("operation").equals("START")
                            && physical.num("result_sequence") == null
                            && physical.nullable("result_recorded_at") == null
                            && physical.nullable("rating_processed_at") == null,
                    "IN_PROGRESS_VERSION_REQUIRED");
        return new Context(proof, state, physical);
    }

    private JpaTournamentResultStore.Row report(String command, boolean lock) {
        return ledger.one(
                "SELECT p.*,DATE_FORMAT(p.finalized_at,'%Y-%m-%dT%H:%i:%s.%fZ') AS finalized_utc FROM tournament_fair_play_reports p WHERE p.command_id=:c"
                        + (lock ? " FOR UPDATE" : ""),
                "c",
                command);
    }

    private void checkPayload(
            JpaTournamentResultStore.Row r, long match, long actor, Command input) {
        need(
                r.s("command_id").equals(input.commandId())
                        && r.n("match_id") == match
                        && r.n("actor_user_id") == actor
                        && r.n("expected_match_version") == input.expectedMatchVersion()
                        && r.n("home_fair_play") == input.home()
                        && r.n("away_fair_play") == input.away(),
                "ATTESTATION_COMMAND_CONFLICT");
    }

    private void verifyReport(
            JpaTournamentResultStore.Row r, Context context, Command input, long actor) {
        checkPayload(r, context.match().n("id"), actor, input);
        var s = context.state();
        for (String key : List.of("tournament_id", "fixture_number", "sport_id", "season_id"))
            need(r.n(key) == s.n(key), "REPORT_SCOPE_MISMATCH");
        need(
                r.s("start_command_id").equals(context.proof().receipt().commandId())
                        && r.s("generation_fingerprint")
                                .equals(context.proof().receipt().generationFingerprint())
                        && r.n("team1_entry_id") == context.match().n("tournament_team1_id")
                        && r.n("team2_entry_id") == context.match().n("tournament_team2_id")
                        && r.s("policy_version").equals(POLICY),
                "REPORT_ORIGINAL_ENTRY_MISMATCH");
        String at = r.s("finalized_utc");
        need(
                at.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}[.][0-9]{6}Z")
                        && !Instant.parse(at).isBefore(context.proof().receipt().startedAt())
                        && !Instant.parse(at).isBefore(startInstant(context.match())),
                "SERVER_FINALIZATION_TIME_REQUIRED");
        String request = requestHash(r);
        need(
                request.equals(r.s("request_fingerprint"))
                        && digest(
                                        "FAIR_PLAY_AUDIT_V1|"
                                                + r.s("command_id")
                                                + "|"
                                                + request
                                                + "|"
                                                + at)
                                .equals(r.s("audit_fingerprint")),
                "SERVER_ATTESTATION_SEAL_MISMATCH");
    }

    private static Instant startInstant(JpaTournamentResultStore.Row match) {
        Object value = match.data().get("actual_start_at");
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        LocalDateTime local =
                value instanceof LocalDateTime t
                        ? t
                        : LocalDateTime.parse(value.toString().replace(' ', 'T'));
        return local.toInstant(ZoneOffset.UTC);
    }

    static String requestHash(JpaTournamentResultStore.Row r) {
        var fields = new ArrayList<String>();
        fields.add(PROTOCOL);
        for (String key :
                List.of(
                        "command_id",
                        "tournament_id",
                        "match_id",
                        "fixture_number",
                        "sport_id",
                        "season_id",
                        "start_command_id",
                        "generation_fingerprint",
                        "expected_match_version",
                        "team1_entry_id",
                        "team2_entry_id",
                        "home_fair_play",
                        "away_fair_play",
                        "actor_user_id",
                        "attesting_permission_id",
                        "policy_version")) fields.add(r.s(key));
        return digest(String.join("|", fields));
    }

    private Receipt response(JpaTournamentResultStore.Row r) {
        return new Receipt(
                PROTOCOL,
                r.s("command_id"),
                Long.toString(r.n("match_id")),
                Long.toString(r.n("tournament_id")),
                r.s("request_fingerprint"),
                r.s("audit_fingerprint"),
                r.s("finalized_utc"),
                "1");
    }

    static String receiptHash(Receipt r) {
        return digest(
                "FAIR_PLAY_RECEIPT_V1|"
                        + r.commandId()
                        + "|"
                        + r.matchId()
                        + "|"
                        + r.tournamentId()
                        + "|"
                        + r.fingerprint()
                        + "|"
                        + r.auditFingerprint()
                        + "|"
                        + r.finalizedAt()
                        + "|1");
    }

    private Receipt receipt(JpaTournamentResultStore.Row report) {
        var stored =
                ledger.one(
                        "SELECT CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,receipt_fingerprint FROM tournament_fair_play_receipts WHERE command_id=:c AND match_id=:m",
                        "c",
                        report.s("command_id"),
                        "m",
                        report.n("match_id"));
        try {
            var actual = json.readValue(stored.s("receipt_json"), Receipt.class);
            var fields = json.readValue(stored.s("receipt_json"), Map.class);
            var expected = response(report);
            need(
                    fields.size() == 8
                            && fields.values().stream().allMatch(String.class::isInstance)
                            && actual.equals(expected)
                            && receiptHash(actual).equals(stored.s("receipt_fingerprint")),
                    "CORRUPT_ATTESTATION_RECEIPT");
            return actual;
        } catch (com.fasterxml.jackson.core.JsonProcessingException bad) {
            throw new ConflictException("CORRUPT_ATTESTATION_RECEIPT");
        }
    }

    private String encode(Object v) {
        try {
            return json.writeValueAsString(v);
        } catch (Exception bad) {
            throw new ConflictException("ATTESTATION_ENCODING_FAILED");
        }
    }

    private static void need(boolean condition, String message) {
        if (!condition) throw new ConflictException(message);
    }
}
