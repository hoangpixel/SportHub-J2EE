package com.sporthub.repository;

import com.sporthub.entity.Court;
import com.sporthub.entity.Sport;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.service.CourtService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(
        showSql = false,
        properties = {
            "spring.datasource.url=${P2_TEST_DB_URL:jdbc:h2:mem:court_summary_projection;DB_CLOSE_DELAY=-1}",
            "spring.datasource.username=${P2_TEST_DB_USERNAME:sa}",
            "spring.datasource.password=${P2_TEST_DB_PASSWORD:}",
            "spring.datasource.driver-class-name=${P2_TEST_DB_DRIVER:org.h2.Driver}",
            "spring.jpa.database-platform=${P2_TEST_DB_DIALECT:org.hibernate.dialect.H2Dialect}",
            "spring.jpa.hibernate.ddl-auto=${P2_TEST_DB_DDL:create-only}",
            "spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true",
            "spring.jpa.properties.hibernate.generate_statistics=true",
            "logging.level.org.hibernate.stat=OFF",
            "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
        })
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CourtService.class)
class CourtSummaryProjectionTest {
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private CourtService service;

    private Long venueId;
    private Long sportId;
    private Long alphaId;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setUsername("projection-owner");
        owner.setEmail("projection-owner@example.test");
        owner.setPasswordHash("test-only");
        entityManager.persist(owner);
        Venue venue = new Venue();
        venue.setName("Projection venue");
        venue.setAddress("Test road");
        venue.setOwner(owner);
        entityManager.persist(venue);
        Sport sport = new Sport();
        sport.setName("Projection sport");
        sport.setDefaultMatchDurationMinutes(60);
        entityManager.persist(sport);
        venueId = venue.getId();
        sportId = sport.getId();
        alphaId = court("Alpha", "Indoor wooden surface", "AVAILABLE", venue, sport);
        court("Beta", "Outdoor surface", "AVAILABLE", venue, sport);
        court("Gamma", "Indoor surface", "MAINTENANCE", venue, sport);
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void projectionPreservesContractPaginationSortingAndCountWithoutLoadingEntities() {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        long loadedBefore = statistics.getEntityLoadCount();
        var first =
                service.searchCourtSummaries(
                        null, sportId, venueId, "AVAILABLE", 0, 1, "name", "asc");
        assertEquals(2, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        var summary = first.getContent().get(0);
        assertEquals(alphaId, summary.getId());
        assertEquals("Alpha", summary.getName());
        assertEquals(venueId, summary.getVenueId());
        assertEquals(sportId, summary.getSportId());
        var second =
                service.searchCourtSummaries(
                        "", sportId, venueId, "AVAILABLE", 1, 1, "name", "asc");
        assertEquals("Beta", second.getContent().get(0).getName());
        var descending = service.searchCourtSummaries("", null, null, null, 0, 1, "name", "desc");
        assertEquals("Gamma", descending.getContent().get(0).getName());
        assertEquals(3, descending.getTotalElements());
        assertEquals(loadedBefore, statistics.getEntityLoadCount());
    }

    @Test
    void filtersIncludeCaseInsensitiveNameDescriptionSportVenueAndStatus() {
        assertEquals(
                1,
                service.searchCourtSummaries(
                                "aLPHa", sportId, venueId, "AVAILABLE", 0, 10, "id", "asc")
                        .getTotalElements());
        assertEquals(
                1,
                service.searchCourtSummaries("WOODEN", sportId, venueId, null, 0, 10, "id", "asc")
                        .getTotalElements());
        assertEquals(
                2,
                service.searchCourtSummaries("indoor", null, null, null, 0, 10, "id", "asc")
                        .getTotalElements());
        assertEquals(
                0,
                service.searchCourtSummaries("", Long.MAX_VALUE, venueId, null, 0, 10, "id", "asc")
                        .getTotalElements());
        assertEquals(
                0,
                service.searchCourtSummaries("", sportId, Long.MAX_VALUE, null, 0, 10, "id", "asc")
                        .getTotalElements());
        assertEquals(
                0,
                service.searchCourtSummaries("missing", null, null, null, 0, 10, "id", "asc")
                        .getTotalElements());
        var beyondLast =
                service.searchCourtSummaries("", null, null, "AVAILABLE", 9, 1, "id", "asc");
        assertTrue(beyondLast.isEmpty());
        assertEquals(2, beyondLast.getTotalElements());
    }

    @Test
    void detailProjectsWithoutEntityLoadsAndRetainsNotFoundBehavior() {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        long loadedBefore = statistics.getEntityLoadCount();
        var summary = service.getCourtSummary(alphaId);
        assertEquals(alphaId, summary.getId());
        assertEquals("Alpha", summary.getName());
        assertEquals(venueId, summary.getVenueId());
        assertEquals(sportId, summary.getSportId());
        assertThrows(
                ResourceNotFoundException.class, () -> service.getCourtSummary(Long.MAX_VALUE));
        assertEquals(loadedBefore, statistics.getEntityLoadCount());
    }

    @Test
    void summaryRetainsSortWhitelistValidation() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.searchCourtSummaries(
                                "", null, null, null, 0, 10, "owner.passwordHash", "asc"));
    }

    private Long court(String name, String description, String status, Venue venue, Sport sport) {
        Court court = new Court();
        court.setName(name);
        court.setDescription(description);
        court.setStatus(status);
        court.setVenue(venue);
        court.setSport(sport);
        entityManager.persist(court);
        return court.getId();
    }
}
