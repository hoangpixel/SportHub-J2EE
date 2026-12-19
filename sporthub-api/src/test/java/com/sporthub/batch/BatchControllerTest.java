package com.sporthub.batch;

import com.sporthub.batch.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class BatchControllerTest {
    @Test
    void excelDownloadsDeclareUtf8AndPreserveVietnameseForTemplatesAndExistingArtifacts()
            throws Exception {
        var raw =
                "name,address\r\n\"Sân cầu lông\",\"Phường 12, Hồ Chí Minh\"\r\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var signed = BatchCsv.forExcel(raw);
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(signed, 3));
        org.junit.jupiter.api.Assertions.assertSame(signed, BatchCsv.forExcel(signed));
        org.junit.jupiter.api.Assertions.assertEquals(
                List.of("Sân cầu lông", "Phường 12, Hồ Chí Minh"), BatchCsv.parse(signed).get(1));
        var service = mock(BatchService.class);
        when(service.template("actor", "VENUE")).thenReturn(raw);
        when(service.download("actor", 7L)).thenReturn(signed);
        var mvc = MockMvcBuilders.standaloneSetup(new BatchController(service)).build();
        for (String path :
                List.of("/api/admin/batch/VENUE/template", "/api/admin/batch/jobs/7/download"))
            mvc.perform(
                            get(path)
                                    .principal(
                                            new UsernamePasswordAuthenticationToken(
                                                    "actor", "unused")))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("text/csv;charset=UTF-8"))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().bytes(signed));
    }

    @Test
    void malformedCommandsRejectBeforeServiceAndNeverEchoBody() throws Exception {
        var service = mock(BatchService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new BatchController(service)).build();
        mvc.perform(
                        post("/api/admin/batch/ACCOUNT/import")
                                .contentType("application/json")
                                .content("{\"previewToken\":\"private-value\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"code\":\"BATCH_INPUT_INVALID\"}"));
        verifyNoInteractions(service);
    }

    @Test
    void authenticatedActorIsServerDerivedAndReadArtifactsAreNoStore() throws Exception {
        var service = mock(BatchService.class);
        when(service.importRows(eq("actor"), eq("ACCOUNT"), anyString(), anyString(), anyString()))
                .thenReturn("9007199254740993");
        var mvc = MockMvcBuilders.standaloneSetup(new BatchController(service)).build();
        mvc.perform(
                        post("/api/admin/batch/ACCOUNT/import")
                                .principal(
                                        new UsernamePasswordAuthenticationToken("actor", "unused"))
                                .contentType("application/json")
                                .content(
                                        "{\"previewToken\":\"opaque\",\"digest\":\"hash\",\"commandId\":\"command\",\"actor\":999}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"id\":\"9007199254740993\"}"));
        verify(service).importRows("actor", "ACCOUNT", "opaque", "hash", "command");
    }

    @Test
    void unexpectedOrStatusExceptionDoesNotExposeSecrets() throws Exception {
        var service = mock(BatchService.class);
        when(service.history(anyString(), anyString(), anyInt()))
                .thenThrow(
                        new org.springframework.web.server.ResponseStatusException(
                                org.springframework.http.HttpStatus.CONFLICT, "private-value"));
        var mvc = MockMvcBuilders.standaloneSetup(new BatchController(service)).build();
        mvc.perform(
                        get("/api/admin/batch/jobs?resource=ACCOUNT")
                                .principal(
                                        new UsernamePasswordAuthenticationToken("actor", "unused")))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"code\":\"BATCH_REQUEST_REJECTED_OR_UNAVAILABLE\"}"));
    }
}
