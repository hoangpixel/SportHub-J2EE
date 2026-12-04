package com.sporthub.service;

import com.sporthub.dto.request.CourtScheduleRequest;
import com.sporthub.entity.Court;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourtScheduleServiceTest {
    @Mock private CourtRepository courtRepository;
    @Mock private CourtScheduleRepository scheduleRepository;
    @InjectMocks private CourtScheduleService service;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setId(7L);
        Venue venue = new Venue();
        venue.setOwner(owner);
        venue.setOpenTime(LocalTime.of(6, 0));
        venue.setCloseTime(LocalTime.of(22, 0));
        Court court = new Court();
        court.setVenue(venue);
        when(courtRepository.findForUpdate(10L)).thenReturn(Optional.of(court));
    }

    private CourtScheduleRequest schedule(int day, int open, int close) {
        CourtScheduleRequest request = new CourtScheduleRequest();
        request.setDayOfWeek(day);
        request.setOpenTime(LocalTime.of(open, 0));
        request.setCloseTime(LocalTime.of(close, 0));
        request.setIsActive(true);
        return request;
    }

    @Test
    void duplicateDayIsRejectedBeforeDeletingExistingSchedules() {
        assertThrows(
                ConflictException.class,
                () ->
                        service.updateSchedules(
                                7L, 10L, List.of(schedule(1, 6, 22), schedule(1, 7, 20))));
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void hoursOutsideVenueAreRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.updateSchedules(7L, 10L, List.of(schedule(1, 5, 22))));
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void reversedHoursAreRejected() {
        assertThrows(
                ConflictException.class,
                () -> service.updateSchedules(7L, 10L, List.of(schedule(1, 22, 6))));
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void invalidDayIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.updateSchedules(7L, 10L, List.of(schedule(0, 6, 22))));
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void anotherOwnerCannotChangeSchedules() {
        assertThrows(
                ForbiddenException.class,
                () -> service.updateSchedules(8L, 10L, List.of(schedule(1, 6, 22))));
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void validWeekReplacesExistingSchedules() {
        when(scheduleRepository.saveAll(anyList())).thenReturn(List.of());
        service.updateSchedules(7L, 10L, List.of(schedule(1, 6, 22), schedule(7, 8, 20)));
        verify(scheduleRepository).deleteByCourtId(10L);
        verify(scheduleRepository).saveAll(argThat(items -> ((List<?>) items).size() == 2));
    }
}
