package com.sporthub.config;

import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class SafeFlywayConfiguration {
    @Bean
    public FlywayMigrationStrategy safeMigrationStrategy(FreshE2eGuard guard, DataSource dataSource, Environment env) {
        return flyway -> {
            var config = flyway.getConfiguration();
            if (config.getDataSource() != dataSource || !config.isCleanDisabled()
                    || config.isBaselineOnMigrate() || config.isCreateSchemas()
                    || config.getSchemas().length != 0
                    || config.getDefaultSchema() != null
                    || !"flyway_schema_history".equals(config.getTable())
                    || env.containsProperty("spring.flyway.url")
                    || env.containsProperty("spring.flyway.user")
                    || env.containsProperty("spring.flyway.password")
                    || env.containsProperty("spring.flyway.init-sqls")
                    || env.getProperty("spring.flyway.skip-executing-migrations", Boolean.class, false))
                throw new IllegalStateException("Flyway must share JPA datasource; clean/baseline/schema creation forbidden.");
            guard.verify();
            // Flyway refuses non-empty schemas without history: no automatic legacy adoption.
            flyway.migrate();
        };
    }
}
