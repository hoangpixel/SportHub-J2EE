package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

/** Isolated missing-adapter fallback wiring. Production now supplies the 3B1 replay verifier. */
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","logging.level.root=WARN","logging.level.org.hibernate.SQL=OFF"},showSql=false)
@Import({RankSeasonService.class,RankSeasonQueryService.class,SeasonSnapshotWriter.class,RankService.class,EloService.class,RankSeasonLifecycleSafetyTest.TimeConfiguration.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class RankSeasonLifecycleSafetyTest {
    @TestConfiguration static class TimeConfiguration {@Bean Clock seasonClock(){return Clock.fixed(Instant.parse("2030-01-01T01:00:00Z"),ZoneOffset.UTC);}}
    @Autowired RankSeasonService service;
    @Autowired RankSeasonRepository seasons;
    @Autowired UserSportRankRepository ranks;
    @Autowired UserSeasonRankResultRepository results;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    <T> T tx(java.util.function.Supplier<T> body){var t=new TransactionTemplate(manager);t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return t.execute(s->body.get());}
    @Test void productionDefaultBlocksNonemptyRolloverWithoutSeasonAwareProvenance(){
        Long id=fixture(true,false);
        var error=assertThrows(ConflictException.class,()->service.finalizeSeason(id));assertTrue(error.getMessage().contains("provenance"));
        tx(()->{var season=seasons.findById(id).orElseThrow();assertEquals(RankSeasonStatus.CLOSING,season.getStatus());assertEquals(350,ranks.findBySport_Id(season.getSport().getId(),org.springframework.data.domain.PageRequest.of(0,10)).getContent().get(0).getRatingPoints());assertEquals(0,results.countBySeason_Id(id));return null;});
    }
    @Test void processedMatchMarkersWithoutRanksStillRequireIntegrationProof(){
        Long id=fixture(false,true);var error=assertThrows(ConflictException.class,()->service.finalizeSeason(id));assertTrue(error.getMessage().contains("provenance"));
        tx(()->{assertEquals(RankSeasonStatus.CLOSING,seasons.findById(id).orElseThrow().getStatus());assertEquals(0,results.countBySeason_Id(id));return null;});
    }
    Long fixture(boolean withRank,boolean withMatch){
        Long id=tx(()->{var sport=new Sport();sport.setName("SAFETY "+UUID.randomUUID());sport.setDefaultMatchDurationMinutes(15);em.persist(sport);
            var u=new User();u.setUsername(UUID.randomUUID().toString());u.setEmail(u.getUsername()+"@example.invalid");em.persist(u);
            var s=new RankSeason();s.setSport(sport);s.setSeasonNumber(1);s.setName("Synthetic incomplete integration");s.setStartAt(LocalDateTime.of(2030,1,1,0,0));s.setEndAt(s.getStartAt().plusHours(1));s.setStatus(RankSeasonStatus.CLOSING);em.persist(s);
            if(withRank){var r=new UserSportRank();r.setUser(u);r.setSport(sport);r.setRatingPoints(350);r.setRankTier("GOLD");em.persist(r);}
            if(withMatch){var t=new Tournament();t.setName("Safety");t.setSport(sport);t.setCreatedBy(u);t.setStartDate(LocalDate.of(2030,1,1));t.setEndDate(t.getStartDate());em.persist(t);var round=new TournamentRound();round.setTournament(t);round.setRoundNumber(1);em.persist(round);var m=new Match();m.setTournament(t);m.setRound(round);m.setMatchNumber(1);m.setRankSeason(s);m.setStatus("COMPLETED");m.setRatingProcessedAt(s.getEndAt());m.setResultEnteredAt(s.getEndAt());em.persist(m);}
            return s.getId();});return id;
    }
}
