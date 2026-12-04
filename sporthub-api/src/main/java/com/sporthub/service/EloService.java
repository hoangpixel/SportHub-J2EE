package com.sporthub.service;

import org.springframework.stereotype.Service;

@Service
public class EloService {
    private static final String[] TIERS = {
        "IRON",
        "BRONZE",
        "SILVER",
        "GOLD",
        "PLATINUM",
        "EMERALD",
        "DIAMOND",
        "MASTER",
        "GRANDMASTER",
        "CHALLENGER"
    };

    public int delta(double ownAverage, double opponentAverage, boolean won) {
        return delta(ownAverage, opponentAverage, won ? 1.0 : 0.0);
    }

    public int delta(double ownAverage, double opponentAverage, double score) {
        double expected = 1.0 / (1.0 + Math.pow(10, (opponentAverage - ownAverage) / 400.0));
        return (int) Math.round(32 * (score - expected));
    }

    public String tier(int points) {
        return TIERS[Math.min(Math.max(points, 0) / 100, TIERS.length - 1)];
    }
}
