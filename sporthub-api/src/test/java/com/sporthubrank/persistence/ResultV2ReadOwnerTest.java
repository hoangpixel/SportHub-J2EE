package com.sporthubrank.persistence;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResultV2ReadOwnerTest {
    final CoordinatedCompletionPrerequisitesTest fixture =
            new CoordinatedCompletionPrerequisitesTest();
    ProductionMatchCoordinatorIntegrationTest f;

    @BeforeEach
    void setup() throws Exception {
        fixture.setup();
        f = fixture.f;
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    Object read(java.util.function.Supplier<String> action) {
        return ReflectionTestUtils.invokeMethod(
                f.service, "readResultEvidence", 9L, "recorder", action);
    }

    @Test
    void actualReadCommitsThroughExistingOwnerWithoutLifecycleMutation() {
        var before = f.provenance.clone();
        assertEquals(
                "snapshot",
                read(
                        () -> {
                            f.owned("result-read");
                            verify(f.jpaTx, never()).commit();
                            return "snapshot";
                        }));
        verify(f.jpaTx).commit();
        assertArrayEquals(before, f.provenance);
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void revokedGrantRejectsBeforeReadAndReadFailureRollsBack() {
        fixture.permission = false;
        assertThrows(
                RuntimeException.class,
                () ->
                        read(
                                () -> {
                                    fail("unauthorized read");
                                    return "bad";
                                }));
        verify(f.jpaTx, never()).commit();
    }

    @Test
    void commitFailureCannotReturnSnapshotOrReplay() {
        var calls = new AtomicInteger();
        doThrow(new jakarta.persistence.RollbackException("unknown")).when(f.jpaTx).commit();
        assertThrows(
                RuntimeException.class,
                () ->
                        read(
                                () -> {
                                    calls.incrementAndGet();
                                    return "snapshot";
                                }));
        assertEquals(1, calls.get());
    }
}
