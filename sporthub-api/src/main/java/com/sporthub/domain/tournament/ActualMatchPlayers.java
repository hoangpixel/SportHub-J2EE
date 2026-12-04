package com.sporthub.domain.tournament;

import java.util.*;

public final class ActualMatchPlayers {
    private ActualMatchPlayers() {}

    public record Selection(List<Long> first, List<Long> second) {
        public Selection {
            first = List.copyOf(first);
            second = List.copyOf(second);
        }

        public Set<Long> all() {
            var ids = new TreeSet<>(first);
            ids.addAll(second);
            return Collections.unmodifiableSet(ids);
        }
    }

    public static Selection select(
            List<Long> first,
            List<Long> second,
            List<Long> frozenFirst,
            List<Long> frozenSecond,
            Integer min,
            Integer max) {
        var a = side(first, frozenFirst, min, max);
        var b = side(second, frozenSecond, min, max);
        if (!Collections.disjoint(frozenFirst, frozenSecond) || !Collections.disjoint(a, b))
            throw new IllegalArgumentException("ACTUAL_PLAYER_SIDE_CONFLICT");
        return new Selection(a, b);
    }

    private static List<Long> side(List<Long> actual, List<Long> frozen, Integer min, Integer max) {
        if (frozen == null
                || frozen.isEmpty()
                || frozen.stream().anyMatch(u -> u == null || u <= 0)
                || new HashSet<>(frozen).size() != frozen.size())
            throw new IllegalArgumentException("TRUSTED_FROZEN_ROSTER_REQUIRED");
        if (actual == null
                || actual.isEmpty()
                || actual.size() > 100
                || actual.stream().anyMatch(u -> u == null || u <= 0)
                || new HashSet<>(actual).size() != actual.size()
                || !frozen.containsAll(actual))
            throw new IllegalArgumentException("EXPLICIT_VALID_ACTUAL_PLAYERS_REQUIRED");
        if (min != null && actual.size() < min || max != null && actual.size() > max)
            throw new IllegalArgumentException("ACTUAL_PLAYER_COUNT_INVALID");
        return actual;
    }
}
