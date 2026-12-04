package com.sporthub.config;

import com.sporthub.entity.User;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import com.sporthubrank.persistence.*;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sporthub.rank.seasons.enabled", havingValue = "true")
@EntityScan(basePackageClasses = {User.class, RankSeasonEntity.class})
@EnableJpaRepositories(basePackageClasses = {UserRepository.class, RankSeasonJpaRepository.class})
public class SeasonLifecycleConfiguration {
    @Bean("seasonLifecycleClock")
    Clock seasonLifecycleClock() {
        return Clock.systemUTC();
    }

    @Bean
    SeasonRuntimePrerequisites seasonRuntimePrerequisites(
            Environment env,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            DataSource datasource,
            TournamentRosterGateway roster) {
        return SeasonRuntimePrerequisites.verify(
                env, matches.seasonPersistenceContext(), manager, datasource, roster);
    }

    @Bean
    SeasonCommandAuthorization seasonCommandAuthorization(
            SeasonRuntimePrerequisites ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new SeasonCommandAuthorization(em, manager);
    }

    @Bean
    JpaSportTransactionRunner seasonTransactionRunner(
            SeasonRuntimePrerequisites ready,
            MatchLifecycleService matches,
            PlatformTransactionManager manager,
            SportRepository sports,
            RankSeasonJpaRepository seasons,
            UserRepository users,
            UserSportRankRepository ranks) {
        var em = matches.seasonPersistenceContext();
        ready.requireUnit(em);
        return new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks);
    }

    @Bean
    JpaMatchSeasonCoordinator seasonMatchCoordinator(
            JpaSportTransactionRunner runner,
            MatchLifecycleService matches,
            @Qualifier("seasonLifecycleClock") Clock clock) {
        var coordinator =
                new JpaMatchSeasonCoordinator(runner, matches.seasonPersistenceContext(), clock);
        matches.configureSeasonCoordinator(coordinator);
        if (!matches.usesSeasonCoordinator(coordinator, matches.seasonPersistenceContext()))
            throw new IllegalStateException("Match coordinator installation failed");
        return coordinator;
    }

    @Bean
    JpaSeasonLifecycleStore seasonLifecycleStore(
            JpaSportTransactionRunner runner,
            MatchLifecycleService matches,
            UserSeasonEnrollmentJpaRepository enrollments,
            RankSeasonLifecycleAuditJpaRepository audits) {
        return new JpaSeasonLifecycleStore(
                runner, matches.seasonPersistenceContext(), enrollments, audits);
    }

    @Bean
    JpaSeasonLifecycleWriter seasonLifecycleWriter(
            JpaSeasonLifecycleStore store,
            MatchLifecycleService matches,
            @Qualifier("seasonLifecycleClock") Clock clock,
            JpaMatchSeasonCoordinator coordinator) {
        return JpaSeasonLifecycleWriter.manual(
                store, matches.seasonPersistenceContext(), clock, coordinator);
    }
}
