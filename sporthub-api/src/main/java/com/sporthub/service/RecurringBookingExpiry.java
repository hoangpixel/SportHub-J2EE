package com.sporthub.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class RecurringBookingExpiry {
    private final RecurringBookingService groups;

    @Scheduled(initialDelay = 10000, fixedDelay = 10000)
    void expire() {
        groups.due().forEach(groups::expire);
    }
}
