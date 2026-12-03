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

/** MVC contracts; real persisted authorization is tested independently in BatchAccess/worker tests. */
class BatchControllerTest {
    @Test void malformedCommandsRejectBeforeServiceAndNeverEchoBody()throws Exception{var service=mock(BatchService.class);var mvc=MockMvcBuilders.standaloneSetup(new BatchController(service)).build();mvc.perform(post("/api/admin/batch/ACCOUNT/import").contentType("application/json").content("{\"previewToken\":\"private-value\"}")).andExpect(status().isBadRequest()).andExpect(content().json("{\"code\":\"BATCH_INPUT_INVALID\"}"));verifyNoInteractions(service);}
    @Test void authenticatedActorIsServerDerivedAndReadArtifactsAreNoStore()throws Exception{var service=mock(BatchService.class);when(service.importRows(eq("actor"),eq("ACCOUNT"),anyString(),anyString(),anyString())).thenReturn("9007199254740993");var mvc=MockMvcBuilders.standaloneSetup(new BatchController(service)).build();mvc.perform(post("/api/admin/batch/ACCOUNT/import").principal(new UsernamePasswordAuthenticationToken("actor","unused")).contentType("application/json").content("{\"previewToken\":\"opaque\",\"digest\":\"hash\",\"commandId\":\"command\",\"actor\":999}")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(content().json("{\"id\":\"9007199254740993\"}"));verify(service).importRows("actor","ACCOUNT","opaque","hash","command");}
    @Test void unexpectedOrStatusExceptionDoesNotExposeSecrets()throws Exception{var service=mock(BatchService.class);when(service.history(anyString(),anyString(),anyInt())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"private-value"));var mvc=MockMvcBuilders.standaloneSetup(new BatchController(service)).build();mvc.perform(get("/api/admin/batch/jobs?resource=ACCOUNT").principal(new UsernamePasswordAuthenticationToken("actor","unused"))).andExpect(status().isConflict()).andExpect(content().json("{\"code\":\"BATCH_REQUEST_REJECTED_OR_UNAVAILABLE\"}"));}
}
