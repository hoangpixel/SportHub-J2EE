package com.sporthub.controller;

import com.sporthub.service.JpaTournamentMatchLifecycle;
import com.sporthub.exception.GlobalExceptionHandler;
import com.sporthub.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TournamentMatchLifecycleV2ControllerTest {
    @Test
    @SuppressWarnings("unchecked")
    void persistedPermissionDenialIsDefinitive403NotAnUnknown500() throws Exception {
        ObjectProvider<JpaTournamentMatchLifecycle> provider = mock(ObjectProvider.class);
        var writer = mock(JpaTournamentMatchLifecycle.class);
        when(provider.getIfAvailable()).thenReturn(writer);
        var mvc =
                MockMvcBuilders.standaloneSetup(new TournamentMatchLifecycleV2Controller(provider))
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
        String path =
                "/api/admin/tournaments/4/matches/9/lifecycle-commands/00000000-0000-4000-8000-000000000001";
        mvc.perform(
                        get(path)
                                .param("operation", "schedule")
                                .param("expectedVersion", "1")
                                .param("context", "C".repeat(64)))
                .andExpect(status().isUnauthorized());
        when(writer.inspectCommand(
                        anyLong(),
                        anyLong(),
                        anyLong(),
                        anyString(),
                        anyString(),
                        anyLong(),
                        anyString()))
                .thenThrow(new SecurityException("REVOKED_GRANT"));
        mvc.perform(
                        get(path)
                                .principal(new TournamentResultV2ControllerTest().actor(true))
                                .param("operation", "schedule")
                                .param("expectedVersion", "1")
                                .param("context", "C".repeat(64)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("PERSISTED_LIFECYCLE_PERMISSION_REQUIRED"));
        verify(writer, never()).execute(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void capabilityAndSeparateCommandsKeepAuthenticationAndNoImplicitWrites() throws Exception {
        ObjectProvider<JpaTournamentMatchLifecycle> provider = mock(ObjectProvider.class);
        var writer = mock(JpaTournamentMatchLifecycle.class);
        var fixture = new TournamentResultV2ControllerTest();
        var mvc =
                MockMvcBuilders.standaloneSetup(new TournamentMatchLifecycleV2Controller(provider))
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
        String root = "/api/admin/tournaments/4/matches/9";
        mvc.perform(get(root + "/lifecycle-capabilities")).andExpect(status().isUnauthorized());
        mvc.perform(get(root + "/lifecycle-capabilities").principal(fixture.actor(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        when(provider.getIfAvailable()).thenReturn(writer);
        mvc.perform(get(root + "/lifecycle-capabilities").principal(fixture.actor(true)))
                .andExpect(jsonPath("$.available").value(true));
        verify(writer, never()).execute(anyLong(), anyLong(), anyLong(), any());
        mvc.perform(
                        get(root + "/lifecycle-commands/00000000-0000-4000-8000-000000000001")
                                .principal(fixture.actor(true))
                                .param("operation", "schedule")
                                .param("expectedVersion", "1")
                                .param("context", "C".repeat(64)))
                .andExpect(status().isOk());
        verify(writer)
                .inspectCommand(
                        anyLong(),
                        eq(4L),
                        eq(9L),
                        eq("00000000-0000-4000-8000-000000000001"),
                        eq("schedule"),
                        eq(1L),
                        eq("C".repeat(64)));
        doThrow(new ConflictException("SCHEMA_DRIFT")).when(writer).requireAvailable();
        mvc.perform(get(root + "/lifecycle-capabilities").principal(fixture.actor(true)))
                .andExpect(jsonPath("$.available").value(false));
        String id = "00000000-0000-4000-8000-000000000099";
        mvc.perform(
                        post(root + "/schedule-v2")
                                .principal(fixture.actor(true))
                                .contentType("application/json")
                                .content(
                                        "{\"commandId\":\""
                                                + id
                                                + "\",\"expectedVersion\":1,\"courtId\":22,\"start\":\"2026-12-01T13:00:00Z\",\"end\":\"2026-12-01T13:15:00Z\"}"))
                .andExpect(status().isOk());
        verify(writer)
                .execute(
                        anyLong(),
                        eq(4L),
                        eq(9L),
                        argThat(
                                c ->
                                        c.schedule()
                                                && c.courtId() == 22
                                                && c.expectedVersion() == 1));
        mvc.perform(
                        post(root + "/start-v2")
                                .principal(fixture.actor(true))
                                .contentType("application/json")
                                .content("{\"commandId\":\"" + id + "\",\"expectedVersion\":2}"))
                .andExpect(status().isOk());
        verify(writer)
                .execute(
                        anyLong(),
                        eq(4L),
                        eq(9L),
                        argThat(
                                c ->
                                        !c.schedule()
                                                && c.start() == null
                                                && c.expectedVersion() == 2));
        mvc.perform(
                        post(root + "/start-v2")
                                .principal(fixture.actor(true))
                                .contentType("application/json")
                                .content(
                                        "{\"commandId\":\""
                                                + id
                                                + "\",\"expectedVersion\":2,\"actor\":1}"))
                .andExpect(status().isBadRequest());
        verify(writer, times(2)).execute(anyLong(), anyLong(), anyLong(), any());
    }
}
