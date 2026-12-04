package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.service.mail.MailService;
import com.sporthub.service.supportmail.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class SupportEmailSafetyTest {
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2030-01-01T00:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }

    SupportEmailNotificationEvent event(long id) {
        return new SupportEmailNotificationEvent(
                SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED, 1L, id);
    }

    @Test
    void disabledFlagDoesNotReserveQueueResolveOrSend() {
        var executor = mock(Executor.class);
        var resolver = mock(SupportEmailRecipientResolver.class);
        var mail = mock(MailService.class);
        var dedupe = mock(SupportEmailDeduplicator.class);
        var listener =
                new SupportEmailNotificationListener(false, executor, dedupe, resolver, mail);
        for (var kind : SupportEmailNotificationEvent.Kind.values())
            listener.afterCommit(new SupportEmailNotificationEvent(kind, 1L, 1L));
        verifyNoInteractions(executor, resolver, mail, dedupe);
    }

    @Test
    void invalidIntentDoesNotTouchDependencies() {
        var executor = mock(Executor.class);
        var resolver = mock(SupportEmailRecipientResolver.class);
        var mail = mock(MailService.class);
        var dedupe = mock(SupportEmailDeduplicator.class);
        var listener = new SupportEmailNotificationListener(true, executor, dedupe, resolver, mail);
        listener.afterCommit(new SupportEmailNotificationEvent(null, 1L, 1L));
        listener.afterCommit(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED, null, 1L));
        listener.afterCommit(event(-1));
        verifyNoInteractions(executor, resolver, mail, dedupe);
    }

    @Test
    void concurrentClaimsPermitOneInFlightAttempt() throws Exception {
        var dedupe = new SupportEmailDeduplicator(Clock.systemUTC(), 2, Duration.ofHours(24));
        var pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 32; i++) results.add(pool.submit(() -> dedupe.claim(event(1))));
            int accepted = 0;
            for (var result : results) if (result.get(5, TimeUnit.SECONDS)) accepted++;
            assertEquals(1, accepted);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void inFlightEntriesNeverExpireAndCapacityFailsClosed() {
        var clock = new MutableClock();
        var dedupe = new SupportEmailDeduplicator(clock, 1, Duration.ofHours(24));
        assertTrue(dedupe.claim(event(1)));
        clock.now = clock.now.plus(Duration.ofDays(2));
        assertFalse(dedupe.claim(event(1)));
        assertFalse(dedupe.claim(event(2)));
        dedupe.finish(event(1));
        clock.now = clock.now.plus(Duration.ofHours(24)).minusNanos(1);
        assertFalse(dedupe.claim(event(1)));
        assertFalse(dedupe.claim(event(2)));
        clock.now = clock.now.plusNanos(1);
        assertTrue(dedupe.claim(event(2)));
    }

    @Test
    void completedEntryCanBeAttemptedAgainOnlyAfterRetention() {
        var clock = new MutableClock();
        var dedupe = new SupportEmailDeduplicator(clock, 2, Duration.ofHours(24));
        assertTrue(dedupe.claim(event(1)));
        dedupe.finish(event(1));
        assertFalse(dedupe.claim(event(1)));
        clock.now = clock.now.plus(Duration.ofHours(24));
        assertTrue(dedupe.claim(event(1)));
    }

    @Test
    void restartHasNoDurableSuppressionAndTemplatesAndDeliveryToStringAreSafe() {
        var first = new SupportEmailDeduplicator(Clock.systemUTC(), 1, Duration.ofHours(24));
        assertTrue(first.claim(event(1)));
        first.finish(event(1));
        var restarted = new SupportEmailDeduplicator(Clock.systemUTC(), 1, Duration.ofHours(24));
        assertTrue(
                restarted.claim(event(1)), "Restart limitation must be explicit, not exactly-once");
        for (var kind : SupportEmailNotificationEvent.Kind.values()) {
            assertTrue(SupportEmailTemplate.subject(kind).startsWith("SportHub - "));
            assertTrue(SupportEmailTemplate.body(kind, 123).contains("#123"));
            assertFalse(SupportEmailTemplate.body(kind, 123).contains("http"));
        }
        assertFalse(
                new SupportEmailRecipientResolver.Delivery("private@example.invalid", 123)
                        .toString()
                        .contains("private@example.invalid"));
    }
}
