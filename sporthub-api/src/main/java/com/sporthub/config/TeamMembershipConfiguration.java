package com.sporthub.config;

import com.sporthub.repository.SportRepository;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.Clock;
import java.util.ArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.persistenceunit.*;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sporthub.team.membership.enabled", havingValue = "true")
public class TeamMembershipConfiguration {
    @Bean
    static BeanFactoryPostProcessor membershipApproval(Environment env) {
        return beans -> TeamMembershipRuntimePrerequisites.verify(env);
    }

    @Bean
    static PersistenceManagedTypes membershipManagedTypes(ResourceLoader loader, Environment env) {
        var base = new PersistenceManagedTypesScanner(loader).scan("com.sporthub");
        if (LocalV11WorkflowConfiguration.enabled(env)) {
            var workflow = SeasonRegistrationCandidate.managedTypes(base);
            if (!RankTerminalSchemaVerifier.enabled(env)) return workflow;
            var names = new java.util.LinkedHashSet<>(workflow.getManagedClassNames());
            for (var type :
                    java.util.List.of(
                            com.sporthubrank.persistence.UserSeasonRankResultEntity.class,
                            com.sporthubrank.persistence.RankSeasonFinalizationAuditEntity.class,
                            com.sporthubrank.persistence.RankSeasonVoidAuditEntity.class))
                names.add(type.getName());
            return PersistenceManagedTypes.of(
                    new java.util.ArrayList<>(names), workflow.getManagedPackages());
        }
        return membershipTypes(base);
    }

    static PersistenceManagedTypes membershipManagedTypes(ResourceLoader loader) {
        return membershipTypes(new PersistenceManagedTypesScanner(loader).scan("com.sporthub"));
    }

    private static PersistenceManagedTypes membershipTypes(PersistenceManagedTypes base) {
        var names = new ArrayList<>(base.getManagedClassNames());
        names.add(TeamMembershipEntity.class.getName());
        names.add(TeamMembershipAuditEntity.class.getName());
        return PersistenceManagedTypes.of(names, base.getManagedPackages());
    }

    @Bean("membershipEntityManager")
    EntityManager membershipEntityManager(EntityManagerFactory emf) {
        return SharedEntityManagerCreator.createSharedEntityManager(emf);
    }

    @Bean
    TeamMembershipRuntimePrerequisites membershipReady(
            Environment env,
            @Qualifier("membershipEntityManager") EntityManager em,
            PlatformTransactionManager manager,
            DataSource ds) {
        return TeamMembershipRuntimePrerequisites.create(env, em, manager, ds);
    }

    @Bean
    JpaTeamMembershipWriter teamMembershipWriter(
            TeamMembershipRuntimePrerequisites ready,
            @Qualifier("membershipEntityManager") EntityManager em,
            PlatformTransactionManager manager,
            SportRepository sports) {
        ready.requireUnit(em);
        return new JpaTeamMembershipWriter(
                new JpaTeamMembershipTransaction(em, manager, sports), em, Clock.systemUTC());
    }
}
