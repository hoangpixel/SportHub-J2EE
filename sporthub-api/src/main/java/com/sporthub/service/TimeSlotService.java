package com.sporthub.service;

import com.sporthub.dto.request.TimeSlotRequest;
import com.sporthub.dto.response.TimeSlotResponse;
import com.sporthub.entity.TimeSlot;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TimeSlotService {
    private final TimeSlotRepository repository;
    private final CourtPriceRepository priceRepository;

    @Transactional(readOnly = true)
    public List<TimeSlotResponse> list() {
        return repository.findAll().stream()
                .sorted(
                        Comparator.comparing(TimeSlot::getStartTime)
                                .thenComparing(TimeSlot::getEndTime))
                .map(this::response)
                .toList();
    }

    @Transactional
    public TimeSlotResponse create(TimeSlotRequest request) {
        validate(request);
        if (repository
                .findByStartTimeAndEndTime(request.getStartTime(), request.getEndTime())
                .isPresent()) {
            throw new ConflictException("Time slot already exists, including inactive slots");
        }
        TimeSlot slot = new TimeSlot();
        slot.setStartTime(request.getStartTime());
        slot.setEndTime(request.getEndTime());
        slot.setStatus(request.getStatus());
        return response(repository.saveAndFlush(slot));
    }

    @Transactional
    public TimeSlotResponse update(Long id, TimeSlotRequest request) {
        validate(request);
        TimeSlot slot = required(id);
        boolean changedRange =
                !slot.getStartTime().equals(request.getStartTime())
                        || !slot.getEndTime().equals(request.getEndTime());
        if (changedRange || !slot.getStatus().equals(request.getStatus())) {
            checkUnused(id);
        }
        repository
                .findByStartTimeAndEndTime(request.getStartTime(), request.getEndTime())
                .filter(other -> !other.getId().equals(id))
                .ifPresent(
                        other -> {
                            throw new ConflictException("Time slot already exists");
                        });
        slot.setStartTime(request.getStartTime());
        slot.setEndTime(request.getEndTime());
        slot.setStatus(request.getStatus());
        return response(repository.saveAndFlush(slot));
    }

    @Transactional
    public void deactivate(Long id) {
        TimeSlot slot = required(id);
        if ("INACTIVE".equals(slot.getStatus())) return;
        checkUnused(id);
        slot.setStatus("INACTIVE");
        repository.saveAndFlush(slot);
    }

    @Transactional
    public int generateStandards() {
        int added = 0;
        for (int duration : List.of(30, 60, 90)) {
            for (int minute = 360; minute + duration <= 1380; minute += duration) {
                LocalTime start = LocalTime.of(minute / 60, minute % 60);
                LocalTime end = LocalTime.of((minute + duration) / 60, (minute + duration) % 60);
                if (repository.findByStartTimeAndEndTime(start, end).isEmpty()) {
                    TimeSlot slot = new TimeSlot();
                    slot.setStartTime(start);
                    slot.setEndTime(end);
                    repository.save(slot);
                    added++;
                }
            }
        }
        repository.flush();
        return added;
    }

    private void checkUnused(Long id) {
        if (priceRepository.existsByTimeSlotId(id)) {
            throw new ConflictException(
                    "Time slot is used by court prices; create a new slot instead");
        }
    }

    private TimeSlot required(Long id) {
        return repository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Time slot not found: " + id));
    }

    private void validate(TimeSlotRequest request) {
        if (request.getStartTime() == null
                || request.getEndTime() == null
                || !request.getStartTime().isBefore(request.getEndTime())
                || request.getStatus() == null
                || !List.of("ACTIVE", "INACTIVE").contains(request.getStatus())) {
            throw new IllegalArgumentException("Invalid time range or status");
        }
    }

    private TimeSlotResponse response(TimeSlot slot) {
        return new TimeSlotResponse(
                slot.getId(), slot.getStartTime(), slot.getEndTime(), slot.getStatus());
    }
}
