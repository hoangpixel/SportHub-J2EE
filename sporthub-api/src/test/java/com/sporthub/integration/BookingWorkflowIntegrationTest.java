package com.sporthub.integration;

import com.sporthub.controller.AdminSportController;
import com.sporthub.controller.BookingController;
import com.sporthub.controller.SportController;
import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.request.CreatePaymentRequest;
import com.sporthub.dto.request.CreateReviewRequest;
import com.sporthub.dto.request.SportRequest;
import com.sporthub.enums.SportStatus;
import com.sporthub.dto.request.CreateVoucherRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentMethod;
import com.sporthub.enums.DiscountType;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.BookingApiExceptionHandler;
import com.sporthub.exception.GlobalExceptionHandler;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.repository.BookingRefundRequestRepository;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.ReviewRepository;
import com.sporthub.repository.VoucherUsageRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DataJpaTest(
        showSql = false,
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "sporthub.payment.mock-enabled=true"
        })
@Import({
    SportService.class,
    BookingService.class,
    BookingQuoteService.class,
    BookingAvailabilityService.class,
    BookingTime.class,
    PaymentService.class,
    ReviewService.class,
    VoucherService.class,
    DashboardService.class,
    BookingCancellationService.class,
    BookingRefundPolicy.class,
    BookingRefundService.class,
    BookingRefundRequestRepository.class,
    ReviewManagementService.class
})
class BookingWorkflowIntegrationTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 5, 10, 0);
    @Autowired private EntityManager entityManager;
    @Autowired private SportService sportService;
    @Autowired private BookingQuoteService bookingQuoteService;
    @Autowired private BookingAvailabilityService bookingAvailabilityService;
    @MockBean private AzureBlobStorageService azureBlobStorageService;
    @Autowired private BookingService bookingService;
    @Autowired private PaymentService paymentService;
    @Autowired private ReviewService reviewService;
    @Autowired private ReviewManagementService reviewManagementService;
    @Autowired private BookingDetailRepository detailRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private CourtRepository courtRepository;
    @Autowired private ReviewRepository reviewRepository;
    @Autowired private VoucherService voucherService;
    @Autowired private VoucherUsageRepository voucherUsageRepository;
    @Autowired private DashboardService dashboardService;
    @Autowired private BookingCancellationService cancellationService;
    @MockBean private AuthHelper authHelper;
    @SpyBean private BookingTime bookingTime;
    private User booker;
    private User owner;
    private Court court;
    private TimeSlot slot;
    private LocalDate date;

    @BeforeEach
    void setUp() {
        doReturn(NOW).when(bookingTime).now();
        owner = user("owner");
        booker = user("booker");
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        Sport sport = new Sport();
        sport.setName("Badminton");
        sport.setDefaultMatchDurationMinutes(30);
        entityManager.persist(sport);
        Venue venue = new Venue();
        venue.setOwner(owner);
        venue.setName("Demo venue");
        venue.setAddress("Demo address");
        entityManager.persist(venue);
        court = new Court();
        court.setVenue(venue);
        court.setSport(sport);
        court.setName("Demo court");
        entityManager.persist(court);
        slot = new TimeSlot();
        slot.setStartTime(LocalTime.of(18, 0));
        slot.setEndTime(LocalTime.of(19, 0));
        entityManager.persist(slot);
        date = NOW.toLocalDate().plusDays(1);
        CourtSchedule schedule = new CourtSchedule();
        schedule.setCourt(court);
        schedule.setDayOfWeek(date.getDayOfWeek().getValue());
        schedule.setOpenTime(LocalTime.of(6, 0));
        schedule.setCloseTime(LocalTime.of(23, 0));
        entityManager.persist(schedule);
        CourtPrice price = new CourtPrice();
        price.setCourt(court);
        price.setTimeSlot(slot);
        price.setPrice(new BigDecimal("100000.00"));
        entityManager.persist(price);
        entityManager.flush();
    }

    private User user(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash("test-hash");
        entityManager.persist(user);
        return user;
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void moderationHidesPublicContentWithoutChangingRatingOrHistory() {
        Long bookingId = createBooking();
        pay(bookingId);
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        doReturn(date.atTime(20, 0)).when(bookingTime).now();
        bookingService.completeBooking(bookingId);
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        CreateReviewRequest request = new CreateReviewRequest();
        request.setBookingId(bookingId);
        request.setCourtId(court.getId());
        request.setRating(4);
        request.setComment("Original review");
        Long reviewId = reviewService.createReview(request).id();
        entityManager.flush();
        entityManager.clear();
        assertEquals(1, reviewManagementService.mine(0, 10).getTotalElements());
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertEquals(1, reviewManagementService.ownerReviews(0, 10).getTotalElements());
        assertTrue(reviewManagementService.mine(0, 10).isEmpty());
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        assertTrue(reviewManagementService.ownerReviews(0, 10).isEmpty());
        long venueId = court.getVenue().getId();
        assertTrue(reviewManagementService.ownerVenueReviews(venueId, 0, 10).isEmpty());

        reviewManagementService.updateStatus(reviewId, "HIDDEN");
        entityManager.flush();
        entityManager.clear();
        assertTrue(reviewService.getCourtReviews(court.getId(), 0, 10).isEmpty());
        assertEquals(4.0, reviewService.getAverageRating(court.getId()));
        var venueRating = reviewService.getVenueRating(venueId);
        assertEquals(1, venueRating.reviewCount());
        assertEquals(0, venueRating.publicReviewCount());
        assertEquals(4.0, venueRating.averageRating());
        assertEquals(
                venueRating,
                reviewRepository.venueRatings(List.of(court.getVenue().getId())).getFirst());
        assertTrue(
                reviewService.getCommunityReviews().stream()
                        .noneMatch(review -> review.id().equals(reviewId)));
        assertEquals(
                "HIDDEN", reviewManagementService.mine(0, 10).getContent().getFirst().status());
        assertEquals(
                "HIDDEN",
                reviewManagementService.adminReviews(0, 10).getContent().getFirst().status());
        assertEquals(
                "HIDDEN",
                reviewManagementService
                        .adminVenueReviews(venueId, 0, 10)
                        .getContent()
                        .getFirst()
                        .status());
        assertTrue(reviewManagementService.adminVenueReviews(Long.MAX_VALUE, 0, 10).isEmpty());
        assertThrows(ConflictException.class, () -> reviewService.createReview(request));
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertEquals(
                "HIDDEN",
                reviewManagementService
                        .ownerVenueReviews(venueId, 0, 10)
                        .getContent()
                        .getFirst()
                        .status());
        assertEquals(1, dashboardService.ownerDashboard().reviewCount());
        assertEquals(4.0, dashboardService.ownerDashboard().averageRating());

        reviewManagementService.updateStatus(reviewId, "VISIBLE");
        entityManager.flush();
        entityManager.clear();
        assertEquals(1, reviewService.getCourtReviews(court.getId(), 0, 10).getTotalElements());
        assertEquals(4.0, reviewService.getAverageRating(court.getId()));
        assertEquals(1, reviewService.getVenueRating(court.getVenue().getId()).reviewCount());
        assertEquals(1, reviewService.getVenueRating(court.getVenue().getId()).publicReviewCount());
        assertEquals(4.0, reviewService.getVenueRating(court.getVenue().getId()).averageRating());
        assertEquals(1, dashboardService.ownerDashboard().reviewCount());
        assertEquals(4.0, dashboardService.ownerDashboard().averageRating());
        assertEquals(
                "Original review",
                reviewManagementService.adminReviews(0, 10).getContent().getFirst().comment());
    }

    private Booking aggregateBooking(Court target, BookingStatus status, TimeSlot... slots) {
        Booking booking = new Booking();
        booking.setUser(booker);
        booking.setBookingCode("AGG-" + java.util.UUID.randomUUID());
        booking.setBookingDate(date);
        booking.setCreatedAt(NOW);
        booking.setSubtotal(new BigDecimal("100000.00").multiply(BigDecimal.valueOf(slots.length)));
        booking.setTotalAmount(booking.getSubtotal());
        booking.setStatus(status);
        for (TimeSlot selectedSlot : slots) {
            BookingDetail detail = new BookingDetail();
            detail.setBooking(booking);
            detail.setCourt(target);
            detail.setTimeSlot(selectedSlot);
            detail.setBookingDate(date);
            detail.setUnitPrice(new BigDecimal("100000.00"));
            booking.getDetails().add(detail);
        }
        entityManager.persist(booking);
        return booking;
    }

    private Court anotherCourt() {
        Court second = new Court();
        second.setVenue(court.getVenue());
        second.setSport(court.getSport());
        second.setName("Second court");
        entityManager.persist(second);
        return second;
    }

    @Test
    void topCourtsCountDistinctCompletedBookingsNotSlots() {
        Court second = anotherCourt();
        aggregateBooking(court, BookingStatus.COMPLETED, slot, extraSlot());
        aggregateBooking(court, BookingStatus.COMPLETED, slot);
        aggregateBooking(second, BookingStatus.COMPLETED, slot);
        aggregateBooking(second, BookingStatus.CONFIRMED, slot);
        aggregateBooking(second, BookingStatus.PENDING, slot);
        aggregateBooking(second, BookingStatus.CANCELLED, slot);
        entityManager.flush();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        var ranking = dashboardService.ownerTopCourts(1);
        assertEquals(1, ranking.size());
        assertEquals(court.getId(), ranking.getFirst().courtId());
        assertEquals(2L, ranking.getFirst().completedBookingCount());
        assertEquals(1L, dashboardService.ownerTopCourts(10).get(1).completedBookingCount());
    }

    @Test
    void topCourtsHaveStableTieBreakAndOwnerScope() {
        Court second = anotherCourt();
        aggregateBooking(second, BookingStatus.COMPLETED, slot);
        aggregateBooking(court, BookingStatus.COMPLETED, slot);
        entityManager.flush();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertEquals(court.getId(), dashboardService.ownerTopCourts(10).getFirst().courtId());
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        assertTrue(dashboardService.ownerTopCourts(10).isEmpty());
    }

    @Test
    void topCourtsReturnEmptyWhenNoBookingCompleted() {
        aggregateBooking(court, BookingStatus.CONFIRMED, slot);
        entityManager.flush();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertTrue(dashboardService.ownerTopCourts(5).isEmpty());
    }

    @Test
    void revenueGroupsByYearAndMonthAndRefundChangesOriginalPaymentMonth() {
        Booking earlier = aggregateBooking(court, BookingStatus.COMPLETED, slot);
        Booking later = aggregateBooking(court, BookingStatus.CANCELLED, slot);
        for (int year : List.of(2025, 2026)) {
            Payment payment = new Payment();
            payment.setBooking(year == 2025 ? earlier : later);
            payment.setUser(booker);
            payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
            payment.setAmount(new BigDecimal("90000.00"));
            payment.setTransactionCode("MOCK-AGG-" + year);
            payment.setCreatedAt(LocalDateTime.of(year, 1, 10, 12, 0));
            payment.setPaidAt(payment.getCreatedAt());
            payment.setStatus(
                    year == 2025
                            ? com.sporthub.enums.PaymentStatus.COMPLETED
                            : com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED);
            if (year == 2026) {
                payment.setRefundedAmount(new BigDecimal("18000.00"));
                payment.setRefundedAt(LocalDateTime.of(year, 2, 1, 12, 0));
                payment.setRefundTransactionCode("MOCK-REFUND-AGG");
            }
            entityManager.persist(payment);
        }
        entityManager.flush();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        var dashboard = dashboardService.ownerDashboard();
        assertEquals(new BigDecimal("180000.00"), dashboard.grossRevenue());
        assertEquals(new BigDecimal("18000.00"), dashboard.refundedAmount());
        assertEquals(new BigDecimal("162000.00"), dashboard.revenue());
        assertEquals(2, dashboard.monthlyRevenue().size());
        assertEquals(2026, dashboard.monthlyRevenue().getFirst().year());
        assertEquals(1, dashboard.monthlyRevenue().getFirst().month());
        assertEquals(new BigDecimal("72000.00"), dashboard.monthlyRevenue().getFirst().revenue());
        assertEquals(2025, dashboard.monthlyRevenue().get(1).year());
        assertEquals(new BigDecimal("90000.00"), dashboard.monthlyRevenue().get(1).revenue());
    }

    @Test
    void sportStatusFiltersNewSelectionsAndPreservesAnExistingBooking() throws Exception {
        Long existing = createBooking();
        Long sportId = court.getSport().getId();
        var mvc = MockMvcBuilders.standaloneSetup(
                        new AdminSportController(sportService),
                        new SportController(sportService),
                        new BookingController(bookingService, bookingAvailabilityService, cancellationService))
                .setControllerAdvice(new GlobalExceptionHandler(), new BookingApiExceptionHandler())
                .build();
        mvc.perform(put("/api/admin/sports/{id}", sportId)
                        .contentType("application/json")
                        .content("{\"name\":\"Badminton\",\"defaultMatchDurationMinutes\":30,\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));
        var sportEdit = new SportRequest();
        sportEdit.setName("Badminton");
        sportEdit.setDefaultMatchDurationMinutes(30);
        entityManager.clear();

        assertEquals(SportStatus.INACTIVE, sportService.getSportById(sportId).getStatus());
        assertTrue(sportService.getActiveSports("", 0, 10).isEmpty());
        mvc.perform(get("/api/sports").param("activeOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        assertEquals(1, sportService.getAllSports("", 0, 10).getTotalElements());
        assertEquals(existing, bookingService.getBooking(existing).id());
        var firstPage = org.springframework.data.domain.PageRequest.of(0, 10);
        assertTrue(courtRepository.searchBySportAvailability("", sportId, null, null, true, firstPage).isEmpty());
        assertEquals(1, courtRepository.search("", sportId, null, null, firstPage).getTotalElements());

        var request = new CreateBookingRequest();
        request.setCourtId(court.getId());
        request.setBookingDate(date.plusWeeks(1));
        request.setTimeSlotIds(List.of(slot.getId()));
        assertEquals("SPORT_INACTIVE",
                assertThrows(ConflictException.class, () -> bookingQuoteService.quoteFor(booker.getId(), request)).getMessage());
        mvc.perform(post("/api/bookings").contentType("application/json").content(
                        "{\"courtId\":%d,\"bookingDate\":\"%s\",\"timeSlotIds\":[%d]}"
                                .formatted(court.getId(), request.getBookingDate(), slot.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("SPORT_INACTIVE"));
        assertEquals(1, bookingRepository.count());

        var oldRequest = new SportRequest();
        oldRequest.setName("Badminton");
        oldRequest.setDefaultMatchDurationMinutes(30);
        assertEquals(SportStatus.INACTIVE, sportService.updateSport(sportId, oldRequest).getStatus());
        sportEdit.setStatus("ACTIVE");
        sportService.updateSport(sportId, sportEdit);
        assertEquals(1, sportService.getActiveSports("badminton", 0, 10).getTotalElements());
        assertEquals(1, courtRepository.searchBySportAvailability("", sportId, null, null, true, firstPage).getTotalElements());
        assertNotNull(bookingService.createBooking(request).id());
    }

    private Long createBooking() {
        return createBooking(null);
    }

    private Long createBooking(String voucherCode) {
        CreateBookingRequest request = new CreateBookingRequest();
        request.setCourtId(court.getId());
        request.setBookingDate(date);
        request.setTimeSlotIds(List.of(slot.getId()));
        request.setVoucherCode(voucherCode);
        return bookingService.createBooking(request).id();
    }

    private Long createVoucher(Integer globalLimit) {
        CreateVoucherRequest request = new CreateVoucherRequest();
        request.setCode("SAVE10");
        request.setDiscountType(DiscountType.PERCENTAGE);
        request.setDiscountValue(new BigDecimal("10"));
        request.setStartAt(NOW.minusDays(1));
        request.setEndAt(NOW.plusDays(1));
        request.setUsageLimit(globalLimit);
        return voucherService.create(request).id();
    }

    private void pay(Long bookingId) {
        CreatePaymentRequest request = new CreatePaymentRequest();
        request.setBookingId(bookingId);
        request.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        paymentService.createPayment(request);
        entityManager.flush();
    }

    @Test
    void freeDiscountedRefundKeepsOriginalPaidAtAndQ05ConsumedQuota() {
        Long voucherId = createVoucher(1);
        Long bookingId = createBooking("SAVE10");
        pay(bookingId);
        var originalPaidAt = NOW;
        doReturn(NOW.plusMinutes(20)).when(bookingTime).now();
        var free = cancellationService.quote(bookingId);
        assertEquals(100, free.refundPercentage());
        assertEquals(NOW.plusMinutes(20), free.freeCancellationUntil());
        doReturn(NOW.plusMinutes(20).plusSeconds(1)).when(bookingTime).now();

        assertEquals(100, cancellationService.quote(bookingId).refundPercentage());
        bookingService.cancelBooking(bookingId, free.refundAmount());
        entityManager.flush();
        entityManager.clear();
        var payment = paymentService.getMyPayments(0, 10).getContent().getFirst();
        assertEquals(new BigDecimal("90000.00"), payment.refundedAmount());
        assertEquals(originalPaidAt, payment.paidAt());
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        bookingTime.holdCutoff(bookingTime.now()),
                        bookingTime.now().toLocalDate(),
                        bookingTime.queryTime(bookingTime.now()),
                        bookingTime.now().minusMinutes(5).toLocalDate(),
                        bookingTime.now().minusMinutes(5).toLocalTime()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "15:59,16:20,60",
        "16:00,16:20,100",
        "17:45,17:52,100",
        "17:46,17:52,60",
        "16:00,17:00,80",
        "16:00,17:00:01,70",
        "16:00,17:50,70",
        "16:00,17:50:01,60"
    })
    void policyAQuoteAndPersistedRefundUseRealPaidAt(
            String paidTime, String cancelTime, int expected) {
        var paidAt = date.atTime(LocalTime.parse(paidTime));
        doReturn(paidAt).when(bookingTime).now();
        Long bookingId = createBooking();
        pay(bookingId);
        entityManager.clear();
        doReturn(date.atTime(LocalTime.parse(cancelTime))).when(bookingTime).now();
        var quote = cancellationService.quote(bookingId);
        assertEquals(expected, quote.refundPercentage());
        assertEquals(paidAt, quote.paidAt());
        assertEquals(BookingRefundPolicy.VERSION, quote.policyVersion());
        bookingService.cancelBooking(bookingId, quote.refundAmount());
        entityManager.flush();
        entityManager.clear();
        var payment = paymentService.getMyPayments(0, 10).getContent().getFirst();
        assertEquals(quote.refundAmount(), payment.refundedAmount());
        assertEquals(paidAt, payment.paidAt());
        assertEquals(
                expected == 100
                        ? com.sporthub.enums.PaymentStatus.REFUNDED
                        : com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED,
                payment.status());
        assertEquals(
                BookingStatus.CANCELLED,
                bookingRepository.findById(bookingId).orElseThrow().getStatus());
        assertFalse(
                detailRepository.overlaps(
                        court.getId(),
                        date,
                        slot.getStartTime(),
                        slot.getEndTime(),
                        bookingTime.holdCutoff(bookingTime.now()),
                        bookingTime.now(),
                        date,
                        bookingTime.queryTime(bookingTime.now()),
                        bookingTime.now().minusMinutes(5).toLocalDate(),
                        bookingTime.now().minusMinutes(5).toLocalTime()));
    }

    @Test
    void clockCrossingQuoteBoundaryCannotRefundLessWithoutNewConfirmation() {
        var paidAt = date.atTime(16, 0);
        doReturn(paidAt).when(bookingTime).now();
        Long bookingId = createBooking();
        pay(bookingId);
        doReturn(paidAt.plusMinutes(20)).when(bookingTime).now();
        var oldQuote = cancellationService.quote(bookingId);
        assertEquals(100, oldQuote.refundPercentage());
        doReturn(paidAt.plusMinutes(20).plusSeconds(1)).when(bookingTime).now();
        assertThrows(
                ConflictException.class,
                () -> bookingService.cancelBooking(bookingId, oldQuote.refundAmount()));
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                BookingStatus.CONFIRMED,
                bookingRepository.findById(bookingId).orElseThrow().getStatus());
        assertEquals(
                com.sporthub.enums.PaymentStatus.COMPLETED,
                paymentService.getMyPayments(0, 10).getContent().getFirst().status());
        var newQuote = cancellationService.quote(bookingId);
        assertEquals(80, newQuote.refundPercentage());
        bookingService.cancelBooking(bookingId, newQuote.refundAmount());
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                new BigDecimal("80000.00"),
                paymentService.getMyPayments(0, 10).getContent().getFirst().refundedAmount());
        assertEquals(paidAt, paymentService.getMyPayments(0, 10).getContent().getFirst().paidAt());
    }

    @Test
    void cancellationQuoteReadsDiscountedPaymentAfterReloadWithoutCancellingOrReleasingQuota() {
        Long voucherId = createVoucher(1);
        Long bookingId = createBooking("SAVE10");
        pay(bookingId);
        entityManager.clear();
        LocalDateTime quoteTime = date.atTime(12, 0);
        doReturn(quoteTime).when(bookingTime).now();

        var quote = cancellationService.quote(bookingId);

        assertEquals(new BigDecimal("90000.00"), quote.paidAmount());
        assertEquals(80, quote.refundPercentage());
        assertEquals(new BigDecimal("72000.00"), quote.refundAmount());
        assertEquals(new BigDecimal("18000.00"), quote.retainedAmount());
        assertTrue(quote.cancellationEnabled());
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                BookingStatus.CONFIRMED,
                bookingRepository.findById(bookingId).orElseThrow().getStatus());
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        quoteTime.minusMinutes(15),
                        date,
                        quoteTime.toLocalTime(), quoteTime.minusMinutes(5).toLocalDate(), quoteTime.minusMinutes(5).toLocalTime()));
        assertEquals(
                new BigDecimal("90000.00"),
                paymentService.getMyPayments(0, 10).getContent().getFirst().amount());
        assertEquals(
                BookingStatus.CANCELLED,
                bookingService.cancelBooking(bookingId, quote.refundAmount()).status());
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        quoteTime.minusMinutes(15),
                        date,
                        quoteTime.toLocalTime(), quoteTime.minusMinutes(5).toLocalDate(), quoteTime.minusMinutes(5).toLocalTime()));
        var refunded = paymentService.getMyPayments(0, 10).getContent().getFirst();
        assertEquals(new BigDecimal("72000.00"), refunded.refundedAmount());
        assertEquals(new BigDecimal("18000.00"), refunded.netAmount());
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        var dashboard = dashboardService.ownerDashboard();
        assertEquals(new BigDecimal("90000.00"), dashboard.grossRevenue());
        assertEquals(new BigDecimal("72000.00"), dashboard.refundedAmount());
        assertEquals(new BigDecimal("18000.00"), dashboard.revenue());
        assertEquals(new BigDecimal("18000.00"), dashboard.monthlyRevenue().getFirst().revenue());
    }

    @Test
    void unpaidCancellationQuoteAndExistingCancellationWorkAfterReload() {
        Long bookingId = createBooking();
        entityManager.clear();
        var quote = cancellationService.quote(bookingId);
        assertTrue(quote.cancellationEnabled());
        assertEquals(new BigDecimal("0.00"), quote.refundAmount());
        assertEquals(
                BookingStatus.CANCELLED,
                bookingService.cancelBooking(bookingId, quote.refundAmount()).status());
        entityManager.flush();
        entityManager.clear();
        assertThrows(ConflictException.class, () -> cancellationService.quote(bookingId));
    }

    @Test
    void courtOwnerCannotReadBookersCancellationQuoteAfterReload() {
        Long bookingId = createBooking();
        entityManager.clear();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertThrows(
                com.sporthub.exception.ForbiddenException.class,
                () -> cancellationService.quote(bookingId));
    }

    private TimeSlot extraSlot() {
        TimeSlot extra = new TimeSlot();
        extra.setStartTime(LocalTime.of(19, 0));
        extra.setEndTime(LocalTime.of(20, 0));
        entityManager.persist(extra);
        CourtPrice price = new CourtPrice();
        price.setCourt(court);
        price.setTimeSlot(extra);
        price.setPrice(new BigDecimal("100000.00"));
        entityManager.persist(price);
        entityManager.flush();
        return extra;
    }

    private boolean overlaps(LocalTime start, LocalTime end) {
        entityManager.flush();
        return detailRepository.overlaps(
                court.getId(),
                date,
                start,
                end,
                NOW.minusMinutes(15),
                NOW,
                NOW.toLocalDate(),
                NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), NOW.minusMinutes(5).toLocalTime());
    }

    @Test
    void bookingPaymentOwnerCompletionReviewRoundTrip() {
        Long bookingId = createBooking();
        entityManager.clear();
        CreatePaymentRequest paymentRequest = new CreatePaymentRequest();
        paymentRequest.setBookingId(bookingId);
        paymentRequest.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        assertEquals(
                new BigDecimal("100000.00"), paymentService.createPayment(paymentRequest).amount());
        entityManager.flush();
        entityManager.clear();
        assertEquals(
                BookingStatus.CONFIRMED,
                bookingRepository.findById(bookingId).orElseThrow().getStatus());
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        doReturn(date.atTime(19, 0)).when(bookingTime).now();
        assertEquals(BookingStatus.COMPLETED, bookingService.completeBooking(bookingId).status());
        entityManager.flush();
        entityManager.clear();
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        CreateReviewRequest reviewRequest = new CreateReviewRequest();
        reviewRequest.setBookingId(bookingId);
        reviewRequest.setCourtId(court.getId());
        reviewRequest.setRating(4);
        reviewRequest.setComment("Good court");
        assertEquals(4, reviewService.createReview(reviewRequest).rating());
        entityManager.flush();
        assertEquals(4.0, reviewRepository.averageRating(court.getId()));
    }

    @Test
    void overlapQueryRejectsContainmentAndPartialOverlapButAllowsAdjacentSlots() {
        createBooking();
        assertTrue(overlaps(LocalTime.of(18, 15), LocalTime.of(18, 45)));
        assertTrue(overlaps(LocalTime.of(17, 0), LocalTime.of(20, 0)));
        assertTrue(overlaps(LocalTime.of(18, 30), LocalTime.of(19, 30)));
        assertFalse(overlaps(LocalTime.of(19, 0), LocalTime.of(20, 0)));
        assertFalse(overlaps(LocalTime.of(17, 0), LocalTime.of(18, 0)));
    }

    @Test
    void cancelledBookingDoesNotOccupySlot() {
        Long bookingId = createBooking();
        bookingService.cancelBooking(bookingId);
        assertFalse(overlaps(slot.getStartTime(), slot.getEndTime()));
    }

    @Test
    void expiredPendingHoldDoesNotOccupySlot() {
        doReturn(NOW.minusMinutes(15)).when(bookingTime).now();
        createBooking();
        doReturn(NOW).when(bookingTime).now();
        assertFalse(overlaps(slot.getStartTime(), slot.getEndTime()));
    }

    @Test
    void secondBookingOfOccupiedSlotIsRejected() {
        createBooking();
        assertThrows(ConflictException.class, this::createBooking);
    }

    @Test
    void ownerListingDoesNotExposeAnotherOwnersBookings() {
        createBooking();
        assertEquals(
                1,
                bookingRepository
                        .findByOwnerId(
                                owner.getId(),
                                org.springframework.data.domain.PageRequest.of(0, 10))
                        .getTotalElements());
        assertEquals(
                0,
                bookingRepository
                        .findByOwnerId(
                                booker.getId(),
                                org.springframework.data.domain.PageRequest.of(0, 10))
                        .getTotalElements());
    }

    @Test
    void voucherIsReservedAndPaymentUsesDiscountedAmount() {
        Long voucherId = createVoucher(1);
        Long bookingId = createBooking(" save10 ");
        entityManager.flush();
        entityManager.clear();
        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        assertEquals(new BigDecimal("10000.00"), booking.getDiscountAmount());
        assertEquals(new BigDecimal("90000.00"), booking.getTotalAmount());
        assertEquals(voucherId, booking.getVoucher().getId());
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        NOW.minusMinutes(15),
                        NOW.toLocalDate(),
                        NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), NOW.minusMinutes(5).toLocalTime()));
        pay(bookingId);
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        assertEquals(new BigDecimal("90000.00"), dashboardService.ownerDashboard().revenue());
    }

    @Test
    void cancellationReleasesVoucherQuotaWithoutDeletingHistory() {
        Long voucherId = createVoucher(1);
        Long firstBooking = createBooking("SAVE10");
        bookingService.cancelBooking(firstBooking);
        createBooking("SAVE10");
        entityManager.flush();
        assertEquals(2, voucherUsageRepository.count());
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        NOW.minusMinutes(15),
                        NOW.toLocalDate(),
                        NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), NOW.minusMinutes(5).toLocalTime()));
    }

    @Test
    void expiredReservationReleasesQuotaAndCannotBePaidLater() {
        createVoucher(1);
        doReturn(NOW.minusMinutes(15)).when(bookingTime).now();
        Long expiredBooking = createBooking("SAVE10");
        doReturn(NOW).when(bookingTime).now();
        Long currentBooking = createBooking("SAVE10");
        pay(currentBooking);
        assertThrows(ConflictException.class, () -> pay(expiredBooking));
    }

    @Test
    void activeReservationBlocksAnotherBookingUsingLastVoucher() {
        createVoucher(1);
        createBooking("SAVE10");
        slot = extraSlot();
        assertThrows(ConflictException.class, () -> createBooking("SAVE10"));
    }

    @Test
    void perUserLimitAppliesEvenWithoutGlobalLimit() {
        createVoucher(null);
        createBooking("SAVE10");
        slot = extraSlot();
        assertThrows(ConflictException.class, () -> createBooking("SAVE10"));
    }

    @Test
    void dashboardDoesNotMultiplyPaymentsForMultiSlotBookingAndIsOwnerScoped() {
        TimeSlot extra = extraSlot();
        CreateBookingRequest request = new CreateBookingRequest();
        request.setCourtId(court.getId());
        request.setBookingDate(date);
        request.setTimeSlotIds(List.of(slot.getId(), extra.getId()));
        Long bookingId = bookingService.createBooking(request).id();
        pay(bookingId);
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        var ownerDashboard = dashboardService.ownerDashboard();
        assertEquals(1, ownerDashboard.bookingCount());
        assertEquals(new BigDecimal("200000.00"), ownerDashboard.revenue());
        assertEquals(1, ownerDashboard.monthlyRevenue().size());
        assertEquals(1L, ownerDashboard.monthlyRevenue().getFirst().paymentCount());
        assertEquals(2026, ownerDashboard.monthlyRevenue().getFirst().year());
        assertEquals(11, ownerDashboard.monthlyRevenue().getFirst().month());
        when(authHelper.getCurrentUserId()).thenReturn(booker.getId());
        assertEquals(0, dashboardService.ownerDashboard().bookingCount());
        assertEquals(BigDecimal.ZERO, dashboardService.ownerDashboard().revenue());
    }

    @Test
    void unpaidBookingDoesNotGenerateRevenue() {
        createBooking();
        when(authHelper.getCurrentUserId()).thenReturn(owner.getId());
        var dashboard = dashboardService.ownerDashboard();
        assertEquals(1, dashboard.bookingCount());
        assertEquals(BigDecimal.ZERO, dashboard.revenue());
        assertTrue(dashboard.monthlyRevenue().isEmpty());
        assertNull(dashboard.averageRating());
    }

    @Test
    void confirmedVoucherUsageStillCountsAfterPendingHoldWindow() {
        Long voucherId = createVoucher(1);
        pay(createBooking("SAVE10"));
        LocalDateTime later = NOW.plusMinutes(20);
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId,
                        null,
                        later.minusMinutes(15),
                        later.toLocalDate(),
                        later.toLocalTime(), later.minusMinutes(5).toLocalDate(), later.minusMinutes(5).toLocalTime()));
    }

    @Test
    void privateHoldAndVoucherSurviveTheStartButExpireAtTheGraceBoundary() {
        Long voucherId = createVoucher(1);
        date = NOW.toLocalDate();
        CourtSchedule todaySchedule = new CourtSchedule();
        todaySchedule.setCourt(court);
        todaySchedule.setDayOfWeek(date.getDayOfWeek().getValue());
        todaySchedule.setOpenTime(LocalTime.of(6, 0));
        todaySchedule.setCloseTime(LocalTime.of(23, 0));
        entityManager.persist(todaySchedule);
        doReturn(date.atTime(17, 55)).when(bookingTime).now();
        Long bookingId = createBooking("SAVE10");
        LocalDateTime start = date.atTime(18, 0);
        doReturn(start).when(bookingTime).now();
        assertEquals(start.plusMinutes(5), bookingService.getBooking(bookingId).expiresAt());
        assertThrows(ConflictException.class, () -> cancellationService.quote(bookingId));
        assertThrows(ConflictException.class, this::createBooking);
        assertEquals(
                1,
                voucherUsageRepository.countReserved(
                        voucherId, null, start.minusMinutes(15), date, start.toLocalTime(),
                        date, start.minusMinutes(5).toLocalTime()));
        var end = start.plusMinutes(5);
        assertEquals(
                0,
                voucherUsageRepository.countReserved(
                        voucherId, null, end.minusMinutes(15), date, end.toLocalTime(),
                        date, start.toLocalTime()));
        doReturn(end).when(bookingTime).now();
        assertThrows(ConflictException.class, () -> pay(bookingId));
    }
}
