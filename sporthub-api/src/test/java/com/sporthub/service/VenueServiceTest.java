package com.sporthub.service;

import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VenueServiceTest {

    @Test
    void invalidVenueHoursAreRejectedBeforeSave() {
        var request = new com.sporthub.dto.request.VenueRequest();
        request.setOpenTime(java.time.LocalTime.of(22, 0));
        request.setCloseTime(java.time.LocalTime.of(6, 0));
        assertThrows(IllegalArgumentException.class, () -> service.createVenue(7L, request));
        verifyNoInteractions(userRepository, venueRepository);
    }

    @Test
    void partialVenueHoursAreRejectedBeforeSave() {
        var request = new com.sporthub.dto.request.VenueRequest();
        request.setOpenTime(java.time.LocalTime.of(6, 0));
        assertThrows(IllegalArgumentException.class, () -> service.createVenue(7L, request));
        verifyNoInteractions(userRepository, venueRepository);
    }

    @Mock private VenueRepository venueRepository;

    @Mock private UserRepository userRepository;
    @Mock private ContractScope contracts;

    @Mock private com.sporthub.repository.ReviewRepository reviewRepository;
    @InjectMocks private VenueService service;

    private Venue existingVenue() {
        User owner = new User();
        owner.setId(7L);
        Venue venue = new Venue();
        venue.setId(10L);
        venue.setOwner(owner);
        when(venueRepository.findById(10L)).thenReturn(Optional.of(venue));
        return venue;
    }

    @Test
    void ownerCannotReadAnotherOwnersManagementDetail() {
        existingVenue();
        assertThrows(ForbiddenException.class, () -> service.getOwnedVenue(8L, 10L));
    }

    @Test
    void ownerCanDeleteEmptyVenue() {
        Venue venue = existingVenue();

        service.deleteVenue(7L, 10L);

        verify(venueRepository).countCourts(10L);
        verify(venueRepository).countTournaments(10L);
        verify(venueRepository).delete(venue);
        verify(venueRepository).flush();
    }

    @Test
    void anotherOwnerCannotDeleteVenue() {
        existingVenue();

        assertThrows(ForbiddenException.class, () -> service.deleteVenue(8L, 10L));
        verify(venueRepository, never()).delete(any(Venue.class));
        verify(venueRepository, never()).countCourts(anyLong());
    }

    @Test
    void missingVenueReturnsNotFound() {
        when(venueRepository.findById(10L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.deleteVenue(7L, 10L));
        verify(venueRepository, never()).delete(any(Venue.class));
    }

    @Test
    void cannotDeleteVenueWithCourts() {
        existingVenue();
        when(venueRepository.countCourts(10L)).thenReturn(1L);

        assertThrows(ConflictException.class, () -> service.deleteVenue(7L, 10L));
        verify(venueRepository, never()).delete(any(Venue.class));
    }

    @Test
    void cannotDeleteVenueWithTournaments() {
        existingVenue();
        when(venueRepository.countTournaments(10L)).thenReturn(1L);

        assertThrows(ConflictException.class, () -> service.deleteVenue(7L, 10L));
        verify(venueRepository, never()).delete(any(Venue.class));
    }

    @Test
    void databaseConstraintFailureIsPropagated() {
        existingVenue();
        doThrow(new DataIntegrityViolationException("Referenced venue"))
                .when(venueRepository)
                .flush();

        assertThrows(DataIntegrityViolationException.class, () -> service.deleteVenue(7L, 10L));
    }
}
