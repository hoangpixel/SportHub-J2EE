package com.sporthub.service;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
class TournamentLocationServiceTest {
    EntityManager em=mock(EntityManager.class);TournamentLocationService service=new TournamentLocationService();Venue venue;Court court;
    @BeforeEach void setup(){ReflectionTestUtils.setField(service,"em",em);venue=new Venue();venue.setId(41L);venue.setName("Real venue");var sport=new Sport();sport.setId(1L);court=new Court();court.setId(61L);court.setVenue(venue);court.setSport(sport);when(em.find(Venue.class,41L,LockModeType.PESSIMISTIC_READ)).thenReturn(venue);when(em.find(Court.class,61L,LockModeType.PESSIMISTIC_READ)).thenReturn(court);}
    @Test void actualActiveVenueIsResolvedAndLockedWithoutAnyCourtOrBookingWrite(){assertSame(venue,service.validateAndLock(1,new TournamentLocationService.Selection(41L,null)));verify(em).refresh(venue,LockModeType.PESSIMISTIC_READ);verify(em,never()).persist(any());assertTrue(service.capabilities().venueSupported());assertFalse(service.capabilities().defaultCourtSupported());}
    @Test void wrongVenueSportStatusAndMissingIdentityFailClosed(){court.setVenue(new Venue());assertThrows(ConflictException.class,()->service.validateAndLock(1,new TournamentLocationService.Selection(41L,61L)));court.setVenue(venue);assertThrows(ConflictException.class,()->service.validateAndLock(2,new TournamentLocationService.Selection(41L,61L)));court.setStatus("MAINTENANCE");assertThrows(ConflictException.class,()->service.validateAndLock(1,new TournamentLocationService.Selection(41L,61L)));venue.setStatus("INACTIVE");assertThrows(ConflictException.class,()->service.validateAndLock(1,new TournamentLocationService.Selection(41L,null)));assertThrows(ResourceNotFoundException.class,()->service.validateAndLock(1,new TournamentLocationService.Selection(99L,null)));}
    @Test void validCourtStillCannotBeReportedAsPersistedWithoutApprovedV7(){var error=assertThrows(ResponseStatusException.class,()->service.validateAndLock(1,new TournamentLocationService.Selection(41L,61L)));assertEquals(503,error.getStatusCode().value());verify(em,never()).persist(any());}
    @Test void optionalClearAndInvalidLocationScopes(){assertNull(service.validateAndLock(1,new TournamentLocationService.Selection(null,null)));assertThrows(IllegalArgumentException.class,()->new TournamentLocationService.Selection(null,61L));assertThrows(IllegalArgumentException.class,()->new TournamentLocationService.Selection(-1L,null));}
}
