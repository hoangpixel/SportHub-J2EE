package com.sporthub.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TournamentImageServiceTest {
    @Test
    void urlsAreOptionalButMustBeWebImages() {
        assertNull(TournamentImageService.validateUrl(" "));
        assertEquals(
                "https://example.com/image.png",
                TournamentImageService.validateUrl(" https://example.com/image.png "));
        for (String url :
                java.util.List.of(
                        "javascript:alert(1)",
                        "data:image/png;base64,x",
                        "file:///a",
                        "https://user:pass@example.com/a",
                        "//example.com/a"))
            assertThrows(
                    IllegalArgumentException.class, () -> TournamentImageService.validateUrl(url));
    }

    @Test
    void filesRequireAllowedTypeSizeAndRealSignature() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentImageService.validateFile(
                                new MockMultipartFile(
                                        "file", "a.png", "image/png", "not an image".getBytes())));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentImageService.validateFile(
                                new MockMultipartFile(
                                        "file", "a.svg", "image/svg+xml", "<svg/>".getBytes())));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TournamentImageService.validateFile(
                                new MockMultipartFile(
                                        "file",
                                        "a.png",
                                        "image/png",
                                        new byte[5 * 1024 * 1024 + 1])));
        assertDoesNotThrow(
                () ->
                        TournamentImageService.validateFile(
                                new MockMultipartFile(
                                        "file",
                                        "a.png",
                                        "image/png",
                                        new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10})));
    }

    @Test
    void deniedActorsNeverUploadOrWrite() {
        var jdbc = mock(JdbcTemplate.class);
        var management = mock(TournamentManagementService.class);
        var storage = mock(AzureBlobStorageService.class);
        var service = new TournamentImageService(jdbc, management, storage);
        doThrow(new SecurityException()).when(management).requireOperationalWrite(4);
        assertThrows(
                SecurityException.class,
                () -> service.upload(4, new MockMultipartFile("file", new byte[] {1})));
        assertThrows(
                SecurityException.class,
                () ->
                        service.save(
                                4,
                                2,
                                new TournamentImageService.Update("https://example.com/a", 0)));
        verifyNoInteractions(jdbc, storage);
    }
}
