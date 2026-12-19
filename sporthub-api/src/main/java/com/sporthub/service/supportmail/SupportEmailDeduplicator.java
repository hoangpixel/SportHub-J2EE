package com.sporthub.service.supportmail;

import com.sporthub.event.SupportEmailNotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

public final class SupportEmailDeduplicator {
    private final Clock clock;
    private final int capacity;
    private final Duration retention;
    private final Map<SupportEmailNotificationEvent, Entry> entries = new HashMap<>();

    private static final class Entry {
        Instant finishedAt;
    }

    public SupportEmailDeduplicator(Clock clock, int capacity, Duration retention) {
        if (capacity < 1 || retention.isNegative() || retention.isZero())
            throw new IllegalArgumentException("Invalid suppression bounds");
        this.clock = clock;
        this.capacity = capacity;
        this.retention = retention;
    }

    public synchronized boolean claim(SupportEmailNotificationEvent event) {
        Instant now = clock.instant();

        entries.entrySet()
                .removeIf(
                        e ->
                                e.getValue().finishedAt != null
                                        && !now.isBefore(e.getValue().finishedAt.plus(retention)));
        if (entries.containsKey(event) || entries.size() >= capacity) return false;
        entries.put(event, new Entry());
        return true;
    }

    public synchronized void finish(SupportEmailNotificationEvent event) {
        Entry entry = entries.get(event);
        if (entry != null && entry.finishedAt == null) entry.finishedAt = clock.instant();
    }
}
