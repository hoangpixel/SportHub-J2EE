package com.sporthub.seeder;

import com.sporthub.entity.*;
import jakarta.persistence.*;
import jakarta.validation.Validator;
import java.util.*;
import org.hibernate.Session;
import org.springframework.core.env.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

public final class DevelopmentDemoAccountSeeder {
    public static final String PREFIX = "sporthub.development-demo.";
    public static final String CONSENT = "CREATE_DEVELOPMENT_DEMO_ACCOUNTS";

    public record Result(String mode, List<String> created, List<String> skipped) {
        public Result {
            created = List.copyOf(created);
            skipped = List.copyOf(skipped);
        }
    }

    private final EntityManager em;
    private final PlatformTransactionManager manager;
    private final PasswordEncoder encoder;
    private final Validator validator;
    private final Environment env;
    private final com.sporthub.service.AccountRankInitialization rankInitialization;

    public DevelopmentDemoAccountSeeder(
            EntityManager em,
            PlatformTransactionManager manager,
            PasswordEncoder encoder,
            Validator validator,
            Environment env) {
        this(
                em,
                manager,
                encoder,
                validator,
                env,
                new com.sporthub.service.AccountRankInitialization(em));
    }

    public DevelopmentDemoAccountSeeder(
            EntityManager em,
            PlatformTransactionManager manager,
            PasswordEncoder encoder,
            Validator validator,
            Environment env,
            com.sporthub.service.AccountRankInitialization rankInitialization) {
        this.rankInitialization = Objects.requireNonNull(rankInitialization);
        this.em = Objects.requireNonNull(em);
        this.manager = Objects.requireNonNull(manager);
        this.encoder = Objects.requireNonNull(encoder);
        this.validator = Objects.requireNonNull(validator);
        this.env = Objects.requireNonNull(env);
    }

    public Result execute() {
        return execute(true, () -> {});
    }

    Result executeAccountsOnly(Runnable verifyInstalledSchema) {
        return execute(false, Objects.requireNonNull(verifyInstalledSchema));
    }

    Result executeWithRanks(Runnable verifyInstalledSchema) {
        return execute(true, Objects.requireNonNull(verifyInstalledSchema));
    }

    private Result execute(boolean initializeRanks, Runnable verifyInstalledSchema) {

        if (!env.getProperty(PREFIX + "enabled", Boolean.class, false)
                || env.getProperty(PREFIX + "dry-run", Boolean.class, true))
            return new Result("DISABLED_NO_DATABASE_ACCESS", List.of(), List.of());
        if (!env.acceptsProfiles(Profiles.of("dev & !prod & !production"))
                || !CONSENT.equals(env.getProperty(PREFIX + "consent"))) throw blocked();
        String schema = env.getProperty(PREFIX + "approved-schema"),
                server = env.getProperty(PREFIX + "approved-server-uuid");
        if (schema == null
                || !(com.sporthub.config.DevelopmentV13Bootstrap.enabled(env)
                                && com.sporthub.config.DevelopmentV13Bootstrap.validSchema(schema)
                        || schema.matches("sporthub_dev_[a-z0-9][a-z0-9_]{0,40}")
                        || com.sporthub.config.RankDemoMode.enabled(env)
                                && com.sporthub.config.RankDemoMode.SCHEMA.equals(schema))
                || server == null
                || !server.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw blocked();
        if (!schema.equals(com.sporthub.config.PortableDevelopmentGuard.configured(env).schema()))
            throw blocked();
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw blocked();
        var tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        return tx.execute(
                status -> {
                    if (!status.isNewTransaction() || em.unwrap(Session.class).isDirty())
                        throw blocked();
                    var identity =
                            em.createNativeQuery("SELECT DATABASE(),@@server_uuid").getResultList();
                    if (identity.size() != 1
                            || !(identity.getFirst() instanceof Object[] row)
                            || row.length != 2
                            || !schema.equals(row[0])
                            || !server.equals(row[1])) throw blocked();
                    verifyInstalledSchema.run();
                    var rankScope = initializeRanks ? rankInitialization.prepare() : null;
                    var specs = DevelopmentDemoAccounts.accounts();
                    var roles =
                            em.createQuery(
                                            "select r from Role r where lower(r.name) in :roles order by r.id",
                                            Role.class)
                                    .setParameter(
                                            "roles", List.of("user", "admin", "owner", "staff"))
                                    .setLockMode(LockModeType.PESSIMISTIC_READ)
                                    .getResultList();
                    var existing =
                            em.createQuery(
                                            "select u from User u where lower(u.username) in :names or lower(u.email) in :emails order by u.id",
                                            User.class)
                                    .setParameter(
                                            "names",
                                            specs.stream()
                                                    .map(
                                                            DevelopmentDemoAccounts.Specification
                                                                    ::username)
                                                    .toList())
                                    .setParameter(
                                            "emails",
                                            specs.stream()
                                                    .map(
                                                            DevelopmentDemoAccounts.Specification
                                                                    ::email)
                                                    .toList())
                                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                    .getResultList();
                    var plans =
                            DevelopmentDemoAccounts.buildMissing(
                                    existing,
                                    roles,
                                    env.getProperty(PREFIX + "shared-password"),
                                    encoder,
                                    validator);
                    var created = new ArrayList<String>();
                    var initialized = new ArrayList<User>(existing);
                    for (var plan : plans) {
                        var u = plan.user();
                        em.persist(u);
                        em.flush();
                        if (u.getId() == null || u.getId() <= 0)
                            throw new IllegalStateException(
                                    "DEVELOPMENT_DEMO_GENERATED_ID_REQUIRED");
                        var link = new UserRole();
                        link.setId(new UserRoleId(u.getId(), plan.role().getId()));
                        link.setUser(u);
                        link.setRole(plan.role());
                        em.persist(link);
                        u.getUserRoles().add(link);
                        created.add(u.getUsername());
                        initialized.add(u);
                    }
                    if (initializeRanks)
                        initialized.stream()
                                .filter(DevelopmentDemoAccounts::initializesRank)
                                .sorted(Comparator.comparing(User::getId))
                                .forEach(rankScope::initialize);
                    em.flush();
                    return new Result(
                            "COMMITTED",
                            created,
                            specs.stream()
                                    .map(DevelopmentDemoAccounts.Specification::username)
                                    .filter(n -> !created.contains(n))
                                    .toList());
                });
    }

    private static IllegalStateException blocked() {
        return new IllegalStateException("DEVELOPMENT_DEMO_EXECUTION_NOT_APPROVED");
    }
}
