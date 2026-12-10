package com.sporthub.service;

import com.sporthub.dto.request.CourtRequest;
import com.sporthub.dto.request.CourtScheduleRequest;
import com.sporthub.dto.request.CourtPriceRequest;
import com.sporthub.dto.request.GenerateCourtPricesRequest;
import com.sporthub.dto.request.VenueRequest;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import com.sporthub.security.VenueManagementAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminVenueManagementTest {
    @Mock private VenueRepository venueRepository;
    @Mock private UserRepository userRepository;
    @Mock private ContractScope contracts;
    @Mock private CourtRepository courtRepository;
    @Mock private SportRepository sportRepository;
    @Mock private CourtScheduleRepository scheduleRepository;
    @Mock private CourtPriceRepository priceRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @InjectMocks private VenueService venues;
    @InjectMocks private CourtService courts;
    @InjectMocks private CourtScheduleService schedules;
    @InjectMocks private CourtPriceService prices;

    private Venue venue;
    private Court court;
    private Sport sport;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("admin", "unused", "ROLE_ADMIN"));
        User owner = new User();
        owner.setId(7L);
        owner.setUsername("owner");
        venue = new Venue();
        venue.setId(10L);
        venue.setOpenTime(LocalTime.of(8, 0));
        venue.setCloseTime(LocalTime.of(20, 0));
        venue.setOwner(owner);
        sport = new Sport();
        sport.setId(3L);
        court = new Court();
        court.setId(20L);
        court.setVenue(venue);
        court.setSport(sport);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void lockedCourt() {
        when(courtRepository.findForUpdate(20L)).thenReturn(Optional.of(court));
    }

    @Test
    void adminSelectsActiveOwnerForCreateAndUpdate() {
        User selected = new User();
        selected.setId(8L);
        Role role = new Role();
        role.setName("OWNER");
        UserRole mapping = new UserRole();
        mapping.setRole(role);
        selected.getUserRoles().add(mapping);
        when(userRepository.findById(8L)).thenReturn(Optional.of(selected));
        when(venueRepository.save(any(Venue.class))).thenAnswer(i -> i.getArgument(0));
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        VenueRequest request = new VenueRequest();
        request.setOwnerId(8L);
        assertEquals(8L, venues.createVenue(1L, request).getOwnerId());
        assertEquals(8L, venues.updateVenue(1L, 10L, request).getOwnerId());
        selected.setStatus(com.sporthub.enums.UserStatus.INACTIVE);
        assertThrows(IllegalArgumentException.class, () -> venues.createVenue(1L, request));
        selected.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        selected.getUserRoles().clear();
        assertThrows(IllegalArgumentException.class, () -> venues.createVenue(1L, request));
    }

    @Test
    void ownerCannotAssignVenueToAnotherAccount() {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("owner", "unused", "ROLE_OWNER"));
        VenueRequest request = new VenueRequest();
        request.setOwnerId(8L);
        assertThrows(ForbiddenException.class, () -> venues.createVenue(7L, request));
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        assertThrows(ForbiddenException.class, () -> venues.updateVenue(7L, 10L, request));
        verify(venueRepository, never()).save(any());
    }

    @Test
    void adminUpdatesAnotherOwnersVenueWithoutTakingOwnership() {
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        when(venueRepository.save(venue)).thenReturn(venue);
        VenueRequest request = new VenueRequest();
        request.setName("Updated by admin");
        assertEquals("Updated by admin", venues.updateVenue(1L, 10L, request).getName());
        assertEquals(7L, venue.getOwner().getId());
        assertEquals("INACTIVE", venues.updateStatus(1L, 10L, "INACTIVE").getStatus());
    }

    @Test
    void adminCanDeleteAnEmptyForeignVenueButNotOneWithCourts() {
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        venues.deleteVenue(1L, 10L);
        verify(venueRepository).delete(venue);
        when(venueRepository.countCourts(10L)).thenReturn(1L);
        assertThrows(ConflictException.class, () -> venues.deleteVenue(1L, 10L));
        verify(venueRepository, times(1)).delete(venue);
    }

    @Test
    void adminCreatesUpdatesAndMovesCourtsAcrossOtherOwnersVenues() {
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        when(sportRepository.findLockedById(3L)).thenReturn(Optional.of(sport));
        when(courtRepository.save(any(Court.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CourtRequest request = new CourtRequest();
        request.setVenueId(10L);
        request.setSportId(3L);
        request.setName("Admin court");
        assertEquals(10L, courts.createCourt(1L, request).getVenueId());
        Venue destination = new Venue();
        destination.setId(11L);
        User otherOwner = new User();
        otherOwner.setId(8L);
        destination.setOwner(otherOwner);
        when(venueRepository.findById(11L)).thenReturn(Optional.of(destination));
        when(courtRepository.findForUpdate(20L)).thenReturn(Optional.of(court));
        request.setVenueId(11L);
        assertEquals(11L, courts.updateCourt(1L, 20L, request).getVenueId());
        assertEquals(8L, court.getVenue().getOwner().getId());
    }

    @Test
    void adminChangesCourtStatusAndDeletesItsConfiguration() {
        when(courtRepository.findById(20L)).thenReturn(Optional.of(court));
        when(courtRepository.save(court)).thenReturn(court);
        assertEquals("MAINTENANCE", courts.updateStatus(1L, 20L, "MAINTENANCE").getStatus());
        courts.deleteCourt(1L, 20L);
        verify(scheduleRepository).deleteByCourtId(20L);
        verify(priceRepository).deleteByCourtId(20L);
        verify(courtRepository).delete(court);
    }

    @Test
    void adminSavesForeignCourtSchedule() {
        lockedCourt();
        when(scheduleRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CourtScheduleRequest request = new CourtScheduleRequest();
        request.setDayOfWeek(1);
        request.setOpenTime(LocalTime.of(8, 0));
        request.setCloseTime(LocalTime.of(9, 0));
        request.setIsActive(true);
        assertEquals(1, schedules.updateSchedules(1L, 20L, List.of(request)).size());
        verify(scheduleRepository).deleteByCourtId(20L);
    }

    @Test
    void adminSavesAndGeneratesForeignCourtPrices() {
        lockedCourt();
        TimeSlot slot = new TimeSlot();
        slot.setId(30L);
        slot.setStartTime(LocalTime.of(8, 0));
        slot.setEndTime(LocalTime.of(9, 0));
        when(timeSlotRepository.findById(30L)).thenReturn(Optional.of(slot));
        when(priceRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CourtPriceRequest request = new CourtPriceRequest();
        request.setTimeSlotId(30L);
        request.setPrice(new BigDecimal("120000"));
        assertEquals(
                request.getPrice(),
                prices.updatePrices(1L, 20L, List.of(request)).get(0).getPrice());
        CourtSchedule schedule = new CourtSchedule();
        schedule.setDayOfWeek(1);
        schedule.setOpenTime(slot.getStartTime());
        schedule.setCloseTime(slot.getEndTime());
        schedule.setIsActive(true);
        court.getSchedules().add(schedule);
        when(timeSlotRepository.findByStartTimeAndEndTime(slot.getStartTime(), slot.getEndTime()))
                .thenReturn(Optional.of(slot));
        GenerateCourtPricesRequest generate = new GenerateCourtPricesRequest();
        generate.setDurationMinutes(60);
        generate.setBasePrice(request.getPrice());
        assertEquals(1, prices.generatePrices(1L, 20L, generate).size());
    }

    @Test
    void adminStillCannotSaveInvalidStatusOrPrices() {
        assertThrows(IllegalArgumentException.class, () -> venues.updateStatus(1L, 10L, "INVALID"));
        when(courtRepository.findById(20L)).thenReturn(Optional.of(court));
        assertThrows(IllegalArgumentException.class, () -> courts.updateStatus(1L, 20L, "BOOKED"));
        lockedCourt();
        CourtPriceRequest request = new CourtPriceRequest();
        request.setTimeSlotId(30L);
        request.setPrice(BigDecimal.ONE.negate());
        assertThrows(
                IllegalArgumentException.class,
                () -> prices.updatePrices(1L, 20L, List.of(request)));
        verifyNoInteractions(priceRepository);
    }

    @Test
    void otherRolesAndUnauthenticatedAdminAuthoritiesNeverBypassOwnership() {
        for (String role : List.of("ROLE_OWNER", "ROLE_STAFF", "ROLE_USER")) {
            SecurityContextHolder.getContext()
                    .setAuthentication(new TestingAuthenticationToken("other", "unused", role));
            assertFalse(VenueManagementAccess.canManage(1L, 7L));
            assertTrue(VenueManagementAccess.canManage(7L, 7L));
        }
        TestingAuthenticationToken unauthenticated =
                new TestingAuthenticationToken("admin", "unused", "ROLE_ADMIN");
        unauthenticated.setAuthenticated(false);
        SecurityContextHolder.getContext().setAuthentication(unauthenticated);
        assertFalse(VenueManagementAccess.canManage(1L, 7L));
        assertFalse(VenueManagementAccess.canManage(null, 7L));
        SecurityContextHolder.clearContext();
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        assertThrows(ForbiddenException.class, () -> venues.updateStatus(1L, 10L, "INACTIVE"));
    }
}
