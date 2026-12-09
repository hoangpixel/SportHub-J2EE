package com.sporthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationProfilesIntegrationTest {
    ApplicationContextRunner profile(String name) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues(
                        "spring.config.location=file:src/main/resources/application.properties",
                        "spring.profiles.active=" + name,
                        "DB_URL=jdbc:mysql://localhost:3306/synthetic_only",
                        "DB_USERNAME=synthetic",
                        "DB_PASSWORD=synthetic-only",
                        "JWT_SECRET=synthetic-only");
    }

    void shared(org.springframework.core.env.Environment env) {
        assertEquals("validate", env.getProperty("spring.jpa.hibernate.ddl-auto"));
        assertEquals("never", env.getProperty("spring.sql.init.mode"));
        assertFalse(env.getProperty("spring.liquibase.enabled", Boolean.class, true));
        assertFalse(env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class, true));
        assertTrue(env.getProperty("spring.flyway.clean-disabled", Boolean.class, false));
    }

    @Test
    void devInheritsSharedSafeguardsAndSelectsExactIntegratedLineage() {
        profile("dev")
                .withPropertyValues(
                        "DB_AUTO_MIGRATE_V11=false",
                        "DB_AUTO_MIGRATE_V13=false",
                        "DB_AUTO_MIGRATE_V15=true",
                        "TEAM_RANK_RUNTIME_ENABLED=true",
                        "sporthub.batch.enabled=true")
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            var env = ctx.getEnvironment();
                            shared(env);
                            assertEquals(
                                    "UTC",
                                    env.getProperty(
                                            "spring.jpa.properties.hibernate.jdbc.time_zone"));
                            assertEquals(29, DevelopmentV13Bootstrap.targetVersion(env));
                            var sources = DevelopmentV13Bootstrap.sources(env);
                            assertEquals(29, sources.size());
                            assertEquals(
                                    "V23__shared_spring_batch.sql",
                                    sources.keySet().stream().skip(22).findFirst().orElseThrow());
                            assertEquals(
                                    "V24__booking_payment_voucher_review_payos.sql",
                                    sources.keySet().stream().skip(23).findFirst().orElseThrow());
                            assertEquals(
                                    BookingAttendanceMigration.SCRIPT,
                                    sources.keySet().stream().skip(24).findFirst().orElseThrow());
                            assertEquals(
                                    BookingRefundRequestMigration.SCRIPT,
                                    sources.keySet().stream().skip(27).findFirst().orElseThrow());
                        });
    }

    @Test
    void runtimeCannotInheritV15FromDeveloperEnvironment() {
        profile("runtime")
                .withPropertyValues("DB_AUTO_MIGRATE_V15=true", "DEMO_ACCOUNTS_ENABLED=true")
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            var env = ctx.getEnvironment();
                            shared(env);
                            assertFalse(DevelopmentV13Bootstrap.enabled(env));
                            assertFalse(
                                    env.getProperty("spring.flyway.enabled", Boolean.class, true));
                            assertFalse(
                                    env.getProperty(
                                            "app.demo-accounts.enabled", Boolean.class, true));
                        });
    }

    @Test
    void migrateRetainsExplicitIdentityConsentAndNoDemoSeeding() {
        profile("migrate")
                .withPropertyValues("DB_AUTO_MIGRATE_V15=true")
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            var env = ctx.getEnvironment();
                            shared(env);
                            assertFalse(DevelopmentV13Bootstrap.enabled(env));
                            assertFalse(
                                    env.getProperty(
                                            "sporthub.migration.enabled", Boolean.class, true));
                            assertFalse(
                                    env.getProperty(
                                            "app.demo-accounts.enabled", Boolean.class, true));
                        });
    }

    @Test
    void mysqlTestKeepsIsolatedDatasourceAndNoAutomaticFlyway() {
        profile("mysql-test")
                .withPropertyValues(
                        "MYSQL_TEST_URL=jdbc:mysql://localhost:3306/synthetic_mysql_test",
                        "MYSQL_TEST_USERNAME=synthetic_test",
                        "MYSQL_TEST_PASSWORD=synthetic-only")
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            var env = ctx.getEnvironment();
                            shared(env);
                            assertEquals(
                                    "jdbc:mysql://localhost:3306/synthetic_mysql_test",
                                    env.getProperty("spring.datasource.url"));
                            assertFalse(
                                    env.getProperty("spring.flyway.enabled", Boolean.class, true));
                            assertFalse(
                                    env.getProperty(
                                            "sporthub.mysql-test.enabled", Boolean.class, true));
                        });
    }
}
