package com.sporthub.seeder;

import com.sporthub.config.PortableDevelopmentGuard;
import jakarta.persistence.*;
import jakarta.validation.Validator;
import javax.sql.DataSource;
import java.util.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

@Component
@Profile("dev & !prod & !production")
@Order(4)
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "app.demo-accounts.enabled",
        havingValue = "true")
public final class LocalDemoAccountStartup implements CommandLineRunner {
    private final Environment environment;
    private final DataSource datasource;
    private final PlatformTransactionManager manager;
    private final PasswordEncoder encoder;
    private final Validator validator;
    private final com.sporthub.service.AccountRankInitialization rankInitialization;
    @PersistenceContext private EntityManager em;

    public LocalDemoAccountStartup(
            Environment environment,
            DataSource datasource,
            PlatformTransactionManager manager,
            PasswordEncoder encoder,
            Validator validator,
            com.sporthub.service.AccountRankInitialization rankInitialization) {
        this.environment = environment;
        this.datasource = datasource;
        this.manager = manager;
        this.encoder = encoder;
        this.validator = validator;
        this.rankInitialization = rankInitialization;
    }

    @Override
    public void run(String... args) {
        if (!environment.getProperty("app.demo-accounts.enabled", Boolean.class, false)
                || !PortableDevelopmentGuard.active(environment)) return;
        var target = PortableDevelopmentGuard.configured(environment);
        PortableDevelopmentGuard.connection(environment, datasource, false);
        String server =
                new org.springframework.jdbc.core.JdbcTemplate(datasource)
                        .queryForObject("SELECT @@server_uuid", String.class);
        var approved = new StandardEnvironment();
        approved.getPropertySources()
                .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        approved.getPropertySources()
                .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        approved.setActiveProfiles(
                environment.getActiveProfiles().length == 0
                        ? environment.getDefaultProfiles()
                        : environment.getActiveProfiles());
        String prefix = DevelopmentDemoAccountSeeder.PREFIX;
        var policy =
                Map.<String, Object>of(
                        prefix + "enabled",
                        true,
                        prefix + "dry-run",
                        false,
                        prefix + "consent",
                        DevelopmentDemoAccountSeeder.CONSENT,
                        prefix + "approved-schema",
                        target.schema(),
                        prefix + "approved-server-uuid",
                        server);
        approved.getPropertySources()
                .addLast(
                        new PropertySource<Environment>(
                                "verified-development-startup", environment) {
                            public Object getProperty(String key) {
                                return policy.containsKey(key)
                                        ? policy.get(key)
                                        : source.getProperty(key);
                            }
                        });
        var seeder =
                new DevelopmentDemoAccountSeeder(
                        em, manager, encoder, validator, approved, rankInitialization);
        var result =
                com.sporthub.config.DevelopmentV13Bootstrap.runtime(environment)
                        ? seeder.executeWithRanks(
                                () ->
                                        PortableDevelopmentGuard.verifyV11DemoAccounts(
                                                environment, datasource))
                        : com.sporthub.config.RankDemoMode.enabled(environment)
                                ? seeder.executeAccountsOnly(
                                        () ->
                                                com.sporthub.config.LocalV12Application.verify(
                                                        environment, datasource))
                                : PortableDevelopmentGuard.demoAccountsOnly(environment)
                                        ? seeder.executeAccountsOnly(
                                                () ->
                                                        PortableDevelopmentGuard
                                                                .verifyV11DemoAccounts(
                                                                        environment, datasource))
                                        : seeder.execute();
        if (!"COMMITTED".equals(result.mode()))
            throw new IllegalStateException("Local development accounts were not committed");
    }
}
