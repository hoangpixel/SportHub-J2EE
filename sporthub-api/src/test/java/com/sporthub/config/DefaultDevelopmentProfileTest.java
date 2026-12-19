package com.sporthub.config;

import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultDevelopmentProfileTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class ProfileProbe {
        @Bean
        @Profile({"dev", "local-e2e"})
        String developmentSeederProbe() {
            return "dev-only";
        }
    }

    ApplicationContextRunner context(String active) {
        return new ApplicationContextRunner()
                .withInitializer(
                        ctx -> {
                            ctx.getEnvironment()
                                    .getPropertySources()
                                    .addFirst(
                                            new SystemEnvironmentPropertySource(
                                                    "synthetic-owner-environment",
                                                    active == null
                                                            ? Map.of()
                                                            : Map.of(
                                                                    "SPRING_PROFILES_ACTIVE",
                                                                    active)));
                            new ConfigDataApplicationContextInitializer().initialize(ctx);
                        })
                .withUserConfiguration(ProfileProbe.class)
                .withPropertyValues(
                        "spring.config.location=file:src/main/resources/application.properties",
                        "spring.datasource.url=jdbc:mysql://localhost:3306/sporthub_dev_profile",
                        "spring.jpa.hibernate.ddl-auto=validate",
                        "spring.flyway.enabled=true",
                        "spring.datasource.username=ci_runtime",
                        "spring.datasource.password=synthetic-only");
    }

    @Test
    void defaultDevActivatesProfileAndAllowsSeedGuardWithoutExplicitActiveProfile() {
        context(null)
                .run(
                        ctx -> {
                            assertNull(ctx.getStartupFailure());
                            assertTrue(ctx.containsBean("developmentSeederProbe"));
                            var env = ctx.getEnvironment();
                            assertTrue(env.matchesProfiles("dev"));
                            var ds =
                                    new DatabaseMigrationGuardTest()
                                            .database(
                                                    "jdbc:mysql://localhost:3306/sporthub_dev_profile",
                                                    "sporthub_dev_profile");
                            assertDoesNotThrow(() -> new FreshE2eGuard(ds, env).verify(true));
                        });
    }

    @Test
    void explicitProductionEnvironmentSuppressesDefaultDevAndBlocksMigrationAndSeed() {
        for (String active : new String[] {"prod", "production"})
            context(active)
                    .run(
                            ctx -> {
                                assertNull(ctx.getStartupFailure());
                                assertFalse(ctx.containsBean("developmentSeederProbe"));
                                assertFalse(ctx.getEnvironment().matchesProfiles("dev"));
                                var ds = mock(DataSource.class);
                                var guard = new FreshE2eGuard(ds, ctx.getEnvironment());
                                assertThrows(IllegalStateException.class, guard::verify);
                                assertThrows(IllegalStateException.class, () -> guard.verify(true));
                                verifyNoInteractions(ds);
                            });
    }

    @Test
    void productionOptInStillCannotActivateDevelopmentSeeder() {
        context("production")
                .withPropertyValues("app.migration.production-enabled=true")
                .run(
                        ctx -> {
                            assertFalse(ctx.containsBean("developmentSeederProbe"));
                            var ds = mock(DataSource.class);
                            assertThrows(
                                    IllegalStateException.class,
                                    () -> new FreshE2eGuard(ds, ctx.getEnvironment()).verify(true));
                            verifyNoInteractions(ds);
                        });
    }
}
