package com.sporthub.service;

import com.sporthub.entity.Court;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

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
        when(courtRepository.findById(10L)).thenReturn(Optional.of(court));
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
                .when(courtRepository).flush();
        assertThrows(ConflictException.class, () -> service.deleteCourt(7L, 10L));
    }
}
