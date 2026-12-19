package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.time.*;

public final class GroupMatchEvidence {
    private final EntityManager em;

    public GroupMatchEvidence(EntityManager em) {
        this.em = Objects.requireNonNull(em);
    }

    public Proof verify(long match, long sport, long season) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager
                        .isActualTransactionActive()
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("GROUP_EVIDENCE_TRANSACTION_REQUIRED");
        var rows =
                em.createNativeQuery(
                                "SELECT m.tournament_id,m.tournament_team1_id,m.tournament_team2_id,m.round_id,m.match_number,t.sport_id,m.rank_season_id,"
                                        + "f.fixture_number,f.round_number,f.group_number,f.stage,f.third_place,s.command_id,s.actor_user_id,s.expected_version,s.resulting_version,"
                                        + "s.generation_fingerprint,s.request_fingerprint,s.capture_state,s.protocol,s.algorithm,CAST(r.receipt_json AS CHAR CHARACTER SET utf8mb4),s.season_id,s.started_at,DATE_FORMAT(m.actual_start_at,'%Y-%m-%d %H:%i:%s.%f') "
                                        + "FROM matches m JOIN tournaments t ON t.id=m.tournament_id JOIN tournament_start_fixtures f ON f.match_id=m.id AND f.tournament_id=m.tournament_id AND f.round_id=m.round_id AND f.match_number=m.match_number "
                                        + "JOIN tournament_starts s ON s.tournament_id=f.tournament_id JOIN tournament_start_receipts r ON r.tournament_id=s.tournament_id AND r.command_id=s.command_id WHERE m.id=:id AND m.next_match_id IS NULL AND m.next_match_slot IS NULL")
                        .setParameter("id", match)
                        .getResultList();
        require(
                rows.size() == 1
                        && rows.getFirst() instanceof Object[]
                        && ((Object[]) rows.getFirst()).length == 25);
        Object[] r = (Object[]) rows.getFirst();
        long tournament = n(r[0]), first = n(r[1]), second = n(r[2]), group = n(r[9]);
        require(
                match > 0
                        && sport > 0
                        && season > 0
                        && tournament > 0
                        && first > 0
                        && second > 0
                        && first != second
                        && n(r[5]) == sport
                        && n(r[6]) == season
                        && n(r[22]) == season
                        && group > 0
                        && "GROUP".equals(r[10])
                        && !truth(r[11])
                        && "FROZEN".equals(r[18])
                        && TournamentStartWriter.PROTOCOL.equals(r[19])
                        && TournamentStartPlan.ALGORITHM.equals(r[20]));
        TournamentStartWriter.Result receipt;
        try {
            Object json = r[21];
            receipt =
                    new ObjectMapper()
                            .findAndRegisterModules()
                            .readValue(
                                    json instanceof byte[] b
                                            ? new String(b, java.nio.charset.StandardCharsets.UTF_8)
                                            : json.toString(),
                                    TournamentStartWriter.Result.class);
        } catch (Exception invalid) {
            throw new ConflictException("CORRUPT_GROUP_START_RECEIPT");
        }
        require(
                receipt.commandId() != null
                        && UUID.fromString(receipt.commandId())
                                .toString()
                                .equals(receipt.commandId())
                        && receipt.commandId().equals(r[12])
                        && receipt.protocol().equals(TournamentStartWriter.PROTOCOL)
                        && receipt.tournamentId().equals(Long.toString(tournament))
                        && n(r[13]) > 0
                        && n(r[14]) > 0
                        && n(r[14]) < Long.MAX_VALUE
                        && n(r[15]) == n(r[14]) + 1
                        && receipt.version().equals(Long.toString(n(r[15])))
                        && receipt.startedAt().equals(time(r[23]))
                        && !time(r[24]).isBefore(receipt.startedAt()));
        String intent =
                SeasonRegistrationProtocol.digest(
                        List.of(
                                TournamentStartWriter.PROTOCOL,
                                receipt.commandId(),
                                n(r[13]),
                                tournament,
                                n(r[14])));
        require(intent.equals(r[17]) && intent.equals(receipt.fingerprint()));
        var plan =
                TournamentStartPlan.create(
                        receipt.entrants().stream()
                                .map(
                                        e ->
                                                new TournamentStartPlan.Entry(
                                                        Long.parseLong(e.entryId()),
                                                        e.seed(),
                                                        e.drawLot(),
                                                        e.rosterFingerprint(),
                                                        e.materializationCommandId()))
                                .toList(),
                        receipt.options());
        String digest = TournamentResultEngine.generationFingerprint(plan);
        require(digest.equals(r[16]) && digest.equals(receipt.generationFingerprint()));
        require(
                receipt.groups()
                        .equals(
                                plan.groups().stream()
                                        .map(
                                                g ->
                                                        new TournamentStartWriter.GroupRow(
                                                                g.number(),
                                                                g.name(),
                                                                g.entries().stream()
                                                                        .map(Object::toString)
                                                                        .toList()))
                                        .toList()));
        var snapshots =
                receipt.fixtures().stream()
                        .filter(f -> f.id().equals(Long.toString(match)))
                        .toList();
        require(snapshots.size() == 1);
        var snapshot = snapshots.getFirst();
        require(
                snapshot.number() == n(r[7])
                        && snapshot.round() == n(r[8])
                        && snapshot.matchNumber() == n(r[4])
                        && snapshot.group() != null
                        && snapshot.group() == group
                        && !snapshot.thirdPlace()
                        && receipt.rounds().stream()
                                        .filter(
                                                x ->
                                                        x.number() == snapshot.round()
                                                                && x.id().equals(
                                                                                Long.toString(
                                                                                        n(r[3]))))
                                        .count()
                                == 1);
        var expected =
                plan.fixtures().stream()
                        .filter(f -> f.number() == snapshot.number())
                        .findFirst()
                        .orElseThrow(() -> new ConflictException("MISSING_GROUP_FIXTURE"));
        require(
                expected.group() != null
                        && expected.group() == group
                        && !expected.thirdPlace()
                        && expected.round() == snapshot.round()
                        && expected.matchNumber() == snapshot.matchNumber()
                        && expected.home().kind().equals("Entrant")
                        && expected.away().kind().equals("Entrant")
                        && expected.home().reference() == first
                        && expected.away().reference() == second);
        var members =
                em.createNativeQuery(
                                "SELECT entry_id FROM tournament_start_group_members WHERE tournament_id=:t AND group_number=:g ORDER BY entry_id")
                        .setParameter("t", tournament)
                        .setParameter("g", group)
                        .getResultList();
        var actualMembers = members.stream().map(GroupMatchEvidence::n).toList();
        require(
                actualMembers.equals(
                        plan.groups().stream()
                                .filter(g -> g.number() == group)
                                .findFirst()
                                .orElseThrow()
                                .entries()
                                .stream()
                                .sorted()
                                .toList()));
        var sourceRows =
                em.createNativeQuery(
                                "SELECT slot,kind,entry_id,source_fixture,qualifier_number FROM tournament_start_sources WHERE tournament_id=:t AND fixture_number=:f ORDER BY slot")
                        .setParameter("t", tournament)
                        .setParameter("f", snapshot.number())
                        .getResultList();
        require(sourceRows.size() == 2);
        Set<String> slots = new HashSet<>();
        for (Object value : sourceRows) {
            require(value instanceof Object[] && ((Object[]) value).length == 5);
            Object[] src = (Object[]) value;
            require(
                    src[0] instanceof String
                            && Set.of("TEAM1", "TEAM2").contains(src[0])
                            && slots.add((String) src[0])
                            && "Entrant".equals(src[1])
                            && n(src[2]) == ("TEAM1".equals(src[0]) ? first : second)
                            && src[3] == null
                            && src[4] == null);
        }
        var sourceReceipt =
                receipt.sources().stream().filter(s -> s.fixture() == snapshot.number()).toList();
        require(
                sourceReceipt.size() == 2
                        && sourceReceipt.stream()
                                .allMatch(
                                        s ->
                                                Set.of("TEAM1", "TEAM2").contains(s.slot())
                                                        && "Entrant".equals(s.kind())
                                                        && Long.toString(
                                                                        s.slot().equals("TEAM1")
                                                                                ? first
                                                                                : second)
                                                                .equals(s.entryId())
                                                        && s.sourceFixture() == null
                                                        && s.qualifier() == null)
                        && sourceReceipt.stream()
                                        .map(TournamentStartWriter.SourceRow::slot)
                                        .distinct()
                                        .count()
                                == 2);
        return new Proof(
                this,
                match,
                tournament,
                sport,
                season,
                first,
                second,
                group,
                receipt.commandId(),
                digest);
    }

    public static final class Proof {
        private final GroupMatchEvidence source;
        private final long match, tournament, sport, season, first, second, group;
        private final String command, digest;

        private Proof(
                GroupMatchEvidence source,
                long match,
                long tournament,
                long sport,
                long season,
                long first,
                long second,
                long group,
                String command,
                String digest) {
            this.source = source;
            this.match = match;
            this.tournament = tournament;
            this.sport = sport;
            this.season = season;
            this.first = first;
            this.second = second;
            this.group = group;
            this.command = command;
            this.digest = digest;
        }

        public String fingerprint() {
            return SeasonRegistrationProtocol.digest(
                    List.of(
                            "IMMUTABLE_GROUP_DRAW_V1",
                            match,
                            tournament,
                            sport,
                            season,
                            first,
                            second,
                            group,
                            command,
                            digest));
        }

        public boolean matchesScope(long id, long s, long seasonId) {
            return match == id && sport == s && season == seasonId;
        }

        public boolean matches(long id, long s, long seasonId, long a, long b) {
            return match == id && sport == s && season == seasonId && first == a && second == b;
        }

        public void recheck(long id, long s, long a, long b) {
            require(match == id && sport == s && first == a && second == b);
            var again = source.verify(match, sport, season);
            require(
                    again.tournament == tournament
                            && again.group == group
                            && again.command.equals(command)
                            && again.digest.equals(digest));
        }
    }

    private static long n(Object v) {
        try {
            if (v instanceof java.math.BigDecimal d) return d.longValueExact();
            if (v instanceof java.math.BigInteger i) return i.longValueExact();
            if (v instanceof Byte
                    || v instanceof Short
                    || v instanceof Integer
                    || v instanceof Long) return ((Number) v).longValue();
        } catch (ArithmeticException ignored) {
        }
        throw new ConflictException("INVALID_GROUP_IDENTITY");
    }

    private static boolean truth(Object v) {
        if (v instanceof Boolean b) return b;
        require(v instanceof Number && (n(v) == 0 || n(v) == 1));
        return n(v) == 1;
    }

    private static Instant time(Object v) {
        if (v instanceof String s)
            return LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC);
        if (v instanceof Instant i) return i;
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof LocalDateTime t) return t.toInstant(ZoneOffset.UTC);
        throw new ConflictException("GROUP_CAPTURE_TIME_REQUIRED");
    }

    private static void require(boolean ok) {
        if (!ok) throw new ConflictException("IMMUTABLE_GROUP_START_EVIDENCE_REQUIRED");
    }
}
