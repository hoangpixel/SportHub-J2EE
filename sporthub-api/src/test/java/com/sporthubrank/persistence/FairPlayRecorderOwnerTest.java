package com.sporthubrank.persistence;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FairPlayRecorderOwnerTest {
    final CoordinatedCompletionPrerequisitesTest previous =
            new CoordinatedCompletionPrerequisitesTest();
    ProductionMatchCoordinatorIntegrationTest f;

    @BeforeEach
    void setup() throws Exception {
        previous.setup();
        f = previous.f;
    }

    @AfterEach
    void cleanup() {
        previous.cleanup();
    }

    Object run(java.util.function.Function<Runnable, Optional<Object>> retry, Runnable write) {
        try {
            var type = Class.forName("com.sporthub.service.MatchLifecycleService$AttestationHooks");
            var hook =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "reconcile" -> retry.apply((Runnable) args[0]);
                                        case "write" -> {
                                            f.owned("attestation-report-receipt");
                                            verify(f.jpaTx, never()).commit();
                                            write.run();
                                            yield "stored-attestation-receipt";
                                        }
                                        default -> throw new AssertionError(method.getName());
                                    });
            return ReflectionTestUtils.invokeMethod(
                    f.service, "attestationCommand", 9L, "recorder", hook);
        } catch (ClassNotFoundException bad) {
            throw new AssertionError(bad);
        }
    }

    Object write(Runnable action) {
        return run(auth -> Optional.empty(), action);
    }

    @Test
    void oneOwnerCommitsWithoutLifecycleRankHistoryOrSeasonSequenceWrites() {
        var before = f.provenance.clone();
        int elo = f.currentRanks.get(7L).getRatingPoints();
        assertEquals("stored-attestation-receipt", write(() -> {}));
        verify(f.jpaTx, times(1)).begin();
        verify(f.jpaTx, times(1)).commit();
        assertArrayEquals(before, f.provenance);
        assertEquals("IN_PROGRESS", f.match.getStatus());
        assertEquals(elo, f.currentRanks.get(7L).getRatingPoints());
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void reportReceiptFailureRollsBackAndNeverReturnsSuccess() {
        assertThrows(
                RuntimeException.class,
                () ->
                        write(
                                () -> {
                                    throw new IllegalStateException("receipt failure");
                                }));
        verify(f.jpaTx).rollback();
        verify(f.jpaTx, never()).commit();
        assertTrue(f.persistedParticipants.isEmpty());
    }

    @Test
    void uncertainCommitPropagatesWithoutReplayingHook() {
        var calls = new AtomicInteger();
        doThrow(new jakarta.persistence.RollbackException("unknown commit")).when(f.jpaTx).commit();
        assertThrows(RuntimeException.class, () -> write(calls::incrementAndGet));
        assertEquals(1, calls.get());
        verify(f.jpaTx, times(1)).commit();
    }

    @Test
    void retryAuthenticatesInsideOwnerAndNeverWritesAgain() {
        assertEquals(
                "original-receipt",
                run(
                        auth -> {
                            auth.run();
                            return Optional.of("original-receipt");
                        },
                        () -> fail("retry write")));
        verify(f.jpaTx).commit();
    }

    @Test
    void revokedGrantAndUnverifiedRetryCannotReturnReceipt() {
        previous.permission = false;
        assertThrows(RuntimeException.class, () -> write(() -> fail("unauthorized")));
        verify(f.jpaTx, never()).commit();
    }
}
