package com.sporthub.config;

import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import javax.sql.DataSource;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

public final class TeamMembershipRuntimePrerequisites {
    private final EntityManager em;

    private TeamMembershipRuntimePrerequisites(EntityManager em) {
        this.em = em;
    }

    static void verify(Environment env) {
        if (CloudRuntime.active(env)) {
            CloudRuntime.configured(env);
            return;
        }
        if (PortableDevelopmentGuard.active(env)) PortableDevelopmentGuard.configured(env);
        if (!"true".equals(env.getProperty("sporthub.team.membership.rollout-approved")))
            throw new IllegalStateException(
                    "Membership runtime rollout requires separate owner approval");
        if (!MembershipMigrationManifest.SHA256.equals(
                env.getProperty("sporthub.team.membership.approved-migration-sha256")))
            throw new IllegalStateException(
                    "Membership V5 deployment manifest is not explicitly approved");
        if (!(LocalDevelopmentTargetGuard.isLocal(env) || PortableDevelopmentGuard.active(env))
                || env.getProperty("sporthub.rank.seasons.enabled", Boolean.class, false)
                || env.getProperty("sporthub.rank.seasons.rollout-approved", Boolean.class, false))
            throw new IllegalStateException(
                    "Membership-only development rollout required; Season must remain off");
    }

    public static void verifyDatabase(Environment env, DataSource ds) {
        verify(env);
        if (CloudRuntime.active(env)) {
            CloudRuntime.verifyInstalled(env, ds);
            return;
        }
        if (DevelopmentV13Bootstrap.enabled(env)) {
            DevelopmentV13Bootstrap.verifyInstalled(env, ds);
            return;
        }
        if (LocalV12Application.enabled(env)) {
            LocalV12Application.verify(env, ds);
            return;
        }
        if (DevelopmentAutoMigration.enabled(env)) {
            DevelopmentAutoMigration.verifyInstalled(env, ds);
            return;
        }
        if (LocalDevelopmentV11Upgrade.requested(env)) {
            LocalDevelopmentV11Upgrade.verifyInstalled(env, ds);
            return;
        }
        if (PortableDevelopmentGuard.active(env))
            PortableDevelopmentGuard.connection(env, ds, false);
        else {
            LocalDevelopmentTargetGuard.verify(env, ds);
            new FreshE2eGuard(ds, env).verify();
        }
        var sources =
                PortableDevelopmentGuard.active(env)
                        ? RuntimeMigrationManifest.installed(env, ds)
                        : MembershipMigrationManifest.load(env);
        if (PortableDevelopmentGuard.active(env))
            MembershipSchemaVerifier.verifyDevelopment(env, ds, sources);
        else MembershipSchemaVerifier.verify(ds, sources);
        MembershipMigrationManifest.validate(ds, sources);
    }

    public static TeamMembershipRuntimePrerequisites create(
            Environment env, EntityManager em, PlatformTransactionManager manager, DataSource ds) {
        verify(env);
        if (!(manager instanceof JpaTransactionManager tx)
                || tx.getEntityManagerFactory() != em.getEntityManagerFactory()
                || tx.getDataSource() != ds)
            throw new IllegalStateException(
                    "Membership requires existing single JPA unit/manager/datasource");
        if (!"UTC"
                .equals(
                        String.valueOf(
                                em.getEntityManagerFactory()
                                        .getProperties()
                                        .get("hibernate.jdbc.time_zone"))))
            throw new IllegalStateException(
                    "Membership UTC JDBC mapping required; shared configuration is never overridden");
        em.getMetamodel().entity(TeamMembershipEntity.class);
        em.getMetamodel().entity(TeamMembershipAuditEntity.class);
        verifyDatabase(env, ds);
        return new TeamMembershipRuntimePrerequisites(em);
    }

    public void requireUnit(EntityManager candidate) {
        if (candidate != em)
            throw new IllegalStateException("Membership persistence proxy changed");
    }
}
