package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthubrank.persistence.JpaTeamMembershipWriter;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.domain.EntityScanPackages;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TeamMembershipConfigurationTest {
    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(TeamMembershipConfiguration.class);

    @Test
    void defaultDisabledRequiresNoPersistenceOrSeasonCollaborators() {
        context.run(
                c -> {
                    assertNull(c.getStartupFailure());
                    assertTrue(c.getBeansOfType(JpaTeamMembershipWriter.class).isEmpty());
                    assertTrue(c.getBeansOfType(EntityScanPackages.class).isEmpty());
                    assertTrue(c.getBeansOfType(DataSource.class).isEmpty());
                });
    }

    @Test
    void explicitDisabledIgnoresRolloutFlagWithoutChangingDefaultGraph() {
        context.withPropertyValues(
                        "sporthub.team.membership.enabled=false",
                        "sporthub.team.membership.rollout-approved=true")
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.getBeansOfType(JpaTeamMembershipWriter.class).isEmpty());
                        });
    }

    @Test
    void seasonFlagsAndMembershipApprovalAloneCannotEnableMembership() {
        context.withPropertyValues(
                        "sporthub.rank.seasons.enabled=true",
                        "sporthub.rank.seasons.rollout-approved=true",
                        "sporthub.team.membership.rollout-approved=true")
                .run(
                        c -> {
                            assertNull(c.getStartupFailure());
                            assertTrue(c.getBeansOfType(JpaTeamMembershipWriter.class).isEmpty());
                        });
    }

    @Test
    void enabledWithoutSeparateRolloutApprovalFailsBeforePersistenceResolution() {
        var datasource = mock(DataSource.class);
        context.withBean(DataSource.class, () -> datasource)
                .withPropertyValues("sporthub.team.membership.enabled=true")
                .run(
                        c -> {
                            assertNotNull(c.getStartupFailure());
                            assertEquals(
                                    "Membership runtime rollout requires separate owner approval",
                                    root(c.getStartupFailure()).getMessage());
                        });
        verifyNoInteractions(datasource);
    }

    @Test
    void bothFlagsStillRejectUnapprovedSchemaBeforeAnyDatabaseOrMissingBeanError() {
        var datasource = mock(DataSource.class);
        context.withBean(DataSource.class, () -> datasource)
                .withPropertyValues(
                        "sporthub.team.membership.enabled=true",
                        "sporthub.team.membership.rollout-approved=true")
                .run(
                        c -> {
                            assertNotNull(c.getStartupFailure());
                            assertEquals(
                                    "Membership V5 deployment manifest is not explicitly approved",
                                    root(c.getStartupFailure()).getMessage());
                        });
        verifyNoInteractions(datasource);
    }

    private static Throwable root(Throwable failure) {
        while (failure.getCause() != null) failure = failure.getCause();
        return failure;
    }
}
