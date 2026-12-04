package com.sporthub.repository;

import com.sporthub.dto.request.CourtSearchRequest;
import com.sporthub.dto.request.CourtRequest;
import com.sporthub.dto.request.CourtScheduleRequest;
import jakarta.validation.Validation;
import com.sporthub.dto.request.GenerateCourtPricesRequest;
import com.sporthub.dto.request.TimeSlotRequest;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.service.*;
import com.sporthub.entity.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(
        showSql = false,
        properties = {
            "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
@Import({
    CourtCatalogRepository.class,
    CourtPriceService.class,
    TimeSlotService.class,
    VenueService.class,
    CourtService.class,
    CourtScheduleService.class,
    AvailabilityService.class,
    BookingTime.class,
    CourtCatalogService.class
})
class CourtCatalogRepositoryTest {
    @org.springframework.boot.test.mock.mockito.MockBean private ContractScope contractScope;
    @Autowired private CourtCatalogRepository repository;
    @Autowired private EntityManager entityManager;
    @Autowired private CourtPriceService priceService;
    @Autowired private TimeSlotService slotService;
    @Autowired private TimeSlotRepository slotRepository;
    @Autowired private CourtPriceRepository priceRepository;
    @Autowired private VenueService venueService;
    @Autowired private CourtService courtService;
    @Autowired private CourtScheduleService scheduleService;
    @Autowired private AvailabilityService availabilityService;
    @Autowired private CourtCatalogService catalogService;
    private final LocalDate date = LocalDate.of(2026, 11, 16);
    private Venue venue;
    private Sport sport;
    private TimeSlot slot;
    private Long ownerId;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setUsername("owner");
        owner.setEmail("owner@example.test");
        owner.setPasswordHash("test-only");
        entityManager.persist(owner);
        ownerId = owner.getId();
        venue = new Venue();
        venue.setOwner(owner);
        venue.setName("Venue");
        venue.setAddress("Test road");
        venue.setCity("Test City");
        venue.setOpenTime(LocalTime.of(6, 0));
        venue.setCloseTime(LocalTime.of(22, 0));
        entityManager.persist(venue);
        sport = new Sport();
        sport.setName("Test Sport");
        sport.setDefaultMatchDurationMinutes(60);
        entityManager.persist(sport);
        slot = new TimeSlot();
        slot.setStartTime(LocalTime.of(8, 0));
        slot.setEndTime(LocalTime.of(9, 0));
        entityManager.persist(slot);
    }

    @Test
    void courtHourlyPriceInitializesAndUpdatesSlotPrices() {
        var peakSlot = new TimeSlot();
        peakSlot.setStartTime(LocalTime.of(18, 0));
        peakSlot.setEndTime(LocalTime.of(18, 30));
        entityManager.persist(peakSlot);

        CourtRequest request = new CourtRequest();
        request.setVenueId(venue.getId());
        request.setSportId(sport.getId());
        request.setName("Priced court");
        request.setPricePerHour(new BigDecimal("125000.50"));
        request.setPeakPricePerHour(new BigDecimal("180000.75"));
        request.setPeakStartTime(LocalTime.of(18, 0));
        request.setPeakEndTime(LocalTime.of(22, 0));

        var created = courtService.createCourt(ownerId, request);
        var initialPrices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(
                        created.getId());
        assertEquals(2, initialPrices.size());
        assertEquals(0, new BigDecimal("125000.50").compareTo(initialPrices.getFirst().getPrice()));
        assertEquals(0, new BigDecimal("90000.38").compareTo(initialPrices.getLast().getPrice()));
        assertEquals(0, new BigDecimal("125000.50").compareTo(created.getPricePerHour()));
        assertEquals(0, new BigDecimal("180000.75").compareTo(created.getPeakPricePerHour()));
        entityManager.flush();
        entityManager.clear();

        BigDecimal stored =
                (BigDecimal)
                        entityManager
                                .createNativeQuery(
                                        "select price_per_hour from courts where id = :id")
                                .setParameter("id", created.getId())
                                .getSingleResult();
        assertEquals(0, new BigDecimal("125000.50").compareTo(stored));
        assertEquals(
                0, stored.compareTo(courtService.getCourtById(created.getId()).getPricePerHour()));
        BigDecimal storedPeak =
                (BigDecimal)
                        entityManager
                                .createNativeQuery(
                                        "select peak_price_per_hour from courts where id = :id")
                                .setParameter("id", created.getId())
                                .getSingleResult();
        assertEquals(0, new BigDecimal("180000.75").compareTo(storedPeak));
        assertEquals(
                0,
                storedPeak.compareTo(
                        courtService.getCourtById(created.getId()).getPeakPricePerHour()));
        assertEquals(
                LocalTime.of(18, 0), courtService.getCourtById(created.getId()).getPeakStartTime());
        assertEquals(
                LocalTime.of(22, 0), courtService.getCourtById(created.getId()).getPeakEndTime());

        request.setPricePerHour(BigDecimal.ZERO);
        request.setPeakPricePerHour(BigDecimal.ZERO);
        request.setPeakStartTime(LocalTime.of(16, 0));
        request.setPeakEndTime(LocalTime.of(20, 0));
        var updated = courtService.updateCourt(ownerId, created.getId(), request);
        assertEquals(0, BigDecimal.ZERO.compareTo(updated.getPricePerHour()));
        assertEquals(0, BigDecimal.ZERO.compareTo(updated.getPeakPricePerHour()));
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                0,
                BigDecimal.ZERO.compareTo(
                        courtService.getCourtById(created.getId()).getPricePerHour()));
        assertEquals(
                0,
                BigDecimal.ZERO.compareTo(
                        courtService.getCourtById(created.getId()).getPeakPricePerHour()));
        assertEquals(
                LocalTime.of(16, 0), courtService.getCourtById(created.getId()).getPeakStartTime());
        assertEquals(
                LocalTime.of(20, 0), courtService.getCourtById(created.getId()).getPeakEndTime());
        var updatedPrices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(
                        created.getId());
        assertEquals(2, updatedPrices.size());
        assertEquals(0, BigDecimal.ZERO.compareTo(updatedPrices.getFirst().getPrice()));

        updatedPrices.getFirst().setPrice(new BigDecimal("50000"));
        request.setApplyPricing(false);
        request.setName("Renamed court");
        request.setStatus("MAINTENANCE");
        courtService.updateCourt(ownerId, created.getId(), request);
        entityManager.flush();
        assertEquals("MAINTENANCE", courtService.getCourtById(created.getId()).getStatus());
        assertEquals(0, new BigDecimal("50000").compareTo(updatedPrices.getFirst().getPrice()));

        request.setApplyPricing(true);
        request.setStatus("AVAILABLE");
        courtService.updateCourt(ownerId, created.getId(), request);
        entityManager.flush();
        entityManager.clear();
        var reappliedPrices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(
                        created.getId());
        assertEquals("AVAILABLE", courtService.getCourtById(created.getId()).getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(reappliedPrices.getFirst().getPrice()));
    }

    @Test
    void courtHourlyPriceRejectsMissingNegativeOrOutOfRangeAmounts() {
        CourtRequest request = new CourtRequest();
        request.setVenueId(venue.getId());
        request.setSportId(sport.getId());
        request.setName("Priced court");
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertFalse(validator.validate(request).isEmpty());
            request.setPeakPricePerHour(BigDecimal.ZERO);
            for (String amount : new String[] {"-0.01", "10000000000", "1.001"}) {
                request.setPricePerHour(new BigDecimal(amount));
                assertFalse(validator.validate(request).isEmpty(), amount);
            }
            for (String amount : new String[] {"0", "125000.50", "9999999999.99"}) {
                request.setPricePerHour(new BigDecimal(amount));
                assertTrue(validator.validate(request).isEmpty(), amount);
            }
            request.setPricePerHour(BigDecimal.ZERO);
            request.setPeakPricePerHour(null);
            assertFalse(validator.validate(request).isEmpty());
            for (String amount : new String[] {"-0.01", "10000000000", "1.001"}) {
                request.setPeakPricePerHour(new BigDecimal(amount));
                assertFalse(validator.validate(request).isEmpty(), amount);
            }
            for (String amount : new String[] {"0", "180000.75", "9999999999.99"}) {
                request.setPeakPricePerHour(new BigDecimal(amount));
                assertTrue(validator.validate(request).isEmpty(), amount);
            }
            request.setPeakStartTime(LocalTime.of(22, 0));
            assertFalse(validator.validate(request).isEmpty());
            request.setPeakStartTime(null);
            assertFalse(validator.validate(request).isEmpty());
        }
    }

    @Test
    void savingWeekSupportsRequiredLegacyAvailabilityColumn() {
        Court court = new Court();
        court.setName("Scheduled court");
        court.setVenue(venue);
        court.setSport(sport);
        entityManager.persist(court);
        entityManager.flush();
        Long courtId = court.getId();
        var week =
                IntStream.rangeClosed(1, 7)
                        .mapToObj(
                                day -> {
                                    CourtScheduleRequest request = new CourtScheduleRequest();
                                    request.setDayOfWeek(day);
                                    request.setOpenTime(LocalTime.of(6, 0));
                                    request.setCloseTime(LocalTime.of(22, 0));
                                    request.setIsActive(true);
                                    return request;
                                })
                        .toList();

        assertEquals(7, scheduleService.updateSchedules(ownerId, courtId, week).size());
        entityManager.flush();
        entityManager.clear();
        Number active =
                (Number)
                        entityManager
                                .createNativeQuery(
                                        "select count(*) from court_schedules where court_id = :id and available = true and is_active = true")
                                .setParameter("id", courtId)
                                .getSingleResult();
        assertEquals(7, active.intValue());

        week.get(0).setIsActive(false);
        scheduleService.updateSchedules(ownerId, courtId, week);
        entityManager.flush();
        entityManager.clear();
        Number inactive =
                (Number)
                        entityManager
                                .createNativeQuery(
                                        "select count(*) from court_schedules where court_id = :id and day_of_week = 1 and available = false and is_active = false")
                                .setParameter("id", courtId)
                                .getSingleResult();
        assertEquals(1, inactive.intValue());
        assertEquals(7, scheduleService.getSchedules(courtId).size());
        assertFalse(scheduleService.getSchedules(courtId).get(0).getIsActive());
    }

    @Test
    void legacyInactiveScheduleIsReadAndBothFlagsAreUpdatedTogether() {
        Court court = court("Legacy schedule", null, false);
        entityManager.flush();
        Long courtId = court.getId();
        entityManager
                .createNativeQuery(
                        "update court_schedules set is_active = null, available = false where court_id = :id")
                .setParameter("id", courtId)
                .executeUpdate();
        entityManager.clear();

        assertFalse(scheduleService.getSchedules(courtId).get(0).getIsActive());
        CourtSchedule schedule =
                entityManager
                        .createQuery(
                                "select s from CourtSchedule s where s.court.id = :id",
                                CourtSchedule.class)
                        .setParameter("id", courtId)
                        .getSingleResult();
        schedule.setIsActive(true);
        entityManager.flush();
        entityManager.clear();
        Number active =
                (Number)
                        entityManager
                                .createNativeQuery(
                                        "select count(*) from court_schedules where court_id = :id and available = true and is_active = true")
                                .setParameter("id", courtId)
                                .getSingleResult();
        assertEquals(1, active.intValue());
    }

    @Test
    void savedWeekGeneratesNormalAndPeakPricesVisibleInAvailability() {
        Court court = court("Schedule flow", null, false);
        Long courtId = court.getId();
        CourtScheduleRequest schedule = new CourtScheduleRequest();
        schedule.setDayOfWeek(1);
        schedule.setOpenTime(LocalTime.of(16, 0));
        schedule.setCloseTime(LocalTime.of(18, 0));
        schedule.setIsActive(true);
        scheduleService.updateSchedules(ownerId, courtId, java.util.List.of(schedule));
        entityManager.flush();
        entityManager.clear();

        GenerateCourtPricesRequest request = new GenerateCourtPricesRequest();
        request.setDurationMinutes(30);
        request.setBasePrice(new BigDecimal("50000"));
        request.setPeakPrice(new BigDecimal("75000"));
        request.setPeakStartTime(LocalTime.of(17, 0));
        request.setPeakEndTime(LocalTime.of(18, 30));
        var generated = priceService.generatePrices(ownerId, courtId, request);
        assertEquals(4, generated.size());
        assertEquals(
                2,
                generated.stream()
                        .filter(price -> price.getPrice().compareTo(new BigDecimal("50000")) == 0)
                        .count());
        assertEquals(
                2,
                generated.stream()
                        .filter(price -> price.getPrice().compareTo(new BigDecimal("75000")) == 0)
                        .count());
        entityManager.flush();
        entityManager.clear();
        assertEquals(4, availabilityService.getAvailableSlots(courtId, null, date).size());
        assertEquals(4, priceService.getPrices(courtId).size());
        assertEquals(LocalTime.of(17, 0), courtService.getCourtById(courtId).getPeakStartTime());
        assertEquals(LocalTime.of(18, 30), courtService.getCourtById(courtId).getPeakEndTime());
    }

    private Court court(String name, String amount, boolean specific) {
        Court court = new Court();
        court.setVenue(venue);
        court.setSport(sport);
        court.setName(name);
        court.setCapacity(4);
        court.setCourtType("Indoor");
        entityManager.persist(court);
        CourtSchedule schedule = new CourtSchedule();
        schedule.setCourt(court);
        schedule.setDayOfWeek(1);
        schedule.setOpenTime(LocalTime.of(6, 0));
        schedule.setCloseTime(LocalTime.of(22, 0));
        entityManager.persist(schedule);
        court.getSchedules().add(schedule);
        if (amount != null) price(court, amount, specific ? 1 : null);
        return court;
    }

    private void price(Court court, String amount, Integer day) {
        CourtPrice price = new CourtPrice();
        price.setCourt(court);
        price.setTimeSlot(slot);
        price.setDayOfWeek(day);
        price.setPrice(new BigDecimal(amount));
        entityManager.persist(price);
    }

    @Test
    void generatedPricesUsePeakHoursPreserveOtherDaysAndHonorDates() {
        Court court = court("Generated", "100", false);
        price(court, "999", 2);
        GenerateCourtPricesRequest request = new GenerateCourtPricesRequest();
        request.setBasePrice(new BigDecimal("80"));
        request.setPeakPrice(new BigDecimal("120"));
        request.setDayOfWeek(1);
        request.setEffectiveFrom(date);
        request.setEffectiveTo(date);
        var generated = priceService.generatePrices(ownerId, court.getId(), request);
        assertEquals(16, generated.size());
        assertTrue(
                generated.stream()
                        .allMatch(
                                item ->
                                        item.getDayOfWeek() == 1
                                                && date.equals(item.getEffectiveFrom())));
        assertEquals(
                0,
                new BigDecimal("120")
                        .compareTo(
                                generated.stream()
                                        .filter(
                                                item ->
                                                        item.getSlotStartTime()
                                                                .equals(LocalTime.of(18, 0)))
                                        .findFirst()
                                        .orElseThrow()
                                        .getPrice()));
        assertTrue(
                priceRepository
                        .findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(court.getId())
                        .stream()
                        .anyMatch(
                                item ->
                                        Integer.valueOf(2).equals(item.getDayOfWeek())
                                                && new BigDecimal("999").compareTo(item.getPrice())
                                                        == 0));
        assertEquals(
                0,
                new BigDecimal("80")
                        .compareTo(
                                availabilityService
                                        .getAvailableSlots(court.getId(), null, date)
                                        .stream()
                                        .filter(
                                                item ->
                                                        item.getStartTime()
                                                                .equals(LocalTime.of(8, 0)))
                                        .findFirst()
                                        .orElseThrow()
                                        .getPrice()));
    }

    @Test
    void generatingTwiceReplacesOnlyTargetGroupWithoutDuplicates() {
        Court court = court("Generated", "100", false);
        GenerateCourtPricesRequest request = new GenerateCourtPricesRequest();
        request.setBasePrice(BigDecimal.ZERO);
        request.setDurationMinutes(90);
        priceService.generatePrices(ownerId, court.getId(), request);
        priceService.generatePrices(ownerId, court.getId(), request);
        assertEquals(
                10,
                priceRepository
                        .findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(court.getId())
                        .size());
    }

    @Test
    void linkedTimeSlotsCannotBeEditedOrDeactivated() {
        court("Configured", "100", false);
        TimeSlotRequest request = new TimeSlotRequest();
        request.setStartTime(LocalTime.of(8, 0));
        request.setEndTime(LocalTime.of(9, 30));
        assertThrows(ConflictException.class, () -> slotService.update(slot.getId(), request));
    }

    @Test
    void unusedSlotCanBeSoftDeletedAndReactivatedWithoutLosingId() {
        slotService.deactivate(slot.getId());
        assertEquals("INACTIVE", slotRepository.findById(slot.getId()).orElseThrow().getStatus());
        TimeSlotRequest request = new TimeSlotRequest();
        request.setStartTime(slot.getStartTime());
        request.setEndTime(slot.getEndTime());
        assertEquals(slot.getId(), slotService.update(slot.getId(), request).getId());
    }

    @Test
    void standardsAreIdempotentAndDoNotReactivateInactiveSlots() {
        slotService.deactivate(slot.getId());
        assertEquals(61, slotService.generateStandards());
        assertEquals(0, slotService.generateStandards());
        assertEquals("INACTIVE", slotRepository.findById(slot.getId()).orElseThrow().getStatus());
    }

    @Test
    void ownerCanChangeStatusesAndPublicCatalogReflectsThem() {
        Court court = court("Status", "100", false);
        courtService.updateStatus(ownerId, court.getId(), "MAINTENANCE");
        assertTrue(availabilityService.getAvailableSlots(court.getId(), null, date).isEmpty());
        courtService.updateStatus(ownerId, court.getId(), "AVAILABLE");
        venueService.updateStatus(ownerId, venue.getId(), "INACTIVE");
        assertEquals(
                0,
                repository
                        .search(new CourtSearchRequest(), date, PageRequest.of(0, 12))
                        .getTotalElements());
        venueService.updateStatus(ownerId, venue.getId(), "ACTIVE");
        assertEquals(
                1,
                repository
                        .search(new CourtSearchRequest(), date, PageRequest.of(0, 12))
                        .getTotalElements());
    }

    @Test
    void otherOwnerCannotGeneratePrices() {
        Court court = court("Owned", "100", false);
        GenerateCourtPricesRequest request = new GenerateCourtPricesRequest();
        request.setBasePrice(BigDecimal.TEN);
        assertThrows(
                ForbiddenException.class,
                () -> priceService.generatePrices(ownerId + 100, court.getId(), request));
    }

    @Test
    void priceSortAndCountUseTheEffectiveSpecificPrice() {
        Court expensive = court("A", "150", true);
        price(expensive, "50", null);
        court("B", "90", false);
        CourtSearchRequest request = new CourtSearchRequest();
        request.setSortBy("price");
        var result = repository.search(request, date, PageRequest.of(0, 1));
        assertEquals(2, result.getTotalElements());
        assertEquals("B", result.getContent().get(0).court().getName());
        assertEquals(0, new BigDecimal("90").compareTo(result.getContent().get(0).minPrice()));
        request.setMaxPrice(new BigDecimal("100"));
        result = repository.search(request, date, PageRequest.of(0, 12));
        assertEquals(1, result.getTotalElements());
        assertEquals("B", result.getContent().get(0).court().getName());
    }

    @Test
    void statusChangesRequireOwnershipAndValidStatus() {
        Court court = court("A", "100", false);
        assertThrows(
                ForbiddenException.class,
                () -> venueService.updateStatus(ownerId + 100, venue.getId(), "INACTIVE"));
        assertThrows(
                ForbiddenException.class,
                () -> courtService.updateStatus(ownerId + 100, court.getId(), "INACTIVE"));
        assertThrows(
                IllegalArgumentException.class,
                () -> venueService.updateStatus(ownerId, venue.getId(), "DELETED"));
        assertThrows(
                IllegalArgumentException.class,
                () -> courtService.updateStatus(ownerId, court.getId(), "DELETED"));
        assertEquals("ACTIVE", venue.getStatus());
        assertEquals("AVAILABLE", court.getStatus());
    }

    @Test
    void generatorRejectsInactiveSlotsWithoutReplacingPrices() {
        Court court = court("A", "100", false);
        var originalPrice =
                priceRepository
                        .findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(court.getId())
                        .get(0);
        Long originalPriceId = originalPrice.getId();
        slot.setStatus("INACTIVE");
        GenerateCourtPricesRequest request = new GenerateCourtPricesRequest();
        request.setBasePrice(BigDecimal.TEN);
        ConflictException error =
                assertThrows(
                        ConflictException.class,
                        () -> priceService.generatePrices(ownerId, court.getId(), request));
        assertTrue(error.getMessage().contains("08:00 - 09:00 (ID " + slot.getId() + ")"));
        assertTrue(error.getMessage().contains("Quản lý danh mục khung giờ dùng chung"));
        var remainingPrices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(court.getId());
        assertEquals(1, remainingPrices.size());
        assertEquals(originalPriceId, remainingPrices.get(0).getId());
        assertEquals(0, new BigDecimal("100").compareTo(remainingPrices.get(0).getPrice()));
        assertEquals("INACTIVE", slotRepository.findById(slot.getId()).orElseThrow().getStatus());
    }

    @Test
    void catalogRejectsInvalidRangesBeforeQuerying() {
        CourtSearchRequest request = new CourtSearchRequest();
        request.setStartTime(LocalTime.of(8, 0));
        assertThrows(IllegalArgumentException.class, () -> catalogService.search(request));
        request.setStartTime(null);
        request.setMinPrice(new BigDecimal("200"));
        request.setMaxPrice(new BigDecimal("100"));
        assertThrows(IllegalArgumentException.class, () -> catalogService.search(request));
        request.setMinPrice(null);
        request.setMaxPrice(null);
        request.setMinCapacity(0);
        assertThrows(IllegalArgumentException.class, () -> catalogService.search(request));
    }

    @Test
    void locationCapacityAndTimeWindowApplyBeforePagination() {
        court("A", "100", false);
        CourtSearchRequest request = new CourtSearchRequest();
        request.setCity("test city");
        request.setMinCapacity(4);
        request.setDate(date);
        request.setStartTime(LocalTime.of(8, 0));
        request.setEndTime(LocalTime.of(9, 0));
        assertEquals(1, repository.search(request, date, PageRequest.of(0, 12)).getTotalElements());
        request.setEndTime(LocalTime.of(8, 30));
        assertEquals(0, repository.search(request, date, PageRequest.of(0, 12)).getTotalElements());
    }

    @Test
    void unavailableVenueAndCourtAreExcluded() {
        Court court = court("A", "100", false);
        court.setStatus("MAINTENANCE");
        assertEquals(
                0,
                repository
                        .search(new CourtSearchRequest(), date, PageRequest.of(0, 12))
                        .getTotalElements());
        court.setStatus("AVAILABLE");
        venue.setStatus("INACTIVE");
        assertEquals(
                0,
                repository
                        .search(new CourtSearchRequest(), date, PageRequest.of(0, 12))
                        .getTotalElements());
    }

    @Test
    void unpricedCourtSortsLastAndIsExcludedWhenDateIsRequested() {
        court("Unpriced", null, false);
        court("Priced", "100", false);
        CourtSearchRequest request = new CourtSearchRequest();
        request.setSortBy("price");
        request.setDirection("desc");
        var result = repository.search(request, date, PageRequest.of(0, 12));
        assertEquals("Priced", result.getContent().get(0).court().getName());
        assertNull(result.getContent().get(1).minPrice());
        request.setDate(date);
        assertEquals(1, repository.search(request, date, PageRequest.of(0, 12)).getTotalElements());
    }
}
