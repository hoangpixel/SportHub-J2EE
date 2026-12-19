package com.sporthub.service;

import java.io.*;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockMultipartFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TeamLogoUploadTest {
    TeamServiceTest f;
    AzureBlobStorageService storage;

    @BeforeEach
    void setup() {
        f = new TeamServiceTest();
        f.setup();
        storage = mock(AzureBlobStorageService.class);
    }

    static MockMultipartFile png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return new MockMultipartFile("file", "logo.png", "image/png", bytes.toByteArray());
    }

    @Test
    void verifiedCreateAndOwnerUpdateReuseAzureWithServerOwnedFolder() throws Exception {
        var file = png();
        when(storage.uploadImage(file, "team-logos/1"))
                .thenReturn("https://example.invalid/team-logo.png");
        assertEquals(
                "https://example.invalid/team-logo.png",
                f.service.uploadLogo(1, null, file, storage));
        when(f.teams.findDetailed(7L)).thenReturn(Optional.of(f.team));
        assertNotNull(f.service.uploadLogo(1, 7L, file, storage));
        verify(storage, times(2)).uploadImage(file, "team-logos/1");
        verify(f.em, never()).persist(any());
    }

    @Test
    void revokedGrantForeignOwnerOrInactiveActorCannotReachAzure() throws Exception {
        var file = png();
        when(f.grant.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> f.service.uploadLogo(1, null, file, storage));
        when(f.teams.findDetailed(7L)).thenReturn(Optional.of(f.team));
        f.owner.setId(9L);
        assertThrows(SecurityException.class, () -> f.service.uploadLogo(1, 7L, file, storage));
        when(f.actor.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> f.service.uploadLogo(1, null, file, storage));
        verifyNoInteractions(storage);
    }

    @Test
    void mimeSpoofTruncatedContentAndOversizeRejectBeforeAzure() throws Exception {
        for (var bad :
                List.of(
                        new MockMultipartFile(
                                "file", "fake.png", "image/png", "<html>bad</html>".getBytes()),
                        new MockMultipartFile("file", "fake.svg", "image/svg+xml", new byte[] {1}),
                        new MockMultipartFile("file", "fake.webp", "image/webp", new byte[30]),
                        new MockMultipartFile(
                                "file", "big.png", "image/png", new byte[5 * 1024 * 1024 + 1]))) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> f.service.uploadLogo(1, null, bad, storage));
        }
        verifyNoInteractions(storage);
    }

    @Test
    void missingStorageIs503AndCannotChangeTeamMetadata() throws Exception {
        assertEquals(
                503,
                assertThrows(
                                org.springframework.web.server.ResponseStatusException.class,
                                () -> f.service.uploadLogo(1, null, png(), null))
                        .getStatusCode()
                        .value());
        verify(f.em, never()).flush();
    }
}
