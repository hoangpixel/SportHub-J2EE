package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Metadata selection only; never a reservation, availability certificate or Venue operating grant. */
@Service
public class TournamentLocationService {
    @PersistenceContext private EntityManager em;
    public record Selection(Long venueId,Long defaultCourtId){public Selection{if(venueId!=null&&venueId<=0||defaultCourtId!=null&&(defaultCourtId<=0||venueId==null))throw new IllegalArgumentException("INVALID_TOURNAMENT_LOCATION");}}
    public record Location(Long venueId,String venueName,Long defaultCourtId,String defaultCourtName,boolean defaultCourtSupported){}
    public record Capabilities(boolean venueSupported,boolean defaultCourtSupported,String reason){}
    public Capabilities capabilities(){return new Capabilities(true,false,"DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");}
    /** Called inside the management writer's shared owning transaction, after Sport/actor/Tournament locks. */
    public Venue validateAndLock(long sportId,Selection selection){
        if(selection.venueId()==null)return null;
        var venue=em.find(Venue.class,selection.venueId(),LockModeType.PESSIMISTIC_READ);
        if(venue==null)throw new ResourceNotFoundException("Venue not found");
        em.refresh(venue,LockModeType.PESSIMISTIC_READ);
        if(!"ACTIVE".equals(venue.getStatus()))throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
        if(selection.defaultCourtId()!=null){
            var court=em.find(Court.class,selection.defaultCourtId(),LockModeType.PESSIMISTIC_READ);
            if(court==null)throw new ResourceNotFoundException("Court not found");em.refresh(court,LockModeType.PESSIMISTIC_READ);
            if(!"AVAILABLE".equals(court.getStatus())||court.getVenue()==null||!venue.getId().equals(court.getVenue().getId())||court.getSport()==null||court.getSport().getId()!=sportId)
                throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
            // V1-V6 have no durable default Court relationship. Do not repurpose Match or audit JSON.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");
        }
        return venue;
    }
    public Location describe(Tournament tournament){var venue=tournament.getVenue();return new Location(venue==null?null:venue.getId(),venue==null?null:venue.getName(),null,null,false);}
}
