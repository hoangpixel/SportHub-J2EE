package com.sporthub.controller;

import com.sporthub.constant.Permissions;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.AzureBlobStorageService;
import com.sporthub.service.ContractScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(OwnerVenueImageControllerTest.Config.class)
class OwnerVenueImageControllerTest {

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean
        AzureBlobStorageService storageService() {
            return mock(AzureBlobStorageService.class);
        }

        @Bean
        AuthHelper authHelper() {
            return mock(AuthHelper.class);
        }

        @Bean
        OwnerVenueImageController controller(
                AzureBlobStorageService storageService, AuthHelper authHelper) {
            return new OwnerVenueImageController(
                    storageService, authHelper, mock(ContractScope.class));
        }
    }

    @Autowired private OwnerVenueImageController controller;

    @Autowired private AzureBlobStorageService storageService;

    @Autowired private AuthHelper authHelper;

    private final MockMultipartFile image =
            new MockMultipartFile("file", "venue.png", "image/png", new byte[] {1, 2, 3});

    @BeforeEach
    void setUp() {
        reset(storageService, authHelper);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(String permission) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("owner", "unused", permission));
    }

    @Test
    void creatorCanUploadImage() {
        authenticate(Permissions.CREATE_VENUE);
        when(authHelper.getCurrentUserId()).thenReturn(7L);
        when(storageService.uploadImage(image, "venues/7"))
                .thenReturn("https://example.com/venue.png");

        var response = controller.uploadImage(image);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("https://example.com/venue.png", response.getBody().get("imageUrl"));
        verify(storageService).uploadImage(image, "venues/7");
    }

    @Test
    void editorCanUploadImage() {
        authenticate(Permissions.UPDATE_OWN_VENUE);
        when(authHelper.getCurrentUserId()).thenReturn(8L);
        when(storageService.uploadImage(image, "venues/8"))
                .thenReturn("https://example.com/new.png");

        assertEquals(
                "https://example.com/new.png",
                controller.uploadImage(image).getBody().get("imageUrl"));
    }

    @Test
    void viewerCannotUploadImage() {
        authenticate("VIEW_VENUES");

        assertThrows(AccessDeniedException.class, () -> controller.uploadImage(image));
        verifyNoInteractions(storageService, authHelper);
    }

    @Test
    void uploadFailureIsNotReportedAsSuccess() {
        authenticate(Permissions.CREATE_VENUE);
        when(authHelper.getCurrentUserId()).thenReturn(7L);
        when(storageService.uploadImage(image, "venues/7"))
                .thenThrow(new IllegalArgumentException("Invalid image"));

        assertThrows(IllegalArgumentException.class, () -> controller.uploadImage(image));
    }
}
