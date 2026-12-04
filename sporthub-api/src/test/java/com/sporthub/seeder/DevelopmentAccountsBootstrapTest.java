package com.sporthub.seeder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DevelopmentAccountsBootstrapTest {
    static final String[] COMMAND = {"--accounts-only", "--execute-once"};
    static final String P = DevelopmentDemoAccountSeeder.PREFIX;

    static class GuardedEnvironment extends MockEnvironment {
        @Override
        public String getProperty(String key) {
            if (key.equals(P + "shared-password") || key.equals("spring.datasource.password"))
                throw new AssertionError("Secret read before guarded factory execution");
            return super.getProperty(key);
        }
    }

    GuardedEnvironment approved() {
        var env = new GuardedEnvironment();
        env.setActiveProfiles("dev");
        env.withProperty(P + "enabled", "true")
                .withProperty(P + "dry-run", "false")
                .withProperty(P + "consent", DevelopmentDemoAccountSeeder.CONSENT)
                .withProperty(P + "approved-schema", "sporthub_demo_offline_only")
                .withProperty(P + "approved-server-uuid", "00000000-0000-0000-0000-000000000001")
                .withProperty(
                        "spring.datasource.url",
                        "jdbc:mysql://unreachable.invalid:3307/sporthub_demo_offline_only")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true");
        return env;
    }

    @Test
    void defaultDisabledAndDryRunDoNotResolveFactoryOrReadSecrets() {
        var factory = mock(DevelopmentAccountsBootstrap.Factory.class);
        var env = new GuardedEnvironment();
        assertEquals(
                DevelopmentAccountsBootstrap.Outcome.DISABLED,
                DevelopmentAccountsBootstrap.run(new String[0], env, factory));
        assertEquals(
                DevelopmentAccountsBootstrap.Outcome.DISABLED,
                DevelopmentAccountsBootstrap.run(COMMAND, env, factory));
        env.withProperty(P + "enabled", "true");
        assertEquals(
                DevelopmentAccountsBootstrap.Outcome.DISABLED,
                DevelopmentAccountsBootstrap.run(COMMAND, env, factory));
        verifyNoInteractions(factory);
    }

    @Test
    void missingApprovalMismatchedSchemaProductionAndUnsafeValidationRejectBeforePersistence() {
        var factory = mock(DevelopmentAccountsBootstrap.Factory.class);
        var env = approved();
        env.setProperty(P + "consent", "not-approved");
        var missing = env;
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, missing, factory));
        env = approved();
        env.setProperty(
                "spring.datasource.url", "jdbc:mysql://unreachable.invalid:3307/other_schema");
        var mismatch = env;
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, mismatch, factory));
        env = approved();
        env.setActiveProfiles("dev", "production");
        var production = env;
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, production, factory));
        env = approved();
        env.setProperty("spring.jpa.hibernate.ddl-auto", "update");
        var update = env;
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, update, factory));
        env = approved();
        env.setProperty("spring.flyway.enabled", "false");
        var flyway = env;
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, flyway, factory));
        verifyNoInteractions(factory);
    }

    @Test
    void explicitCommandInvokesAccountsOnlyOnceClosesResourcesAndReturnsNoAccountReceipt() {
        var factory = mock(DevelopmentAccountsBootstrap.Factory.class);
        var session = mock(DevelopmentAccountsBootstrap.Session.class);
        var env = approved();
        when(factory.open(env)).thenReturn(session);
        when(session.execute())
                .thenReturn(
                        new DevelopmentDemoAccountSeeder.Result(
                                "COMMITTED", List.of("user01"), List.of()));
        assertEquals(
                DevelopmentAccountsBootstrap.Outcome.COMPLETED,
                DevelopmentAccountsBootstrap.run(COMMAND, env, factory));
        var order = inOrder(factory, session);
        order.verify(factory).open(env);
        order.verify(session).execute();
        order.verify(session).close();
        verifyNoMoreInteractions(factory, session);
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAccountsBootstrap.run(
                                new String[] {"--accounts-only", "--unknown"}, env, factory));
    }

    @Test
    void runtimeFlagsRejectAndFailedManualExecutionNeverReturnsSuccess() {
        var factory = mock(DevelopmentAccountsBootstrap.Factory.class);
        for (String key :
                List.of(
                        "sporthub.rank.seasons.enabled",
                        "sporthub.team.membership.enabled",
                        "app.demo-accounts.enabled")) {
            var env = approved();
            env.setProperty(key, "true");
            assertThrows(
                    IllegalStateException.class,
                    () -> DevelopmentAccountsBootstrap.run(COMMAND, env, factory));
        }
        verifyNoInteractions(factory);
        var env = approved();
        var session = mock(DevelopmentAccountsBootstrap.Session.class);
        when(factory.open(env)).thenReturn(session);
        when(session.execute())
                .thenThrow(new IllegalStateException("synthetic operational failure"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAccountsBootstrap.run(COMMAND, env, factory));
        verify(session).close();
        verify(session, times(1)).execute();
        assertFalse(
                org.springframework.boot.CommandLineRunner.class.isAssignableFrom(
                        DevelopmentAccountsBootstrap.class));
        assertFalse(
                DevelopmentAccountsBootstrap.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
    }
}
