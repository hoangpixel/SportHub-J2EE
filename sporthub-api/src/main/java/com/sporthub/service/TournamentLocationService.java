package com.sporthub.service;
import com.sporthub.config.TournamentSchemaVerifier;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
/** Metadata only, shared owning JPA transaction. No booking/Match/Rank side effects. */
@Service
public class TournamentLocationService {
    @PersistenceContext private EntityManager em;
    private final JdbcTemplate jdbc;private final TournamentSchemaVerifier schema;
    public TournamentLocationService(JdbcTemplate jdbc,TournamentSchemaVerifier schema){this.jdbc=jdbc;this.schema=schema;}
    public record Selection(Long venueId,Long defaultCourtId){public Selection{if(venueId!=null&&venueId<=0||defaultCourtId!=null&&(defaultCourtId<=0||venueId==null))throw new IllegalArgumentException("INVALID_TOURNAMENT_LOCATION");}}
    public record Location(Long venueId,String venueName,Long defaultCourtId,String defaultCourtName,boolean defaultCourtSupported){}
    public record Capabilities(boolean venueSupported,boolean defaultCourtSupported,String reason){}
    public Capabilities capabilities(){boolean supported=version()==7;return new Capabilities(true,supported,supported?null:"DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");}
    private int version(){try{return schema.version();}catch(IllegalStateException|org.springframework.dao.DataAccessException invalid){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"TOURNAMENT_SCHEMA_NOT_READY");}}
    /** After Sport/actor/Tournament/state locks; validate all identity/status before any metadata write. */
    public Venue validateAndLock(long sportId,Selection selection){
        if(selection.venueId()==null)return null;
        var venue=em.find(Venue.class,selection.venueId(),LockModeType.PESSIMISTIC_READ);
        if(venue==null)throw new ResourceNotFoundException("Venue not found");em.refresh(venue,LockModeType.PESSIMISTIC_READ);
        if(!"ACTIVE".equals(venue.getStatus()))throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
        if(selection.defaultCourtId()!=null){
            var court=em.find(Court.class,selection.defaultCourtId(),LockModeType.PESSIMISTIC_READ);
            if(court==null)throw new ResourceNotFoundException("Court not found");em.refresh(court,LockModeType.PESSIMISTIC_READ);
            if(!"AVAILABLE".equals(court.getStatus())||court.getVenue()==null||!venue.getId().equals(court.getVenue().getId())||court.getSport()==null||court.getSport().getId()!=sportId)throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
            if(version()!=7)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");
        }
        return venue;
    }
    private void owningTransaction(){if(!TransactionSynchronizationManager.isActualTransactionActive()||TransactionSynchronizationManager.isCurrentTransactionReadOnly()||!em.isJoinedToTransaction())throw new IllegalStateException("Owning writable Tournament transaction required");}
    /** Explicit selection only; old requests preserve existing mapping. Delete before changing parent tuple. */
    public void beforeVenueChange(Tournament tournament){owningTransaction();if(version()==7)jdbc.update("DELETE FROM tournament_default_courts WHERE tournament_id=?",tournament.getId());}
    public void afterFlush(Tournament tournament,Selection selection){
        owningTransaction();if(selection.defaultCourtId()==null)return;
        if(version()!=7)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT");
        if(tournament.getVenue()==null||!selection.venueId().equals(tournament.getVenue().getId()))throw new ConflictException("TOURNAMENT_LOCATION_UNAVAILABLE");
        if(jdbc.update("INSERT INTO tournament_default_courts(tournament_id,venue_id,sport_id,court_id) VALUES (?,?,?,?)",tournament.getId(),selection.venueId(),tournament.getSport().getId(),selection.defaultCourtId())!=1)throw new IllegalStateException("Default Court persistence failed");
    }
    public Location describe(Tournament tournament){var venue=tournament.getVenue();boolean supported=version()==7;Long courtId=null;String courtName=null;
        if(supported){var rows=jdbc.queryForList("SELECT d.court_id,c.name,d.venue_id,d.sport_id FROM tournament_default_courts d LEFT JOIN courts c ON c.id=d.court_id AND c.venue_id=d.venue_id AND c.sport_id=d.sport_id WHERE d.tournament_id=?",tournament.getId());
            if(rows.size()>1)throw new ConflictException("INVALID_PERSISTED_LOCATION");
            if(!rows.isEmpty()){var r=rows.getFirst();if(r.get("name")==null||venue==null||((Number)r.get("venue_id")).longValue()!=venue.getId()||((Number)r.get("sport_id")).longValue()!=tournament.getSport().getId())throw new ConflictException("INVALID_PERSISTED_LOCATION");courtId=((Number)r.get("court_id")).longValue();courtName=(String)r.get("name");}}
        return new Location(venue==null?null:venue.getId(),venue==null?null:venue.getName(),courtId,courtName,supported);
    }
}
