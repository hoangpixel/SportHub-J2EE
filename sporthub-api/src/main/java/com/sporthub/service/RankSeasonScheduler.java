package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("!runtime")
@ConditionalOnProperty(name = "sporthub.rank-seasons.scheduler.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class RankSeasonScheduler {
    public static final int BATCH_SIZE = 100;

    private final RankSeasonLifecycleService seasons;

    @Scheduled(fixedDelayString = "${sporthub.rank-seasons.scheduler.delay-ms:60000}")
    public void advanceDueSeasons() {
        for (var due : seasons.dueTransitions(BATCH_SIZE)) {
            try {
                if ("ACTIVE".equals(due.status())) {
                    seasons.close(due.id());
                } else {
                    seasons.activate(due.id());
                }
            } catch (ConflictException exception) {
                log.debug("Rank season {} requires review: {}", due.id(), exception.getMessage());
            } catch (RuntimeException exception) {
                log.warn("Could not advance rank season {}", due.id(), exception);
            }
        }
    }
}
