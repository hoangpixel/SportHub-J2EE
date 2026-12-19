package com.sporthub.service;

import com.sporthub.security.CustomUserDetails;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TournamentResultV2AccessTest {
    JpaTournamentResultStoreTest fixture = new JpaTournamentResultStoreTest();
    TournamentResultV2Access access;
    JpaTournamentResultStore store;
    JpaTournamentFairPlayRecorder recorder;

    @BeforeEach
    void setup() {
        fixture.setup();
        access = new TournamentResultV2Access(fixture.em, fixture.lifecycle, fixture.rosters, null);
        store = mock(JpaTournamentResultStore.class);
        recorder = mock(JpaTournamentFairPlayRecorder.class);
        ReflectionTestUtils.setField(access, "store", store);
        ReflectionTestUtils.setField(access, "workflow", new TournamentResultWorkflow(store));
        ReflectionTestUtils.setField(access, "recorder", recorder);
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                new CustomUserDetails(
                                        99L,
                                        "manager",
                                        "test@example.invalid",
                                        "",
                                        true,
                                        List.of()),
                                null,
                                List.of()));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void facadeUsesServerPrincipalAndDistinctScopedRecorderThenV2Workflow() {
        var input =
                new JpaTournamentFairPlayRecorder.Command(
                        JpaTournamentResultStoreTest.ID, 3, 0, -2);
        access.attest(4, 9, input);
        verify(recorder).recordForTournament(4, 9, input);
        access.result(4, 9, fixture.input());
        verify(store).record(99, 4, 9, fixture.input());
        access.read(4, 9);
        verify(store).readActualMatch("manager", 4, 9);
    }

    @Test
    void missingPrincipalOrReadinessNeverCallsWriter() {
        SecurityContextHolder.clearContext();
        assertThrows(SecurityException.class, () -> access.result(4, 9, fixture.input()));
        verifyNoInteractions(store, recorder);
        doThrow(new com.sporthub.exception.ConflictException("V11 missing"))
                .when(store)
                .requireVerifiedStorage();
        assertThrows(IllegalStateException.class, access::requireAvailable);
        verifyNoInteractions(recorder);
    }

    @Test
    void noDefaultBeanAndNoSchemaCannotBecomeAvailable() {
        var off =
                new TournamentResultV2Access(fixture.em, fixture.lifecycle, fixture.rosters, null);
        assertThrows(IllegalStateException.class, off::requireAvailable);
        assertFalse(
                TournamentResultV2Access.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
    }
}
