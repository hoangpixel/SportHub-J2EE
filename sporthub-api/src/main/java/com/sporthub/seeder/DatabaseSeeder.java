package com.sporthub.seeder;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@org.springframework.context.annotation.Profile({"dev", "local-e2e"})
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.development.v12-startup-test",
        havingValue = "false",
        matchIfMissing = true)
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "${sporthub.seed.enabled:false}")
@org.springframework.context.annotation.Conditional(LocalV12SeederDisabled.class)
@Order(1)
@RequiredArgsConstructor
public class DatabaseSeeder implements CommandLineRunner {
    private final com.sporthub.config.FreshE2eGuard freshE2eGuard;

    private final RoleSeeder roleSeeder;
    private final PermissionSeeder permissionSeeder;
    private final DevelopmentSeeder developmentSeeder;

    @Override
    @Transactional
    public void run(String... args) {
        freshE2eGuard.verify(true);

        var newlyCreatedRoles = roleSeeder.seedMissing();

        permissionSeeder.seed(newlyCreatedRoles);

        developmentSeeder.seed();
    }
}
