package com.sporthub.controller;

import com.sporthub.constant.Permissions;
import com.sporthub.service.TimeSlotService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ManagedTimeSlotControllerTest.Config.class)
class ManagedTimeSlotControllerTest {
    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean
        TimeSlotService service() { return mock(TimeSlotService.class); }

        @Bean
        ManagedTimeSlotController controller(TimeSlotService service) {
            return new ManagedTimeSlotController(service);
        }
    }

    @Autowired private ManagedTimeSlotController controller;
    @Autowired private TimeSlotService service;

    @BeforeEach
    void resetService() { reset(service); }

    @AfterEach
    void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void ownerWithPermissionCanGenerateStandards() {
        authenticate("ROLE_OWNER", Permissions.MANAGE_OWN_COURTS);
        when(service.generateStandards()).thenReturn(62);
        assertEquals(62, controller.generate().get("added"));
        verify(service).generateStandards();
    }

    @Test
    void adminWithPermissionCanDeactivate() {
        authenticate("ROLE_ADMIN", Permissions.MANAGE_OWN_COURTS);
        assertEquals(204, controller.deactivate(9L).getStatusCode().value());
        verify(service).deactivate(9L);
    }

    @Test
    void roleWithoutPermissionCannotWrite() {
        authenticate("ROLE_OWNER");
        assertThrows(AccessDeniedException.class, () -> controller.deactivate(9L));
        verifyNoInteractions(service);
    }

    @Test
    void permissionWithoutManagementRoleCannotReadOrWrite() {
        authenticate("ROLE_USER", Permissions.MANAGE_OWN_COURTS);
        assertThrows(AccessDeniedException.class, () -> controller.list());
        assertThrows(AccessDeniedException.class, () -> controller.generate());
        verifyNoInteractions(service);
    }

    private void authenticate(String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("user", "unused", authorities));
    }
}
