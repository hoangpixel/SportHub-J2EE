package com.sporthub.controller;

import com.sporthub.service.OpenPlayManagementService;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.access.AccessDeniedException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpenPlayManagementAuthorizationTest {
    @Configuration
    @EnableMethodSecurity(proxyTargetClass = true)
    static class Config {
        @Bean
        OpenPlayManagementService service() {
            return mock(OpenPlayManagementService.class);
        }

        @Bean
        OpenPlayManagementController controller(OpenPlayManagementService service) {
            return new OpenPlayManagementController(service);
        }
    }

    AnnotationConfigApplicationContext context;
    OpenPlayManagementController controller;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigApplicationContext(Config.class);
        controller = context.getBean(OpenPlayManagementController.class);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    void role(String role, boolean permission) {
        var grants = new ArrayList<SimpleGrantedAuthority>();
        grants.add(new SimpleGrantedAuthority("ROLE_" + role));
        if (permission) grants.add(new SimpleGrantedAuthority("VIEW_VENUES"));
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken("actor", "", grants));
    }

    @Test
    void userOrMissingPermissionCannotReadAnyManagementEndpoint() {
        for (String r : List.of("USER", "STAFF")) {
            role(r, r.equals("USER"));
            assertThrows(AccessDeniedException.class, () -> controller.detail(1, null));
            assertThrows(AccessDeniedException.class, () -> controller.participants(1, null));
            assertThrows(AccessDeniedException.class, () -> controller.courts(null));
            assertThrows(
                    AccessDeniedException.class,
                    () -> controller.list(null, null, null, null, "", "", 0, 12));
        }
        verifyNoInteractions(context.getBean(OpenPlayManagementService.class));
    }

    @Test
    void staffMayReadButCannotClose() {
        role("STAFF", true);
        assertDoesNotThrow(() -> controller.participants(1, null));
        assertThrows(
                AccessDeniedException.class,
                () -> controller.close(1, new OpenPlayManagementController.Close("Lý do"), null));
        verify(context.getBean(OpenPlayManagementService.class), never())
                .close(anyLong(), anyString(), any());
    }

    @Test
    void guestEndpointsRequireManagementRoleAndExistingVenuePermission() {
        for (String r : List.of("USER", "STAFF")) {
            role(r, r.equals("USER"));
            assertThrows(AccessDeniedException.class, () -> controller.guests(1, null));
            assertThrows(
                    AccessDeniedException.class,
                    () ->
                            controller.addGuest(
                                    1,
                                    new OpenPlayManagementController.Guest(
                                            UUID.randomUUID().toString(),
                                            "Khách",
                                            "0901234567",
                                            null),
                                    null));
            assertThrows(
                    AccessDeniedException.class,
                    () ->
                            controller.removeGuest(
                                    1, 1, new OpenPlayManagementController.Close("Lý do"), null));
        }
        verifyNoInteractions(context.getBean(OpenPlayManagementService.class));
    }

    @Test
    void staffWithVenuePermissionCanUseGuestEndpoints() {
        role("STAFF", true);
        assertDoesNotThrow(() -> controller.guests(1, null));
        assertDoesNotThrow(
                () ->
                        controller.addGuest(
                                1,
                                new OpenPlayManagementController.Guest(
                                        UUID.randomUUID().toString(), "Khách", "0901234567", null),
                                null));
        assertDoesNotThrow(
                () ->
                        controller.removeGuest(
                                1, 1, new OpenPlayManagementController.Close("Khách rời"), null));
    }
}
