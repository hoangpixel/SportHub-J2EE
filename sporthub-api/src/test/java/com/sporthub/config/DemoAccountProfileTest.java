package com.sporthub.config;

import com.sporthub.seeder.DemoAccountSeeder;
import com.sporthub.seeder.LocalDemoAccountStartup;
import com.sporthub.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoAccountProfileTest {
    ApplicationContextRunner context(String profile) {
        return new ApplicationContextRunner()
                .withUserConfiguration(LocalDemoAccountStartup.class)
                .withPropertyValues("spring.profiles.active=" + profile)
                .withBean(
                        com.sporthub.service.AccountRankInitialization.class,
                        () -> mock(com.sporthub.service.AccountRankInitialization.class))
                .withBean(FreshE2eGuard.class, () -> mock(FreshE2eGuard.class))
                .withBean(javax.sql.DataSource.class, () -> mock(javax.sql.DataSource.class))
                .withBean(
                        org.springframework.transaction.PlatformTransactionManager.class,
                        () ->
                                mock(
                                        org.springframework.transaction.PlatformTransactionManager
                                                .class))
                .withBean(
                        jakarta.validation.Validator.class,
                        () -> mock(jakarta.validation.Validator.class))
                .withBean(
                        jakarta.persistence.EntityManagerFactory.class,
                        () -> {
                            var factory = mock(jakarta.persistence.EntityManagerFactory.class);
                            when(factory.getProperties()).thenReturn(java.util.Map.of());
                            return factory;
                        })
                .withBean(RoleRepository.class, () -> mock(RoleRepository.class))
                .withBean(UserRoleRepository.class, () -> mock(UserRoleRepository.class))
                .withBean(PasswordEncoder.class, () -> mock(PasswordEncoder.class));
    }

    @Test
    void demoOffByDefault() {
        context("dev")
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertFalse(c.containsBean("localDemoAccountStartup"));
                        });
    }

    @Test
    void enabledOnlyInDev() {
        context("dev")
                .withPropertyValues("app.demo-accounts.enabled=true")
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.containsBean("localDemoAccountStartup"));
                        });
    }

    @Test
    void productionOrMixedProfilesNeverCreateDemoSeeder() {
        for (String profile :
                new String[] {"prod", "production", "dev,prod", "dev,production", "local-e2e"})
            context(profile)
                    .withPropertyValues(
                            "app.demo-accounts.enabled=true",
                            "DEMO_DEFAULT_PASSWORD=" + java.util.UUID.randomUUID() + "Aa!")
                    .run(
                            c -> {
                                assertNull(c.getStartupFailure());
                                assertFalse(c.containsBean("localDemoAccountStartup"));
                                verifyNoInteractions(c.getBean(javax.sql.DataSource.class));
                            });
    }

    @Test
    void dockerDevelopmentIsExplicitAndProductionUsesTheGuardedRuntimeProfile() throws Exception {
        var yaml = new org.yaml.snakeyaml.Yaml();
        java.util.Map<?, ?> compose =
                yaml.load(
                        java.nio.file.Files.readString(
                                java.nio.file.Path.of("docker-compose.yml")));
        var services = (java.util.Map<?, ?>) compose.get("services");
        for (String service : new String[] {"mysql", "backend"}) {
            var config = (java.util.Map<?, ?>) services.get(service);
            assertEquals(java.util.List.of("dev"), config.get("profiles"));
        }
        var backend = (java.util.Map<?, ?>) services.get("backend");
        var environment = (java.util.Map<?, ?>) backend.get("environment");
        assertEquals("dev", environment.get("SPRING_PROFILES_ACTIVE"));
        var dockerfile = java.nio.file.Files.readString(java.nio.file.Path.of("Dockerfile"));
        assertTrue(dockerfile.contains("ENV SPRING_PROFILES_ACTIVE=runtime"));
        assertTrue(dockerfile.contains("USER 10001:10001"));
        var production =
                (java.util.Map<?, ?>)
                        yaml.load(
                                java.nio.file.Files.readString(
                                        java.nio.file.Path.of("compose.production.yaml")));
        var productionServices = (java.util.Map<?, ?>) production.get("services");
        var mysql = (java.util.Map<?, ?>) productionServices.get("mysql");
        var runtime = (java.util.Map<?, ?>) productionServices.get("backend");
        assertFalse(mysql.containsKey("ports"));
        assertEquals(
                "runtime",
                ((java.util.Map<?, ?>) runtime.get("environment")).get("SPRING_PROFILES_ACTIVE"));
        assertTrue(
                ((java.util.List<?>) runtime.get("ports"))
                        .stream().allMatch(port -> port.toString().startsWith("127.0.0.1:")));
    }

    @Test
    void componentScanSelectsOnlyTheTwentyThreeAccountRunner() {
        var env =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("app.demo-accounts.enabled", "true");
        env.setActiveProfiles("dev");
        var scanner =
                new org.springframework.context.annotation
                        .ClassPathScanningCandidateComponentProvider(true, env);
        var names =
                scanner.findCandidateComponents("com.sporthub.seeder").stream()
                        .map(
                                org.springframework.beans.factory.config.BeanDefinition
                                        ::getBeanClassName)
                        .toList();
        assertTrue(names.contains(LocalDemoAccountStartup.class.getName()));
        assertFalse(names.contains(DemoAccountSeeder.class.getName()));
    }
}
