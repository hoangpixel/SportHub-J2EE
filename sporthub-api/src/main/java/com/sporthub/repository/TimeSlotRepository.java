package com.sporthub.repository;

import com.sporthub.entity.TimeSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.time.LocalTime;
import java.util.Optional;

public interface TimeSlotRepository
        extends JpaRepository<TimeSlot, Long> {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TimeSlot> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TimeSlot> findByStartTimeAndEndTime(
            LocalTime startTime, LocalTime endTime);
}
