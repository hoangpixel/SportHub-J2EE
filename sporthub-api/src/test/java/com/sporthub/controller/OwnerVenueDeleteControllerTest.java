package com.sporthub.controller;

import com.sporthub.constant.Permissions;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.CourtPriceService;
import com.sporthub.service.CourtScheduleService;
import com.sporthub.service.CourtService;
import com.sporthub.service.VenueService;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(OwnerVenueDeleteControllerTest.Config.class)
class OwnerVenueDeleteControllerTest {

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean
        VenueService venueService() {
            return mock(VenueService.class);
        }

        @Bean
        AuthHelper authHelper() {
            return mock(AuthHelper.class);
        }

        @Bean
        OwnerCourtController controller(VenueService venueService, AuthHelper authHelper) {
            return new OwnerCourtController(
                    venueService,
                    mock(CourtService.class),
                    mock(CourtScheduleService.class),
                    mock(CourtPriceService.class),
                    authHelper,
                    mock(com.sporthub.service.ContractScope.class));
        }
    }

    @Autowired private OwnerCourtController controller;

    @Autowired private VenueService venueService;

    @Autowired private AuthHelper authHelper;

    @BeforeEach
    void resetMocks() {
        reset(venueService, authHelper);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deleteUsesAuthenticatedOwnerAndReturnsNoContent() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(
                                "owner", "unused", Permissions.DELETE_OWN_VENUE));
        when(authHelper.getCurrentUserId()).thenReturn(7L);

        assertEquals(204, controller.deleteVenue(10L).getStatusCode().value());
        verify(venueService).deleteVenue(7L, 10L);
    }

    @Test
    void updatePermissionDoesNotGrantDelete() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new TestingAuthenticationToken(
                                "owner", "unused", Permissions.UPDATE_OWN_VENUE));

        assertThrows(AccessDeniedException.class, () -> controller.deleteVenue(10L));
        verifyNoInteractions(venueService, authHelper);
    }
}
