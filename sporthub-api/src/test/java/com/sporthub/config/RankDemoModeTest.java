package com.sporthub.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RankDemoModeTest {
    org.springframework.mock.env.MockEnvironment env(boolean install) {
        var e =
                LocalV12ApplicationTest.env()
                        .withProperty(LocalV12Application.ENABLED, "false")
                        .withProperty(RankDemoMode.ENABLED, "true")
                        .withProperty(
                                "sporthub.development.rank-demo-install", String.valueOf(install))
                        .withProperty(
                                "spring.datasource.username",
                                install ? "rank_demo_migrator" : "rank_demo_runtime")
                        .withProperty(
                                "spring.datasource.url",
                                LocalV12ApplicationTest.url()
                                        .replace(LocalV12Application.SCHEMA, RankDemoMode.SCHEMA));
        return e;
    }

    @Test
    void exactTargetAndPrincipalOnly() {
        assertDoesNotThrow(() -> LocalV12Application.configured(env(false)));
        assertDoesNotThrow(() -> LocalV12Application.configured(env(true)));
        for (String schema :
                new String[] {
                    LocalV12Application.SCHEMA,
                    "sporthub_dev_rank_v11_acceptance",
                    "sporthub_dev_v12_startup_test"
                })
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            LocalV12Application.configured(
                                    env(false)
                                            .withProperty(
                                                    "spring.datasource.url",
                                                    LocalV12ApplicationTest.url()
                                                            .replace(
                                                                    LocalV12Application.SCHEMA,
                                                                    schema))));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV12Application.configured(
                                env(false).withProperty("spring.datasource.username", "root")));
    }

    @Test
    void installCannotEnableWritersOrSeeders() {
        for (String flag :
                new String[] {
                    "app.demo-accounts.enabled",
                    "sporthub.team.membership.enabled",
                    LocalV11WorkflowConfiguration.ENABLED
                })
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalV12Application.configured(env(true).withProperty(flag, "true")));
    }

    @Test
    void exactTwelveSelectionAndCallbackAreGuarded() {
        for (boolean install : new boolean[] {false, true}) {
            var e = env(install);
            var c = org.flywaydb.core.Flyway.configure();
            RuntimeMigrationSelection.customize(e, c);
            RuntimeMigrationSelection.requireSelection(e, c);
            assertEquals(
                    12, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
            assertEquals(install ? 1 : 0, c.getCallbacks().length);
        }
    }
}
