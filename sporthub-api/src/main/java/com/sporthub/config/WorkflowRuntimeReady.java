package com.sporthub.config;

import jakarta.persistence.EntityManager;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

public final class WorkflowRuntimeReady {
    private final EntityManager em;
    private final Map<String, byte[]> sources;
    private final TournamentStartSchemaVerifier.Ready startReady;
    private final TournamentResultSchemaVerifier.Target localTarget;
    private final PlatformTransactionManager localManager;
    private final DataSource localDataSource;

    private WorkflowRuntimeReady(
            EntityManager em,
            Map<String, byte[]> sources,
            TournamentStartSchemaVerifier.Ready startReady) {
        this(em, sources, startReady, null, null, null);
    }

    private WorkflowRuntimeReady(
            EntityManager em,
            Map<String, byte[]> sources,
            TournamentStartSchemaVerifier.Ready startReady,
            TournamentResultSchemaVerifier.Target localTarget,
            PlatformTransactionManager localManager,
            DataSource localDataSource) {
        this.em = em;
        this.sources = sources;
        this.startReady = startReady;
        this.localTarget = localTarget;
        this.localManager = localManager;
        this.localDataSource = localDataSource;
    }

    public static void approval(Environment env) {
        if (!env.getProperty("sporthub.workflow.v2.enabled", Boolean.class, false)
                || !env.getProperty("sporthub.workflow.v2.rollout-approved", Boolean.class, false)
                || !SeasonRegistrationCandidate.V8_SHA.equals(
                        env.getProperty("sporthub.workflow.v2.approved-v8-sha256"))
                || !SeasonRegistrationCandidate.V9_SHA.equals(
                        env.getProperty("sporthub.workflow.v2.approved-v9-sha256")))
            throw new IllegalStateException("EXPLICIT_V2_ROLLOUT_APPROVAL_REQUIRED");
        if (!PortableDevelopmentGuard.active(env)
                || env.getProperty("sporthub.rank.seasons.enabled", Boolean.class, false)
                || env.getProperty("sporthub.team.membership.enabled", Boolean.class, false))
            throw new IllegalStateException("EXCLUSIVE_V2_DEVELOPMENT_COMPOSITION_REQUIRED");
        PortableDevelopmentGuard.configured(env);
    }

