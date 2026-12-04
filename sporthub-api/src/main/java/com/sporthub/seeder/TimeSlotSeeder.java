package com.sporthub.seeder;

import com.sporthub.entity.TimeSlot;
import com.sporthub.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

@org.springframework.context.annotation.Profile({"dev", "local-e2e"})
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "sporthub.development.v12-startup-test",
        havingValue = "false",
        matchIfMissing = true)
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "${sporthub.seed.enabled:false}")
@org.springframework.context.annotation.Conditional(LocalV12SeederDisabled.class)
@Order(3)
@RequiredArgsConstructor
@Slf4j
public class TimeSlotSeeder implements CommandLineRunner {
    private final com.sporthub.config.FreshE2eGuard freshE2eGuard;

    private final TimeSlotRepository timeSlotRepository;

    @org.springframework.transaction.annotation.Transactional
    @Override
    public void run(String... args) {
        freshE2eGuard.verify(true);

        for (int hour = 6; hour < 23; hour++) {

            var existing =
                    timeSlotRepository.findByStartTimeAndEndTime(
                            LocalTime.of(hour, 0), LocalTime.of(hour + 1, 0));
            if (existing.isPresent()) {
                if (existing.get().getId() == null || existing.get().getId() <= 0)
                    throw new IllegalStateException("Ambiguous development Time Slot identity");
                continue;
            }
            TimeSlot slot = new TimeSlot();
            slot.setStartTime(LocalTime.of(hour, 0));
            slot.setEndTime(LocalTime.of(hour + 1, 0));
            slot.setStatus("ACTIVE");

            timeSlotRepository.save(slot);
        }

        log.info("Seeded {} time slots (06:00 - 23:00).", timeSlotRepository.count());
    }
}
