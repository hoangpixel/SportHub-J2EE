package com.sporthub.service;

import com.sporthub.dto.request.CourtRequest;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.exception.ForbiddenException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourtOpenPlaySettingsTest {
    @Mock CourtRepository courts;
    @Mock VenueRepository venues;
    @Mock SportRepository sports;
    @Mock CourtScheduleRepository schedules;
    @Mock CourtPriceRepository prices;
    @Mock TimeSlotRepository slots;
    @InjectMocks CourtService service;
    Court court;
    CourtRequest request;

    @BeforeEach
    void setup() {
        var owner = new User();
        owner.setId(1L);
        var venue = new Venue();
        venue.setId(7L);
        venue.setOwner(owner);
        venue.setName("Venue");
        var sport = new Sport();
        sport.setId(2L);
        sport.setName("Cầu lông");
        court = new Court();
        court.setId(8L);
        court.setVenue(venue);
        court.setSport(sport);
        court.setName("Court");
        court.setPricePerHour(BigDecimal.ZERO);
        court.setPeakPricePerHour(BigDecimal.ZERO);
        request = new CourtRequest();
        request.setVenueId(7L);
        request.setSportId(2L);
        request.setName("Court");
        request.setApplyPricing(false);
        request.setPricePerHour(BigDecimal.ZERO);
        request.setPeakPricePerHour(BigDecimal.ZERO);
        when(courts.findForUpdate(8L)).thenReturn(Optional.of(court));
    }

    @AfterEach
    void clear() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void cannotChangeAnotherOwnersCourt() {
        request.setOpenPlayEnabled(false);
        assertThrows(ForbiddenException.class, () -> service.updateCourt(9L, 8L, request));
        assertTrue(court.isOpenPlayEnabled());
        verify(courts, never()).save(any());
    }

    @Test
    void ownerCanSaveAllSettings() {
        when(sports.findById(2L)).thenReturn(Optional.of(court.getSport()));
        when(courts.save(court)).thenReturn(court);
        request.setOpenPlayEnabled(false);
        request.setOpenPlayMaxCapacity(8);
        request.setOpenPlayCloseBeforeMinutes(30);
        var result = service.updateCourt(1L, 8L, request);
        assertFalse(result.isOpenPlayEnabled());
        assertEquals(8, result.getOpenPlayMaxCapacity());
        assertEquals(30, result.getOpenPlayCloseBeforeMinutes());
    }

    @Test
    void olderClientsDoNotResetStoredSettings() {
        when(sports.findById(2L)).thenReturn(Optional.of(court.getSport()));
        when(courts.save(court)).thenReturn(court);
        court.setOpenPlayEnabled(false);
        court.setOpenPlayMaxCapacity(6);
        court.setOpenPlayCloseBeforeMinutes(45);
        var result = service.updateCourt(1L, 8L, request);
        assertFalse(result.isOpenPlayEnabled());
        assertEquals(6, result.getOpenPlayMaxCapacity());
        assertEquals(45, result.getOpenPlayCloseBeforeMinutes());
    }
}
