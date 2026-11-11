package com.sporthub.service;

import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.transaction.annotation.*;

@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","logging.level.root=WARN","logging.level.org.hibernate.SQL=OFF"},showSql=false)
@Import({RankSeasonService.class,RankSeasonQueryService.class,SeasonSnapshotWriter.class,RankService.class,EloService.class,MatchLifecycleService.class,MatchHistoryService.class,RankSeasonLifecycleTestSupport.FixtureConfiguration.class})
@EnableMethodSecurity
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class RankSeasonLifecycleH2Test extends RankSeasonLifecycleContract {
    @MockBean TournamentRosterGateway rosters;
}
