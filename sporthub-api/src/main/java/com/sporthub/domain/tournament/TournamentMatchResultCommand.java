package com.sporthub.domain.tournament;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public record TournamentMatchResultCommand(
        String commandId,
        long expectedVersion,
        int homeScore,
        int awayScore,
        List<Long> team1Players,
        List<Long> team2Players) {
    public static final String PROTOCOL = "TOURNAMENT_MATCH_V2";
    private static final ObjectMapper JSON =
            new ObjectMapper()
                    .configure(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .ORDER_MAP_ENTRIES_BY_KEYS,
                            true);

    public TournamentMatchResultCommand {
        UUID uuid;
        try {
            uuid = UUID.fromString(commandId);
        } catch (Exception bad) {
            throw new IllegalArgumentException("CANONICAL_UUID_V4_REQUIRED");
        }
        if (!uuid.toString().equals(commandId)
                || uuid.version() != 4
                || uuid.variant() != 2
                || expectedVersion <= 0
                || expectedVersion == Long.MAX_VALUE
                || homeScore < 0
                || awayScore < 0) throw new IllegalArgumentException("INVALID_RESULT_COMMAND");
        team1Players = normalize(team1Players);
        team2Players = normalize(team2Players);
        if (!Collections.disjoint(team1Players, team2Players))
            throw new IllegalArgumentException("PLAYER_ON_BOTH_SIDES");
    }

    private static List<Long> normalize(List<Long> ids) {
        if (ids == null
                || ids.isEmpty()
                || ids.size() > 100
                || ids.stream().anyMatch(n -> n == null || n <= 0)
                || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("UNIQUE_ACTUAL_PLAYERS_REQUIRED");
        return ids.stream().sorted().toList();
    }

    public record Scope(
            long actor,
            long tournament,
            long match,
            int fixture,
            long sport,
            long season,
            String startCommand,
            String generation,
            String previousCommand,
            long firstEntry,
            long secondEntry) {
        public Scope {
            if (actor <= 0
                    || tournament <= 0
                    || match <= 0
                    || fixture <= 0
                    || sport <= 0
                    || season <= 0
                    || firstEntry <= 0
                    || secondEntry <= 0
                    || firstEntry == secondEntry
                    || startCommand == null
                    || !UUID.fromString(startCommand).toString().equals(startCommand)
                    || generation == null
                    || !generation.matches("[0-9A-F]{64}"))
                throw new IllegalArgumentException("INVALID_PERSISTED_RESULT_SCOPE");
        }
    }

    public String fingerprint(Scope s, int homeFairPlay, int awayFairPlay) {
        return digest(canonical(s, homeFairPlay, awayFairPlay));
    }

    public String canonical(Scope s, int homeFairPlay, int awayFairPlay) {
        if (homeFairPlay > 0 || awayFairPlay > 0)
            throw new IllegalArgumentException("INVALID_AUTHORITATIVE_FAIR_PLAY");
        return json(
                Arrays.asList(
                        PROTOCOL,
                        "RESULT",
                        commandId,
                        id(s.actor),
                        id(s.tournament),
                        id(s.match),
                        id(s.fixture),
                        id(s.sport),
                        id(s.season),
                        s.startCommand,
                        s.generation,
                        id(expectedVersion),
                        s.previousCommand,
                        null,
                        id(s.firstEntry),
                        id(s.secondEntry),
                        id(homeScore),
                        id(awayScore),
                        id(homeFairPlay),
                        id(awayFairPlay),
                        null,
                        null,
                        null,
                        team1Players.stream().map(TournamentMatchResultCommand::id).toList(),
                        team2Players.stream().map(TournamentMatchResultCommand::id).toList()));
    }

    public static String json(Object value) {
        try {
            return JSON.writeValueAsString(JSON.convertValue(value, Object.class));
        } catch (Exception bad) {
            throw new IllegalArgumentException("NON_CANONICAL_RESULT_EVIDENCE");
        }
    }

    public static String digest(String canonical) {
        try {
            return HexFormat.of()
                    .withUpperCase()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception bad) {
            throw new IllegalStateException(bad);
        }
    }

    private static String id(long value) {
        return Long.toString(value);
    }
}
