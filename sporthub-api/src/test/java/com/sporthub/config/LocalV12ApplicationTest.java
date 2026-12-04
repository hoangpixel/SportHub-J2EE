package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class LocalV12ApplicationTest {
    @Test
    void definerMustMatchApprovedNonrootIdentity() {
        assertTrue(
                MembershipSchemaVerifier.approvedViewDefiner(
                        "v12_manual_migrator@localhost", "v12_manual_migrator@localhost"));
        assertFalse(
                MembershipSchemaVerifier.approvedViewDefiner(
                        "v12_manual_runtime@localhost", "v12_manual_migrator@localhost"));
        assertFalse(
                MembershipSchemaVerifier.approvedViewDefiner("root@localhost", "root@localhost"));
        assertFalse(
                MembershipSchemaVerifier.approvedViewDefiner(
                        "other@localhost", "v12_manual_migrator@localhost"));
    }

    @Test
    void splitPrincipalPassesCompleteMembershipMetadataButUnapprovedDefinerAndDriftReject() {
        var helper = new MembershipIndependentRuntimeTest();
        var sources = MembershipMigrationManifest.load(helper.approved());
        var data = helper.metadataFixture(sources);
        java.util.function.Function<String, java.util.List<java.util.Map<String, Object>>> q =
                sql -> {
                    if (sql.startsWith("SHOW GRANTS"))
                        return java.util.List.of(
                                java.util.Map.of(
                                        "grant",
                                        "GRANT SELECT, INSERT, UPDATE, DELETE, SHOW VIEW ON sporthub_demo_acceptance_2026.* TO 'runtime'@'localhost'"));
                    return helper.metadataQuery(sql, data);
                };
        assertThrows(
                IllegalStateException.class,
                () ->
                        MembershipSchemaVerifier.verifyWorkflowPrefix(
                                q, sources, "sporthub_demo_acceptance_2026", "runtime"));
        assertDoesNotThrow(
                () ->
                        MembershipSchemaVerifier.verifyWorkflowPrefix(
                                q,
                                sources,
                                "sporthub_demo_acceptance_2026",
                                "runtime",
                                "migrator@localhost"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        MembershipSchemaVerifier.verifyWorkflowPrefix(
                                q,
                                sources,
                                "sporthub_demo_acceptance_2026",
                                "runtime",
                                "other@localhost"));
        data.get("triggers").getFirst().put("ACTION_STATEMENT", "BEGIN END");
        assertThrows(
                IllegalStateException.class,
                () ->
                        MembershipSchemaVerifier.verifyWorkflowPrefix(
                                q,
                                sources,
                                "sporthub_demo_acceptance_2026",
                                "runtime",
                                "migrator@localhost"));
    }

    @Test
    void defaultOffAndExactTargetOnly() {
        var e = env();
        assertFalse(LocalV12Application.enabled(new MockEnvironment()));
        assertDoesNotThrow(() -> LocalV12Application.configured(e));
        for (String schema :
                new String[] {
                    "sporthub_dev_rank_v11_acceptance", "sporthub_dev_v12_startup_test"
                }) {
            var wrong =
                    env().withProperty(
                                    "spring.datasource.url",
                                    url().replace(LocalV12Application.SCHEMA, schema));
            assertThrows(IllegalStateException.class, () -> LocalV12Application.configured(wrong));
        }
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV12Application.configured(
                                env().withProperty("spring.datasource.username", "root")));
    }

    @Test
    void noSeedersOrResultActivation() {
        for (String flag :
                new String[] {
                    "app.demo-accounts.enabled",
                    "sporthub.tournament.results.enabled",
                    "sporthub.workflow.v2.enabled"
                })
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalV12Application.configured(env().withProperty(flag, "true")));
    }

    static String url() {
        return "jdbc:mysql://localhost:3306/"
                + LocalV12Application.SCHEMA
                + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true";
    }

    static MockEnvironment env() {
        var e = new MockEnvironment();
        e.setActiveProfiles("dev");
        return e.withProperty(LocalV12Application.ENABLED, "true")
                .withProperty("spring.datasource.url", url())
                .withProperty("spring.datasource.username", "v12_manual_runtime")
                .withProperty("spring.datasource.password", "synthetic-test-only")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("spring.sql.init.mode", "never");
    }
}