    public static Map<String, byte[]> sources(Path directory) {
        try {
            var root = directory.toRealPath();
            if (!Files.isDirectory(root)) throw new IllegalStateException();
            var result = new TreeMap<String, byte[]>();
            SeasonCompatibilityCandidate.baseline()
                    .forEach((k, v) -> result.put(k, v.getBytes(StandardCharsets.UTF_8)));
            for (String script :
                    List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9)) {
                Path file =
                        root.resolve(script.replace(".sql", ".READY-FOR-REVIEW.sql")).toRealPath();
                if (!file.getParent().equals(root)) throw new IllegalStateException();
                result.put(script, Files.readAllBytes(file));
            }
            SeasonRegistrationCandidate.inventory(result);
            return Collections.unmodifiableMap(result);
        } catch (Exception failure) {
            throw new IllegalStateException("V2_APPROVED_SOURCE_INVENTORY_REQUIRED");
        }
    }

    public static WorkflowRuntimeReady verify(
            Environment env, EntityManager em, PlatformTransactionManager manager, DataSource ds) {
        approval(env);
        WorkflowSchemaVerifier.unit(em, manager, ds);
        var sources =
                sources(
                        Path.of(
                                env.getRequiredProperty(
                                        "sporthub.workflow.v2.candidate-directory")));
        PortableDevelopmentGuard.connection(env, ds, false);
        TournamentStartSchemaVerifier.Ready extension = null;
        if (env.getProperty("sporthub.tournament.start.rollout-approved", Boolean.class, false))
            extension =
                    TournamentStartSchemaVerifier.verifyUnit(
                            env,
                            em,
                            (org.springframework.orm.jpa.JpaTransactionManager) manager,
                            ds,
                            sources);
        else
            WorkflowSchemaVerifier.verify(
                    new JdbcTemplate(ds)::queryForList,
                    sources,
                    PortableDevelopmentGuard.configured(env).schema(),
                    env.getRequiredProperty("spring.datasource.username"));
        return new WorkflowRuntimeReady(em, sources, extension);
    }

    public TournamentStartSchemaVerifier.Ready startReady() {
        return startReady;
    }

    public static WorkflowRuntimeReady verifyLocalV11(
            Environment env, EntityManager em, PlatformTransactionManager manager, DataSource ds) {
        LocalV11WorkflowConfiguration.approval(env);
        WorkflowSchemaVerifier.unit(em, manager, ds);
        var target =
                CloudRuntime.active(env)
                        ? CloudRuntime.configured(env)
                        : DevelopmentV13Bootstrap.runtime(env)
                                ? DevelopmentV13Bootstrap.runtimeTarget(env, ds)
                                : LocalV12Application.enabled(env)
                                        ? LocalV12Application.target(env)
                                        : DevelopmentAutoMigration.identity(
                                                env, ds, new JdbcTemplate(ds));
        if (!CloudRuntime.team(env)
                && !LocalV11WorkflowConfiguration.SERVER_UUID.equals(target.uuid()))
            throw new IllegalStateException("LOCAL_V11_WORKFLOW_SERVER_MISMATCH");
        verifyLocalUnit(
                env, em, (org.springframework.orm.jpa.JpaTransactionManager) manager, ds, target);
        return new WorkflowRuntimeReady(
                em, RuntimeMigrationSelection.sources(), null, target, manager, ds);
    }

    public void recheckLocalV11Unit(
            Environment env,
            EntityManager candidate,
            PlatformTransactionManager manager,
            DataSource ds) {
        requireUnit(candidate);
        LocalV11WorkflowConfiguration.approval(env);
        if (localTarget == null || manager != localManager || ds != localDataSource)
            throw new IllegalStateException("LOCAL_V11_WORKFLOW_CAPABILITY_UNIT_CHANGED");
        WorkflowSchemaVerifier.unit(candidate, manager, ds);
        verifyLocalUnit(
                env,
                candidate,
                (org.springframework.orm.jpa.JpaTransactionManager) manager,
                ds,
                localTarget);
    }

    private static void verifyLocalUnit(
            Environment env,
            EntityManager em,
            org.springframework.orm.jpa.JpaTransactionManager manager,
            DataSource ds,
            TournamentResultSchemaVerifier.Target target) {
        if (CloudRuntime.team(env) || LocalV12Application.enabled(env))
            TournamentResultSchemaVerifier.production(
                    em,
                    manager,
                    ds,
                    target,
                    q ->
                            RankTerminalSchemaVerifier.verifySelected(
                                    env,
                                    q,
                                    RuntimeMigrationSelection.sources(),
                                    RuntimeMigrationSelection.repositorySources()
                                            .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                                    target));
        else TournamentResultSchemaVerifier.verifyLocalWorkflowUnit(env, em, manager, ds, target);
    }

    public void requireUnit(EntityManager candidate) {
        if (candidate != em) throw new IllegalStateException("V2_PERSISTENCE_PROXY_CHANGED");
    }

    public TournamentStartReadiness localStartReady(
            Environment env,
            EntityManager candidate,
            PlatformTransactionManager manager,
            DataSource ds) {
        LocalV11TournamentStartConfiguration.approval(env);
        recheckLocalV11Unit(env, candidate, manager, ds);
        return new LocalStartReady(
                this,
                env,
                candidate,
                (org.springframework.orm.jpa.JpaTransactionManager) manager,
                ds);
    }

    static final class LocalStartReady implements TournamentStartReadiness {
        private final WorkflowRuntimeReady owner;
        private final Environment env;
        private final EntityManager em;
        private final org.springframework.orm.jpa.JpaTransactionManager manager;
        private final DataSource ds;

        private LocalStartReady(
                WorkflowRuntimeReady owner,
                Environment env,
                EntityManager em,
                org.springframework.orm.jpa.JpaTransactionManager manager,
                DataSource ds) {
            this.owner = owner;
            this.env = env;
            this.em = em;
            this.manager = manager;
            this.ds = ds;
        }

        public void requireUnit(
                EntityManager actual, org.springframework.orm.jpa.JpaTransactionManager tx) {
            if (actual != em || tx != manager || tx.getDataSource() != ds)
                throw new IllegalStateException("LOCAL_V11_START_UNIT_CHANGED");
            owner.requireUnit(actual);
            WorkflowSchemaVerifier.unit(actual, tx, ds);
        }

        public void recheck() {
            LocalV11TournamentStartConfiguration.approval(env);
            requireUnit(em, manager);
            owner.recheckLocalV11Unit(env, em, manager, ds);
        }
    }

    public Map<String, byte[]> sources() {
        var copy = new TreeMap<String, byte[]>();
        sources.forEach((k, v) -> copy.put(k, v.clone()));
        return Collections.unmodifiableMap(copy);
    }
}
