package com.sporthub.controller;

import com.sporthub.service.OperationsDashboardService;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationsDashboardAuthorizationTest {
    @Configuration
    @EnableMethodSecurity(proxyTargetClass = true)
    static class Config {
        @Bean
        OperationsDashboardService service() {
            return mock(OperationsDashboardService.class);
        }

        @Bean
        OperationsDashboardController controller(OperationsDashboardService service) {
            return new OperationsDashboardController(service);
        }
    }

    AnnotationConfigApplicationContext context;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigApplicationContext(Config.class);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    @Test
    void ordinaryUserCannotInvokeDashboardController() {
        var actor = new TestingAuthenticationToken("user", "", "ROLE_USER");
        SecurityContextHolder.getContext().setAuthentication(actor);
        assertThrows(
                AccessDeniedException.class,
                () -> context.getBean(OperationsDashboardController.class).get(actor, "7d"));
        verifyNoInteractions(context.getBean(OperationsDashboardService.class));
    }

    @Test
    void operatorsDelegateToServiceForPersistedPermissionAndScopeChecks() {
        for (String role : java.util.List.of("ADMIN", "OWNER", "STAFF")) {
            var actor = new TestingAuthenticationToken(role, "", "ROLE_" + role);
            SecurityContextHolder.getContext().setAuthentication(actor);
            assertDoesNotThrow(
                    () -> context.getBean(OperationsDashboardController.class).get(actor, "30d"));
            verify(context.getBean(OperationsDashboardService.class)).get(actor, "30d");
        }
    }
}
