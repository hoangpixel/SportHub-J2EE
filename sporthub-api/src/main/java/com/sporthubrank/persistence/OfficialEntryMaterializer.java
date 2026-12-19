package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.Receipt;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.sporthub.domain.tournament.SeasonRegistrationPolicy.require;

public final class OfficialEntryMaterializer {
    public static final String PROTOCOL = "OFFICIAL_ENTRY_V1";
    private final EntityManager em;
    private final ObjectMapper json =
            new ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);

    public OfficialEntryMaterializer(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    public record MaterializationReceipt(
            String protocol,
            String commandId,
            String approveCommandId,
            String approveFingerprint,
            String requestId,
            String tournamentTeamId,
            String tournamentId,
            String teamId,
            String sportId,
            String seasonId,
            long approvalVersion,
            String rosterFingerprint,
            Instant occurredAt,
            String fingerprint) {}

    private void context(boolean write) {
        require(
                TransactionSynchronizationManager.isActualTransactionActive()
                        && TransactionSynchronizationManager.isSynchronizationActive()
                        && (!write
                                || !TransactionSynchronizationManager
                                        .isCurrentTransactionReadOnly()),
                "OFFICIAL_ENTRY_OWNING_TRANSACTION_REQUIRED");
        Object resource =
                TransactionSynchronizationManager.getResource(em.getEntityManagerFactory());
        EntityManager actual = em instanceof EntityManagerProxy p ? p.getTargetEntityManager() : em;
        require(
                resource instanceof EntityManagerHolder h
                        && h.getEntityManager() == actual
                        && actual.isOpen()
                        && actual.isJoinedToTransaction(),
                "OFFICIAL_ENTRY_CONTEXT_MISMATCH");
    }

    MaterializationReceipt materialize(
            Receipt approval, long sport, RegistrationWorkflowV2 registrations) {
        context(true);
        require(
                "APPROVE".equals(approval.operation()) && "APPROVED".equals(approval.status()),
                "APPROVED_ONLY_MATERIALIZATION");
        long request = Long.parseLong(approval.registrationId()),
                tournament = Long.parseLong(approval.tournamentId()),
                team = Long.parseLong(approval.teamId());
        var frozen = registrations.verifiedFrozen(request);
        require(
                !frozen.isEmpty() && frozen.equals(approval.frozenPlayers()),
                "UNVERIFIED_MATERIALIZATION_ROSTER");
        var existing =
                rows(
                        "SELECT tournament_team_id FROM tournament_official_entries WHERE request_id=:id FOR UPDATE",
                        "id",
                        request);
        if (!existing.isEmpty()) return reconcile(approval, registrations);
        require(
                rows(
                                "SELECT id FROM tournament_teams WHERE tournament_id=:t AND team_id=:team FOR UPDATE",
                                "t",
                                tournament,
                                "team",
                                team)
                        .isEmpty(),
                "UNMAPPED_LEGACY_ENTRY_CONFLICT");

        update(
                "INSERT INTO tournament_teams(tournament_id,team_id,registration_status,registered_at) VALUES(:t,:team,'APPROVED',:at)",
                "t",
                tournament,
                "team",
                team,
                "at",
                Timestamp.from(approval.occurredAt()));
        Object generated = em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult();
        require(
                generated instanceof Number && ((Number) generated).longValue() > 0,
                "GENERATED_OFFICIAL_ID_REQUIRED");
        long entry = ((Number) generated).longValue();
        String command;
        do {
            command = UUID.randomUUID().toString();
        } while (command.equals(approval.commandId()));
        var receipt = receipt(command, entry, sport, approval);
        update(
                "INSERT INTO tournament_official_entries(request_id,tournament_team_id,tournament_id,team_id,sport_id,season_id,approve_command_id,approval_version,roster_fingerprint,materialization_command_id,materialized_at) VALUES(:r,:e,:t,:team,:sport,:s,:a,:v,:f,:c,:at)",
                "r",
                request,
                "e",
                entry,
                "t",
                tournament,
                "team",
                team,
                "sport",
                sport,
                "s",
                Long.parseLong(approval.seasonId()),
                "a",
                approval.commandId(),
                "v",
                approval.version(),
                "f",
                approval.rosterFingerprint(),
                "c",
                command,
                "at",
                Timestamp.from(approval.occurredAt()));
        update(
                "INSERT INTO tournament_materialization_receipts(command_id,protocol,command_fingerprint,receipt_json) VALUES(:c,:p,:f,:json)",
                "c",
                command,
                "p",
                PROTOCOL,
                "f",
                receipt.fingerprint(),
                "json",
                encode(receipt));
        em.flush();
        return verify(entry, registrations).receipt();
    }

    MaterializationReceipt reconcile(Receipt approval, RegistrationWorkflowV2 registrations) {
        context(false);
        Row mapping =
                one(
                        "SELECT tournament_team_id FROM tournament_official_entries WHERE request_id=:id",
                        "id",
                        Long.parseLong(approval.registrationId()));
        var saved = verify(mapping.n("tournament_team_id"), registrations).receipt();
        require(
                saved.requestId().equals(approval.registrationId())
                        && saved.approveCommandId().equals(approval.commandId())
                        && saved.approveFingerprint().equals(approval.fingerprint()),
                "MATERIALIZATION_RETRY_CONFLICT");
        return saved;
    }

    public record Verified(MaterializationReceipt receipt, List<FrozenPlayer> players) {
        public Verified {
            players = List.copyOf(players);
        }
    }

    public Verified verify(long entry, RegistrationWorkflowV2 registrations) {
        context(false);
        require(entry > 0, "POSITIVE_CANONICAL_ENTRY_REQUIRED");
        Row m =
                one(
                        "SELECT * FROM tournament_official_entries WHERE tournament_team_id=:id",
                        "id",
                        entry);
        Row e =
                one(
                        "SELECT id,tournament_id,team_id,registration_status,registered_at FROM tournament_teams WHERE id=:id",
                        "id",
                        entry);
        require(
                e.n("id") == entry
                        && e.n("tournament_id") == m.n("tournament_id")
                        && e.n("team_id") == m.n("team_id")
                        && "APPROVED".equals(e.s("registration_status")),
                "FORGED_CANONICAL_ENTRY");
        Row binding =
                one(
                        "SELECT season_id,sport_id FROM tournament_season_bindings WHERE tournament_id=:id",
                        "id",
                        m.n("tournament_id"));
        Row tournament =
                one(
                        "SELECT sport_id,is_ranked FROM tournaments WHERE id=:id",
                        "id",
                        m.n("tournament_id"));
        Row team = one("SELECT sport_id FROM teams WHERE id=:id", "id", m.n("team_id"));
        require(
                binding.n("season_id") == m.n("season_id")
                        && binding.n("sport_id") == m.n("sport_id")
                        && tournament.n("sport_id") == m.n("sport_id")
                        && team.n("sport_id") == m.n("sport_id"),
                "OFFICIAL_SCOPE_MISMATCH");
        Row r =
                one(
                        "SELECT status,version,is_ranked FROM tournament_registration_requests WHERE id=:id",
                        "id",
                        m.n("request_id"));
        require(
                "APPROVED".equals(r.s("status"))
                        && r.n("version") == m.n("approval_version")
                        && r.bool("is_ranked") == tournament.bool("is_ranked"),
                "APPROVED_ONLY_MATERIALIZATION");
        List<FrozenPlayer> players = registrations.verifiedFrozen(m.n("request_id"));
        Row a =
                one(
                        "SELECT operation,command_fingerprint,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json FROM registration_workflow_commands WHERE command_id=:c AND request_id=:r AND resulting_version=:v",
                        "c",
                        m.s("approve_command_id"),
                        "r",
                        m.n("request_id"),
                        "v",
                        m.n("approval_version"));
        Receipt approval = decode(a.s("receipt_json"), Receipt.class);
        require(
                "APPROVE".equals(a.s("operation"))
                        && approval.commandId().equals(m.s("approve_command_id"))
                        && approval.fingerprint().equals(a.s("command_fingerprint"))
                        && approval.registrationId().equals(Long.toString(m.n("request_id")))
                        && approval.tournamentId().equals(Long.toString(m.n("tournament_id")))
                        && approval.teamId().equals(Long.toString(m.n("team_id")))
                        && approval.seasonId().equals(Long.toString(m.n("season_id")))
                        && approval.version() == m.n("approval_version")
                        && approval.rosterFingerprint().equals(m.s("roster_fingerprint"))
                        && approval.frozenPlayers().equals(players)
                        && e.time("registered_at").equals(approval.occurredAt())
                        && m.time("materialized_at").equals(approval.occurredAt()),
                "OFFICIAL_APPROVAL_LINK_MISMATCH");
        Row saved =
                one(
                        "SELECT protocol,command_fingerprint,CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json FROM tournament_materialization_receipts WHERE command_id=:c",
                        "c",
                        m.s("materialization_command_id"));
        require(
                !m.s("materialization_command_id").equals(approval.commandId())
                        && m.s("materialization_command_id")
                                .matches(
                                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"),
                "DISTINCT_MATERIALIZATION_ID_REQUIRED");
        MaterializationReceipt expected =
                receipt(m.s("materialization_command_id"), entry, m.n("sport_id"), approval);
        require(
                PROTOCOL.equals(saved.s("protocol"))
                        && expected.fingerprint().equals(saved.s("command_fingerprint"))
                        && expected.equals(
                                decode(saved.s("receipt_json"), MaterializationReceipt.class)),
                "CORRUPT_MATERIALIZATION_RECEIPT");
        return new Verified(expected, players);
    }

    public void inventory(long tournament, RegistrationWorkflowV2 registrations) {
        context(false);
        var official =
                rows(
                        "SELECT id FROM tournament_teams WHERE tournament_id=:t ORDER BY id",
                        "t",
                        tournament);
        var mapped =
                rows(
                        "SELECT tournament_team_id,request_id FROM tournament_official_entries WHERE tournament_id=:t ORDER BY tournament_team_id",
                        "t",
                        tournament);
        var approved =
                rows(
                        "SELECT id FROM tournament_registration_requests WHERE tournament_id=:t AND status='APPROVED' ORDER BY id",
                        "t",
                        tournament);
        require(
                approved.size()
                        <= one("SELECT max_teams FROM tournaments WHERE id=:id", "id", tournament)
                                .n("max_teams"),
                "OFFICIAL_CAPACITY_MISMATCH");
        require(
                official.size() == mapped.size() && approved.size() == mapped.size(),
                "LEGACY_OR_INCOMPLETE_OFFICIAL_INVENTORY");
        require(
                new TreeSet<>(approved.stream().map(v -> v.n("id")).toList())
                        .equals(
                                new TreeSet<>(
                                        mapped.stream().map(v -> v.n("request_id")).toList())),
                "INCOMPLETE_APPROVED_MAPPING");
        for (int i = 0; i < official.size(); i++) {
            require(
                    official.get(i).n("id") == mapped.get(i).n("tournament_team_id"),
                    "UNMAPPED_LEGACY_ENTRY_CONFLICT");
            verify(official.get(i).n("id"), registrations);
        }
    }

    private MaterializationReceipt receipt(String command, long entry, long sport, Receipt a) {
        String digest =
                SeasonRegistrationProtocol.digest(
                        List.of(
                                PROTOCOL,
                                command,
                                a.commandId(),
                                a.fingerprint(),
                                a.registrationId(),
                                entry,
                                a.tournamentId(),
                                a.teamId(),
                                sport,
                                a.seasonId(),
                                a.version(),
                                a.rosterFingerprint(),
                                a.occurredAt()));
        return new MaterializationReceipt(
                PROTOCOL,
                command,
                a.commandId(),
                a.fingerprint(),
                a.registrationId(),
                Long.toString(entry),
                a.tournamentId(),
                a.teamId(),
                Long.toString(sport),
                a.seasonId(),
                a.version(),
                a.rosterFingerprint(),
                a.occurredAt(),
                digest);
    }

    private String encode(Object v) {
        try {
            return json.writeValueAsString(v);
        } catch (Exception e) {
            throw new ConflictException("MATERIALIZATION_RECEIPT_INVALID");
        }
    }

    private <T> T decode(String v, Class<T> type) {
        try {
            return json.readValue(v, type);
        } catch (Exception e) {
            throw new ConflictException("MATERIALIZATION_RECEIPT_INVALID");
        }
    }

    private List<Row> rows(String sql, Object... p) {
        Query q = em.createNativeQuery(sql, Tuple.class);
        for (int i = 0; i < p.length; i += 2) q.setParameter((String) p[i], p[i + 1]);
        @SuppressWarnings("unchecked")
        List<Tuple> values = q.getResultList();
        return values.stream()
                .map(
                        t -> {
                            Map<String, Object> m = new HashMap<>();
                            for (var e : t.getElements())
                                m.put(e.getAlias().toLowerCase(Locale.ROOT), t.get(e));
                            return new Row(m);
                        })
                .toList();
    }

    private Row one(String sql, Object... p) {
        var result = rows(sql, p);
        require(result.size() == 1, "EXACT_OFFICIAL_EVIDENCE_REQUIRED");
        return result.getFirst();
    }

    private void update(String sql, Object... p) {
        Query q = em.createNativeQuery(sql);
        for (int i = 0; i < p.length; i += 2) q.setParameter((String) p[i], p[i + 1]);
        require(q.executeUpdate() == 1, "OFFICIAL_WRITE_FAILED");
    }

    private record Row(Map<String, Object> v) {
        boolean bool(String k) {
            Object x = v.get(k);
            if (x instanceof Boolean b) return b;
            if (x instanceof Number n && (n.intValue() == 0 || n.intValue() == 1))
                return n.intValue() == 1;
            throw new ConflictException("INVALID_OFFICIAL_BOOLEAN");
        }

        String s(String k) {
            return Objects.toString(v.get(k), null);
        }

        long n(String k) {
            if (v.get(k) instanceof Number n) return n.longValue();
            throw new ConflictException("INVALID_OFFICIAL_NUMBER");
        }

        Instant time(String k) {
            Object x = v.get(k);
            if (x instanceof Instant i) return i;
            if (x instanceof Timestamp t) return t.toInstant();
            if (x instanceof java.time.LocalDateTime d)
                return d.toInstant(java.time.ZoneOffset.UTC);
            throw new ConflictException("INVALID_OFFICIAL_TIME");
        }
    }
}
