package com.sporthub.security;

import com.sporthub.constant.Permissions;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdminCatalogAuditTest {
    @Test
    void exactCatalogEffectiveAndBootstrapDifferenceRemainsExplicit() {
        assertEquals(48, Permissions.CATALOG.size());
        assertEquals(46, Permissions.ADMIN_EFFECTIVE.size());
        assertEquals(45, Permissions.ALL.size());
        assertEquals(48, new HashSet<>(Permissions.CATALOG).size());
        var persistedBootstrapGap = new TreeSet<>(Permissions.CATALOG);
        persistedBootstrapGap.removeAll(Permissions.ALL);
        assertEquals(
                Set.of("VIEW_USER_SPORT_RANKS", "MANAGE_RANK_SEASONS", "FINALIZE_RANK_SEASONS"),
                persistedBootstrapGap);
        var effectiveGap = new TreeSet<>(Permissions.CATALOG);
        effectiveGap.removeAll(Permissions.ADMIN_EFFECTIVE);
        assertEquals(Set.of("VIEW_USER_SPORT_RANKS", "REFUND_PAYMENT"), effectiveGap);
    }

    @Test
    void tournamentAndMatchRightsAlreadyInLegacyBootstrapAndNoNewFairPlayPermission() {
        assertTrue(
                Permissions.ALL.containsAll(
                        List.of(
                                Permissions.VIEW_TOURNAMENTS,
                                Permissions.REGISTER_TOURNAMENT,
                                Permissions.MANAGE_TOURNAMENTS,
                                Permissions.VIEW_MATCHES,
                                Permissions.MANAGE_MATCHES)));
        assertFalse(Permissions.CATALOG.stream().anyMatch(c -> c.contains("FAIR_PLAY")));
    }
}
