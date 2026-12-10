package com.sporthub.service;

import com.sporthub.dto.request.CourtRequest;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.Sport;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.repository.TimeSlotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourtServiceTest {
    @Mock private CourtRepository courtRepository;
    @Mock private VenueRepository venueRepository;
    @Mock private SportRepository sportRepository;
    @Mock private CourtScheduleRepository scheduleRepository;
    @Mock private CourtPriceRepository priceRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @InjectMocks private CourtService service;

    private Court court;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setId(7L);
        Venue venue = new Venue();
        venue.setOwner(owner);
        court = new Court();
        court.setVenue(venue);
        lenient().when(courtRepository.findById(10L)).thenReturn(Optional.of(court));
    }

    @Test
    void createsSevenActiveSchedulesEvenWithoutTimeSlots() {
        var venue = court.getVenue();
        venue.setOpenTime(LocalTime.of(6, 0));
        venue.setCloseTime(LocalTime.of(22, 0));
        var request = createRequest();
        when(courtRepository.save(any(Court.class))).thenAnswer(call -> call.getArgument(0));
        when(scheduleRepository.save(any(CourtSchedule.class)))
                .thenAnswer(call -> call.getArgument(0));
        when(timeSlotRepository.findAll()).thenReturn(List.of());

        service.createCourt(7L, request);

        var schedules = org.mockito.ArgumentCaptor.forClass(CourtSchedule.class);
        verify(scheduleRepository, times(7)).save(schedules.capture());
        assertEquals(
                List.of(1, 2, 3, 4, 5, 6, 7),
                schedules.getAllValues().stream().map(CourtSchedule::getDayOfWeek).toList());
        for (var schedule : schedules.getAllValues()) {
            assertEquals(venue.getOpenTime(), schedule.getOpenTime());
            assertEquals(venue.getCloseTime(), schedule.getCloseTime());
            assertTrue(schedule.getIsActive());
        }
    }

    @Test
    void rejectsCourtCreationBeforeWritingWhenVenueHasNoOpeningHours() {
        var request = createRequest();

        assertThrows(IllegalArgumentException.class, () -> service.createCourt(7L, request));

        verify(courtRepository, never()).save(any(Court.class));
        verifyNoInteractions(scheduleRepository, priceRepository);
    }

    private CourtRequest createRequest() {
        var request = new CourtRequest();
        request.setVenueId(1L);
        request.setSportId(2L);
        when(venueRepository.findById(1L)).thenReturn(Optional.of(court.getVenue()));
        when(sportRepository.findLockedById(2L)).thenReturn(Optional.of(new Sport()));
        return request;
    }

    @Test
    void deletingCourtRemovesItsConfigurationFirst() {
        service.deleteCourt(7L, 10L);
        var order = inOrder(scheduleRepository, priceRepository, courtRepository);
        order.verify(scheduleRepository).deleteByCourtId(10L);
        order.verify(priceRepository).deleteByCourtId(10L);
        order.verify(courtRepository).delete(court);
        order.verify(courtRepository).flush();
    }

    @Test
    void anotherOwnerCannotDeleteCourtOrConfiguration() {
        assertThrows(ForbiddenException.class, () -> service.deleteCourt(8L, 10L));
        verifyNoInteractions(scheduleRepository, priceRepository);
        verify(courtRepository, never()).delete(any(Court.class));
    }

    @Test
    void linkedCourtIsReportedAsConflict() {
        doThrow(new DataIntegrityViolationException("Foreign key constraint"))
                .when(courtRepository)
                .flush();
        assertThrows(ConflictException.class, () -> service.deleteCourt(7L, 10L));
    }
}
