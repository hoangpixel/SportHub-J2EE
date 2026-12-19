package com.sporthub.seeder;

import com.sporthub.config.FreshE2eGuard;
import com.sporthub.config.PasswordConfig;
import com.sporthub.entity.*;
import jakarta.persistence.EntityManagerFactory;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.springframework.core.env.*;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

public final class DevelopmentAccountsBootstrap {
    private DevelopmentAccountsBootstrap() {}

    public enum Outcome {
        DISABLED,
        COMPLETED
    }

    interface Session extends AutoCloseable {
        DevelopmentDemoAccountSeeder.Result execute();

        @Override
        void close();
    }

    @FunctionalInterface
    interface Factory {
        Session open(Environment environment);
    }

    public static void main(String[] args) {
        try {
            Outcome outcome =
                    run(args, new StandardEnvironment(), DevelopmentAccountsBootstrap::open);
            System.out.println(
                    outcome == Outcome.COMPLETED
                            ? "ACCOUNTS_ONLY_COMPLETED"
                            : "ACCOUNTS_ONLY_DISABLED");
        } catch (RuntimeException failure) {

            System.err.println("ACCOUNTS_ONLY_REJECTED_NO_SUCCESS_RECEIPT");
            System.exit(2);
        }
    }

    static Outcome run(String[] args, Environment env, Factory factory) {
        Objects.requireNonNull(args);
        Objects.requireNonNull(env);
        Objects.requireNonNull(factory);
        if (args.length == 0) return Outcome.DISABLED;
        if (!Arrays.equals(args, new String[] {"--accounts-only", "--execute-once"}))
            throw rejected();
        String prefix = DevelopmentDemoAccountSeeder.PREFIX;
        if (!env.getProperty(prefix + "enabled", Boolean.class, false)
                || env.getProperty(prefix + "dry-run", Boolean.class, true))
            return Outcome.DISABLED;
        requireApproval(env);
        try (var session = factory.open(env)) {
            var result = session.execute();
            if (!"COMMITTED".equals(result.mode())) throw rejected();
            return Outcome.COMPLETED;
        }
    }

    private static void requireApproval(Environment env) {
        String prefix = DevelopmentDemoAccountSeeder.PREFIX;
        if (!env.acceptsProfiles(Profiles.of("dev & !prod & !production"))
                || !DevelopmentDemoAccountSeeder.CONSENT.equals(
                        env.getProperty(prefix + "consent"))) throw rejected();
        String schema = env.getProperty(prefix + "approved-schema"),
                server = env.getProperty(prefix + "approved-server-uuid");
        if (schema == null
                || !schema.matches("sporthub_demo_[a-z0-9_]{1,48}")
                || server == null
                || !server.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw rejected();
        if (!schema.equals(FreshE2eGuard.authorizedSchema(env.getProperty("spring.datasource.url")))
                || !"validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                || !"true".equals(env.getProperty("spring.flyway.enabled"))) throw rejected();

        for (String key :
                List.of(
                        "sporthub.rank.seasons.enabled",
                        "sporthub.rank.seasons.rollout-approved",
                        "sporthub.team.membership.enabled",
                        "sporthub.team.membership.rollout-approved",
                        "app.demo-accounts.enabled"))
            if (env.getProperty(key, Boolean.class, false)) throw rejected();
    }

    private static Session open(Environment env) {
        requireApproval(env);
        var datasource = new DriverManagerDataSource();
        datasource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        datasource.setUrl(required(env, "spring.datasource.url"));
        datasource.setUsername(required(env, "spring.datasource.username"));
        datasource.setPassword(required(env, "spring.datasource.password"));

        new FreshE2eGuard(datasource, env).verify(true);
        verifyServer(datasource, env);
        var flyway =
                Flyway.configure()
                        .dataSource(datasource)
                        .locations("classpath:db/migration")
                        .cleanDisabled(true)
                        .baselineOnMigrate(false)
                        .createSchemas(false)
                        .outOfOrder(false)
                        .load();
        flyway.validate();
        var applied = flyway.info().applied();
        if (applied.length != 4) throw rejected();
        for (int i = 0; i < 4; i++)
            if (applied[i].getVersion() == null
                    || !Integer.toString(i + 1).equals(applied[i].getVersion().toString())
                    || applied[i].getState() != MigrationState.SUCCESS) throw rejected();
        var factory = new LocalContainerEntityManagerFactoryBean();
        ValidatorFactory validator = null;
        try {
            factory.setDataSource(datasource);
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());

            factory.setManagedTypes(
                    PersistenceManagedTypes.of(
                            User.class.getName(),
                            UserProfile.class.getName(),
                            UserRole.class.getName(),
                            Role.class.getName(),
                            RolePermission.class.getName(),
                            Permission.class.getName(),
                            Sport.class.getName(),
                            UserSportRank.class.getName()));
            factory.setJpaPropertyMap(
                    Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.show_sql", "false"));
            factory.afterPropertiesSet();
            EntityManagerFactory emf = Objects.requireNonNull(factory.getObject());
            validator = Validation.buildDefaultValidatorFactory();
            var validation = validator;
            var manager = new JpaTransactionManager(emf);
            manager.setDataSource(datasource);
            var seeder =
                    new DevelopmentDemoAccountSeeder(
                            SharedEntityManagerCreator.createSharedEntityManager(emf),
                            manager,
                            new PasswordConfig().passwordEncoder(),
                            validation.getValidator(),
                            env);
            return new Session() {
                public DevelopmentDemoAccountSeeder.Result execute() {
                    return seeder.execute();
                }

                public void close() {
                    try {
                        factory.destroy();
                    } finally {
                        validation.close();
                    }
                }
            };
        } catch (RuntimeException failure) {
            try {
                factory.destroy();
            } finally {
                if (validator != null) validator.close();
            }
            throw failure;
        }
    }

    private static void verifyServer(javax.sql.DataSource datasource, Environment env) {
        String prefix = DevelopmentDemoAccountSeeder.PREFIX;
        try (var connection = datasource.getConnection();
                var statement = connection.createStatement();
                var rows = statement.executeQuery("SELECT DATABASE(),@@server_uuid")) {
            if (!rows.next()
                    || !env.getProperty(prefix + "approved-schema").equals(rows.getString(1))
                    || !env.getProperty(prefix + "approved-server-uuid").equals(rows.getString(2))
                    || rows.next()) throw rejected();
        } catch (SQLException failure) {
            throw rejected();
        }
    }

    private static String required(Environment env, String key) {
        String value = env.getProperty(key);
        if (value == null || value.isBlank()) throw rejected();
        return value;
    }

    private static IllegalStateException rejected() {
        return new IllegalStateException("ACCOUNTS_ONLY_BOOTSTRAP_NOT_APPROVED");
    }
}
