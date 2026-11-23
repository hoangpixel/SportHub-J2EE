package com.sporthub.service;

import java.util.List;

/** Pure rating math shared by live Elo and season reset; no persistence or counter updates. */
public final class EloPolicy {
    private static final int K_FACTOR = 32;
    private static final String[] TIERS = {"IRON", "BRONZE", "SILVER", "GOLD", "PLATINUM",
        "EMERALD", "DIAMOND", "MASTER", "GRANDMASTER", "CHALLENGER"};

    private EloPolicy() {}

    public enum Outcome { TEAM_A_WIN, DRAW, TEAM_B_WIN }

    public record Deltas(int deltaA, int deltaB) {}

    /** Result lists retain input player order and contain each player's new rating. */
    public record TeamCalculation(double averageA, double averageB, Deltas deltas,
                                  List<Integer> ratingsAfterA, List<Integer> ratingsAfterB) {
        public TeamCalculation {
            ratingsAfterA = List.copyOf(ratingsAfterA);
            ratingsAfterB = List.copyOf(ratingsAfterB);
        }
    }

    public static Deltas calculate(double averageA, double averageB, Outcome outcome) {
        if (!Double.isFinite(averageA) || !Double.isFinite(averageB) || outcome == null) {
            throw new IllegalArgumentException("Finite ratings and an outcome are required");
        }
        double expectedA = 1.0 / (1.0 + Math.pow(10, (averageB - averageA) / 400.0));
        double expectedB = 1.0 - expectedA;
        double actualA = switch (outcome) {
            case TEAM_A_WIN -> 1.0;
            case DRAW -> 0.5;
            case TEAM_B_WIN -> 0.0;
        };
        double actualB = 1.0 - actualA;
        return new Deltas(roundDeltaAwayFromZero(K_FACTOR * (actualA - expectedA)),
            roundDeltaAwayFromZero(K_FACTOR * (actualB - expectedB)));
    }

    // Elo deltas are bounded by K_FACTOR. Round the positive magnitude so negative ties
    // follow .NET MidpointRounding.AwayFromZero rather than Java's signed Math.round.
    static int roundDeltaAwayFromZero(double delta) {
        int magnitude = (int) Math.round(Math.abs(delta));
        return delta < 0 ? -magnitude : magnitude;
    }

    /** Inputs are live pre-result ratings of actual players, not registration snapshots. */
    public static TeamCalculation calculateTeams(List<Integer> actualRatingsA,
                                                 List<Integer> actualRatingsB, Outcome outcome) {
        List<Integer> ratingsA = actualRatings(actualRatingsA);
        List<Integer> ratingsB = actualRatings(actualRatingsB);
        double averageA = teamAverage(ratingsA), averageB = teamAverage(ratingsB);
        Deltas deltas = calculate(averageA, averageB, outcome);
        // Compute every result before returning; overflow cannot partially change inputs.
        List<Integer> afterA = ratingsA.stream().map(rating -> applyDelta(rating, deltas.deltaA())).toList();
        List<Integer> afterB = ratingsB.stream().map(rating -> applyDelta(rating, deltas.deltaB())).toList();
        return new TeamCalculation(averageA, averageB, deltas, afterA, afterB);
    }

    public static double teamAverage(List<Integer> actualRatings) {
        if (actualRatings == null || actualRatings.isEmpty()) {
            throw new IllegalArgumentException("Each side requires actual player ratings");
        }
        // A List has at most Integer.MAX_VALUE entries, so its int ratings fit in a long sum.
        long sum = 0;
        for (Integer rating : actualRatings) {
            if (rating == null) throw new IllegalArgumentException("Actual player rating is required");
            sum += rating;
        }
        return (double) sum / actualRatings.size();
    }

    private static List<Integer> actualRatings(List<Integer> ratings) {
        if (ratings == null || ratings.isEmpty() || ratings.stream().anyMatch(rating -> rating == null)) {
            throw new IllegalArgumentException("Each side requires actual player ratings");
        }
        return List.copyOf(ratings);
    }

    /** Negative ratings are valid; an unrepresentable rating must fail instead of wrapping. */
    public static int applyDelta(int rating, int delta) {
        return Math.addExact(rating, delta);
    }

    public static String tier(int rating) {
        if (rating < 100) return TIERS[0];
        return TIERS[Math.min(rating / 100, TIERS.length - 1)];
    }

    /** Exact floor(rating * 0.5), including negatives. Lifetime counters are outside this API. */
    public static int resetRating(int rating) {
        return Math.floorDiv(rating, 2);
    }
}
