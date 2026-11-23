package com.sporthub.service;

import static com.sporthub.service.EloPolicy.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Golden vectors from the .NET Elo/team policy and season rating calculator; no Spring/DB. */
class EloServiceTest {
    private final EloService elo = new EloService();

    @Test void decisiveGoldenVectorsKeepK32AndExistingCallers() {
        assertEquals(new EloPolicy.Deltas(16, -16), EloPolicy.calculate(0, 0, TEAM_A_WIN));
        assertEquals(new EloPolicy.Deltas(29, -29), EloPolicy.calculate(0, 400, TEAM_A_WIN));
        assertEquals(new EloPolicy.Deltas(-3, 3), EloPolicy.calculate(0, 400, TEAM_B_WIN));
        assertEquals(16, elo.delta(200, 200, true)); assertEquals(-16, elo.delta(200, 200, false));
        assertEquals(25, elo.delta(200, 420, true)); assertEquals(-25, elo.delta(420, 200, false));
        assertEquals(-7, elo.delta(200, 420, false)); assertEquals(7, elo.delta(420, 200, true));
    }

    @Test void drawGoldenVectorsUseHalfActualScore() {
        assertEquals(new EloPolicy.Deltas(0, 0), EloPolicy.calculate(0, 0, DRAW));
        assertEquals(new EloPolicy.Deltas(0, 0), EloPolicy.calculate(-10, -10, DRAW));
        assertEquals(new EloPolicy.Deltas(8, -8), EloPolicy.calculate(300, 500, DRAW));
    }

    @Test void midpointGoldenVectorsRoundAwayFromZero() {
        assertEquals(3, EloPolicy.roundDeltaAwayFromZero(2.5));
        assertEquals(-3, EloPolicy.roundDeltaAwayFromZero(-2.5));
        assertEquals(1, EloPolicy.roundDeltaAwayFromZero(0.5));
        assertEquals(-1, EloPolicy.roundDeltaAwayFromZero(-0.5));
        assertEquals(2, EloPolicy.roundDeltaAwayFromZero(Math.nextDown(2.5)));
        assertEquals(-2, EloPolicy.roundDeltaAwayFromZero(-Math.nextDown(2.5)));
        assertEquals(3, EloPolicy.roundDeltaAwayFromZero(Math.nextUp(2.5)));
        assertEquals(-3, EloPolicy.roundDeltaAwayFromZero(-Math.nextUp(2.5)));
        // This rating gap gives expectedA = 0.515625 and a raw loss delta of -16.5.
        assertEquals(-17, elo.delta(0, 400 * Math.log10(31.0 / 33.0), false));
    }

    @Test void actualPlayersReceiveFullDeltaWithUnequalTeamSizesAndNegativeRatings() {
        var ratingsA = new ArrayList<>(List.of(300, 400));
        var ratingsB = new ArrayList<>(List.of(350, 350, 350));
        var result = EloPolicy.calculateTeams(ratingsA, ratingsB, TEAM_A_WIN);
        assertEquals(350.0, result.averageA()); assertEquals(350.0, result.averageB());
        assertEquals(new EloPolicy.Deltas(16, -16), result.deltas());
        assertEquals(List.of(316, 416), result.ratingsAfterA());
        assertEquals(List.of(334, 334, 334), result.ratingsAfterB());
        assertEquals(List.of(300, 400), ratingsA); assertEquals(List.of(350, 350, 350), ratingsB);
        assertThrows(UnsupportedOperationException.class, () -> result.ratingsAfterA().set(0, 0));

        var loss = EloPolicy.calculateTeams(List.of(0), List.of(0), TEAM_B_WIN);
        assertEquals(List.of(-16), loss.ratingsAfterA());
        assertEquals(List.of(16), loss.ratingsAfterB());
        assertEquals("IRON", elo.tier(loss.ratingsAfterA().getFirst()));
        assertEquals(-26, EloPolicy.applyDelta(-10, -16));
    }

    @Test void actualPlayerMeansKeepFractionsAndAvoidIntSumOverflow() {
        var fractional = EloPolicy.calculateTeams(List.of(0, 1), List.of(0), TEAM_A_WIN);
        assertEquals(0.5, fractional.averageA());
        assertEquals(List.of(16, 17), fractional.ratingsAfterA());
        assertEquals(-0.5, EloPolicy.teamAverage(List.of(-1, 0)));

        var large = List.of(Integer.MAX_VALUE, Integer.MAX_VALUE - 1);
        var result = EloPolicy.calculateTeams(large, large, DRAW);
        assertEquals(2147483646.5, result.averageA());
        assertEquals(large, result.ratingsAfterA());
        assertEquals(-2147483647.5, EloPolicy.teamAverage(List.of(Integer.MIN_VALUE, Integer.MIN_VALUE + 1)));
    }

    @Test void everyTierBoundary() {
        String[] tiers = {"IRON", "BRONZE", "SILVER", "GOLD", "PLATINUM", "EMERALD", "DIAMOND", "MASTER", "GRANDMASTER", "CHALLENGER"};
        for (int i = 0; i < tiers.length; i++) { assertEquals(tiers[i], elo.tier(i * 100)); assertEquals(tiers[i], elo.tier(i * 100 + 99)); }
        assertEquals("IRON", elo.tier(Integer.MIN_VALUE));
        assertEquals("IRON", elo.tier(-1));
        assertEquals("CHALLENGER", elo.tier(10000));
        assertEquals("CHALLENGER", elo.tier(Integer.MAX_VALUE));
    }

    @Test void resetGoldenVectorsUseFloorForBothSignsAndOnlyAcceptRating() {
        int[][] vectors = {{0, 0}, {1, 0}, {101, 50}, {350, 175}, {351, 175},
            {-1, -1}, {-101, -51}, {-351, -176},
            {Integer.MAX_VALUE, 1073741823}, {Integer.MIN_VALUE, -1073741824}};
        for (int[] vector : vectors) {
            assertEquals(vector[1], EloPolicy.resetRating(vector[0]), "rating " + vector[0]);
        }
    }

    @Test void invalidRatingsAndOverflowFailWithoutChangingInputs() {
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculate(invalid, 0, DRAW));
            assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculate(0, invalid, DRAW));
        }
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculate(0, 0, null));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculateTeams(List.of(), List.of(0), DRAW));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculateTeams(List.of(0), List.of(), DRAW));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculateTeams(null, List.of(0), DRAW));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculateTeams(List.of(0), null, DRAW));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.teamAverage(Arrays.asList(0, null)));
        assertThrows(IllegalArgumentException.class, () -> EloPolicy.calculateTeams(List.of(0), Arrays.asList(0, null), DRAW));
        assertThrows(ArithmeticException.class, () -> EloPolicy.applyDelta(Integer.MAX_VALUE, 1));
        assertThrows(ArithmeticException.class, () -> EloPolicy.applyDelta(Integer.MIN_VALUE, -1));

        var ratingsA = new ArrayList<>(List.of(Integer.MIN_VALUE));
        var ratingsB = new ArrayList<>(List.of(Integer.MIN_VALUE));
        assertThrows(ArithmeticException.class, () -> EloPolicy.calculateTeams(ratingsA, ratingsB, TEAM_A_WIN));
        assertEquals(List.of(Integer.MIN_VALUE), ratingsA);
        assertEquals(List.of(Integer.MIN_VALUE), ratingsB);
        assertThrows(ArithmeticException.class,
            () -> EloPolicy.calculateTeams(List.of(Integer.MAX_VALUE), List.of(Integer.MAX_VALUE), TEAM_A_WIN));
    }
}
