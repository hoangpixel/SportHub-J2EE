package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class RankTerminalSourceTest {
    @Test
    void parkedSourceHasExactIdentityAndCompleteTerminalInventory() throws Exception {
        byte[] bytes = RankTerminalSchemaVerifier.source();
        assertEquals(RankTerminalSchemaVerifier.SHA, MembershipMigrationManifest.sha(bytes));
        var expected =
                TournamentUnrankedSchemaVerifier.model(
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT));
        var model =
                RankTerminalSchemaVerifier.extend(
                        expected, new String(bytes, StandardCharsets.UTF_8));
        assertEquals(
                Set.of(
                        "user_season_rank_results",
                        "rank_season_finalization_audits",
                        "rank_season_void_audits"),
                model.tables.entrySet().stream()
                        .filter(e -> e.getValue().exact)
                        .map(Map.Entry::getKey)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(6, model.triggers.size());
        assertEquals(
                6,
                model.triggers.stream().map(WorkflowSchemaModel.Trigger::name).distinct().count());
        for (String table :
                List.of(
                        "user_season_rank_results",
                        "rank_season_finalization_audits",
                        "rank_season_void_audits"))
            assertEquals(
                    Set.of("UPDATE", "DELETE"),
                    model.triggers.stream()
                            .filter(t -> t.table().equals(table))
                            .map(WorkflowSchemaModel.Trigger::event)
                            .collect(java.util.stream.Collectors.toSet()));
        assertTrue(
                model.tables
                        .get("user_season_rank_results")
                        .checks
                        .containsKey("ck_season_result_reset"));
    }

    @Test
    void normalMigrationDiscoveryStillContainsOnlyTwelve() {
        var sources = RuntimeMigrationSelection.repositorySources();
        assertEquals(12, sources.size());
        assertFalse(sources.containsKey(RankTerminalSchemaVerifier.SCRIPT));
    }

    @Test
    void forwardVerificationIsOffByDefaultAndRequiresDemo() {
        var env = new MockEnvironment();
        assertFalse(RankTerminalSchemaVerifier.enabled(env));
        env.setProperty(RankTerminalSchemaVerifier.ENABLED, "true");
        assertThrows(IllegalStateException.class, () -> RankTerminalSchemaVerifier.enabled(env));
    }
}
