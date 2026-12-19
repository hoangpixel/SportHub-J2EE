package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class EloServiceTest {
    final EloService elo = new EloService();

    @Test
    void documentedTeamAverages() {
        assertEquals(16, elo.delta(200, 200, true));
        assertEquals(-16, elo.delta(200, 200, false));
        assertEquals(25, elo.delta(200, 420, true));
        assertEquals(-25, elo.delta(420, 200, false));
        assertEquals(-7, elo.delta(200, 420, false));
        assertEquals(7, elo.delta(420, 200, true));
    }

    @Test
    void everyTierBoundary() {
        String[] tiers = {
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
        for (int i = 0; i < tiers.length; i++) {
            assertEquals(tiers[i], elo.tier(i * 100));
            assertEquals(tiers[i], elo.tier(i * 100 + 99));
        }
        assertEquals("CHALLENGER", elo.tier(10000));
    }
}
