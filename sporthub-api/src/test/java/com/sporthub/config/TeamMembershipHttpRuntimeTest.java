package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthubrank.persistence.JpaTeamMembershipWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

class TeamMembershipHttpRuntimeTest {
    @Test
    void disabledAndBothEnabledFlagsCannotResolveWriterOrBypassRealGuard() {
        for (String[] flags :
                new String[][] {
                    {"false", "false"}, {"false", "true"}, {"true", "false"}, {"true", "true"}
                }) {
            var provider = mock(ObjectProvider.class);
            var env =
                    new MockEnvironment()
                            .withProperty("sporthub.team.membership.enabled", flags[0])
                            .withProperty("sporthub.team.membership.rollout-approved", flags[1]);
            var runtime = new TeamMembershipHttpRuntime(env, provider);
            var failure =
                    assertThrows(
                            ResponseStatusException.class,
                            () ->
                                    runtime.execute(
                                            new JpaTeamMembershipWriter.Command(
                                                    "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                                                    Operation.INVITE,
                                                    1,
                                                    2,
                                                    0,
                                                    0,
                                                    null)));
            assertEquals(503, failure.getStatusCode().value());
            assertEquals("MEMBERSHIP_RUNTIME_NOT_READY", failure.getReason());
            verifyNoInteractions(provider);
        }
    }

    @Test
    void normalSpringConstructionNeedsNoWriterOrPersistenceBean() {
        new ApplicationContextRunner()
                .withUserConfiguration(TeamMembershipHttpRuntime.class)
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertNotNull(c.getBean(TeamMembershipHttpRuntime.class));
                            assertTrue(c.getBeansOfType(JpaTeamMembershipWriter.class).isEmpty());
                            assertTrue(c.getBeansOfType(javax.sql.DataSource.class).isEmpty());
                            assertTrue(
                                    c.getBeansOfType(jakarta.persistence.EntityManagerFactory.class)
                                            .isEmpty());
                        });
    }
}
