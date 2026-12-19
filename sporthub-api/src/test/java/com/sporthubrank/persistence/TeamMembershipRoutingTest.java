package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.security.CustomUserDetails;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

class TeamMembershipRoutingTest {
    @Entity(name = "Team")
    @Table(name = "routing_test_teams")
    public static class RoutingTeam {
        @Id long id;
        @ManyToOne RoutingSport sport;

        public RoutingTeam() {}
    }

    @Entity(name = "RoutingSport")
    @Table(name = "routing_test_sports")
    public static class RoutingSport {
        @Id long id;

        public RoutingSport() {}
    }

    @Test
    void realSharedEntityManagerResolvesRoutingBeforeTheOwningWriterTransaction() {
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:membership_routing_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setManagedTypes(
                PersistenceManagedTypes.of(
                        RoutingTeam.class.getName(), RoutingSport.class.getName()));
        factory.setJpaPropertyMap(
                Map.of("hibernate.hbm2ddl.auto", "create-drop", "hibernate.show_sql", "false"));
        var original = SecurityContextHolder.getContext();
        try {
            factory.afterPropertiesSet();
            var emf = Objects.requireNonNull(factory.getObject());
            var shared = SharedEntityManagerCreator.createSharedEntityManager(emf);
            var fixtureTx = new TransactionTemplate(new JpaTransactionManager(emf));
            fixtureTx.executeWithoutResult(
                    status -> {
                        var sport = new RoutingSport();
                        sport.id = 7;
                        shared.persist(sport);
                        var team = new RoutingTeam();
                        team.id = 2;
                        team.sport = sport;
                        shared.persist(team);
                    });
            var auth =
                    new UsernamePasswordAuthenticationToken(
                            new CustomUserDetails(
                                    2L, "owner", "owner@example.invalid", "", true, List.of()),
                            null,
                            List.of());
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
            var runner = mock(JpaTeamMembershipTransaction.class);
            var stop = new IllegalStateException("OFFLINE_ROUTING_REACHED_TRANSACTION_BOUNDARY");
            when(runner.execute(eq(7L), any())).thenThrow(stop);
            var writer = new JpaTeamMembershipWriter(runner, shared, java.time.Clock.systemUTC());
            var command =
                    new JpaTeamMembershipWriter.Command(
                            UUID.randomUUID().toString(), Operation.INVITE, 2, 1, 0, 0, null);
            var failure = assertThrows(IllegalStateException.class, () -> writer.execute(command));
            assertSame(stop, failure);
            verify(runner).requireCleanEntry();
            verify(runner).execute(eq(7L), any());
        } finally {
            SecurityContextHolder.setContext(original);
            factory.destroy();
        }
    }
}
