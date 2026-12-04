package com.sporthub.controller;

import com.sporthub.config.SecurityConfig;
import com.sporthub.repository.TimeSlotRepository;
import com.sporthub.security.JwtAuthenticationFilter;
import com.sporthub.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.config.Customizer.withDefaults;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
            BookingController.class,
            PaymentController.class,
            PaymentManagementController.class,
            ReviewController.class,
            ReviewManagementController.class,
            PublicCourtDataController.class,
            VoucherController.class,
            DashboardController.class
        },
        excludeFilters =
                @ComponentScan.Filter(
                        type = FilterType.ASSIGNABLE_TYPE,
                        classes = {SecurityConfig.class, JwtAuthenticationFilter.class}))
@Import(BookingApiTest.TestSecurityConfiguration.class)
class BookingApiTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private BookingService bookingService;
    @MockBean private BookingCancellationService cancellationService;
    @MockBean private BookingAvailabilityService availabilityService;
    @MockBean private PaymentService paymentService;
    @MockBean private ReviewService reviewService;
    @MockBean private ReviewManagementService reviewManagementService;
    @MockBean private CourtScheduleService scheduleService;
    @MockBean private CourtPriceService priceService;
    @MockBean private AvailabilityService weeklyAvailabilityService;
    @MockBean private TimeSlotRepository timeSlotRepository;
    @MockBean private VoucherService voucherService;
    @MockBean private DashboardService dashboardService;

    private static final String BOOKING_BODY =
            """
            {"courtId":1,"bookingDate":"2030-01-01","timeSlotIds":[1],"bookingType":"PRIVATE"}
            """;

    @Test
    void anonymousCannotReadPrivateReviews() throws Exception {
        mockMvc.perform(get("/api/reviews/my")).andExpect(status().isUnauthorized());
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void ownReviewHistoryDelegatesPagination() throws Exception {
        mockMvc.perform(get("/api/reviews/my").param("page", "1").param("size", "5"))
                .andExpect(status().isOk());
        verify(reviewManagementService).mine(1, 5);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void customerCannotReadOwnerReviews() throws Exception {
        mockMvc.perform(get("/api/owner/reviews")).andExpect(status().isForbidden());
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWNER_DASHBOARD")
    void ownerCanReadScopedReviewList() throws Exception {
        mockMvc.perform(get("/api/owner/reviews")).andExpect(status().isOk());
        verify(reviewManagementService).ownerReviews(0, 10);
        mockMvc.perform(get("/api/owner/reviews").param("venueId", "12").param("page", "1"))
                .andExpect(status().isOk());
        verify(reviewManagementService).ownerVenueReviews(12L, 1, 10);
    }

    @Test
    @WithMockUser(authorities = "MODERATE_REVIEWS")
    void staffPermissionAloneCannotReadOrModerateAdminReviews() throws Exception {
        mockMvc.perform(get("/api/admin/reviews")).andExpect(status().isForbidden());
        mockMvc.perform(
                        put("/api/admin/reviews/5/status")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    @WithMockUser(authorities = "ROLE_ADMIN")
    void adminRoleWithoutModeratePermissionCannotListOrChangeReviewStatus() throws Exception {
        mockMvc.perform(get("/api/admin/reviews")).andExpect(status().isForbidden());
        mockMvc.perform(
                        put("/api/admin/reviews/5/status")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_ADMIN", "MODERATE_REVIEWS"})
    void administratorCanListAndHideReviews() throws Exception {
        mockMvc.perform(get("/api/admin/reviews")).andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/reviews").param("venueId", "12"))
                .andExpect(status().isOk());
        mockMvc.perform(
                        put("/api/admin/reviews/5/status")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isOk());
        verify(reviewManagementService).adminReviews(0, 10);
        verify(reviewManagementService).adminVenueReviews(12L, 0, 10);
        verify(reviewManagementService).updateStatus(5L, "HIDDEN");
    }

    @Test
    @WithMockUser(authorities = {"ROLE_ADMIN", "MODERATE_REVIEWS"})
    void unsupportedOrMissingReviewStatusIsBadRequest() throws Exception {
        for (String body : List.of("{}", "{\"status\":\"DELETED\"}", "{\"status\":\"hidden\"}")) {
            mockMvc.perform(
                            put("/api/admin/reviews/5/status")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    @WithMockUser(authorities = "ROLE_ADMIN")
    void adminWithoutModerationPermissionIsRejected() throws Exception {
        mockMvc.perform(get("/api/admin/reviews")).andExpect(status().isForbidden());
        verifyNoInteractions(reviewManagementService);
    }

    @Test
    void anonymousCannotReadOwnerPayments() throws Exception {
        mockMvc.perform(get("/api/owner/payments")).andExpect(status().isUnauthorized());
        verifyNoInteractions(paymentService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void customerCannotReadOwnerPayments() throws Exception {
        mockMvc.perform(get("/api/owner/payments")).andExpect(status().isForbidden());
        verifyNoInteractions(paymentService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_PAYMENTS")
    void ownerPaymentsDelegatePagination() throws Exception {
        mockMvc.perform(get("/api/owner/payments").param("page", "2").param("size", "5"))
                .andExpect(status().isOk());
        verify(paymentService).getOwnerPayments(2, 5);
    }

    @Test
    @WithMockUser(authorities = "VIEW_PAYMENTS")
    void paymentPermissionAloneCannotReadAdminPayments() throws Exception {
        mockMvc.perform(get("/api/admin/payments")).andExpect(status().isForbidden());
        verifyNoInteractions(paymentService);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_ADMIN", "VIEW_PAYMENTS"})
    void administratorCanReadPayments() throws Exception {
        mockMvc.perform(get("/api/admin/payments")).andExpect(status().isOk());
        verify(paymentService).getAdminPayments(0, 10);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void customerCancellationPassesExpectedAmountAndValidatesMoney() throws Exception {
        mockMvc.perform(
                        put("/api/bookings/1/cancel")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedRefundAmount\":90000.00}"))
                .andExpect(status().isOk());
        verify(bookingService).cancelBooking(1L, new java.math.BigDecimal("90000.00"));
        clearInvocations(bookingService);
        for (String amount : List.of("-1", "0.001", "1000000000000", "\"invalid\"")) {
            mockMvc.perform(
                            put("/api/bookings/1/cancel")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"expectedRefundAmount\":" + amount + "}"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(bookingService);
    }

    @Test
    void anonymousCannotRequestCancellationQuote() throws Exception {
        mockMvc.perform(get("/api/bookings/1/cancellation-quote"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(cancellationService);
    }

    @Test
    @WithMockUser
    void cancellationQuoteRequiresOwnBookingsPermission() throws Exception {
        mockMvc.perform(get("/api/bookings/1/cancellation-quote"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(cancellationService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void cancellationQuoteDelegatesToService() throws Exception {
        mockMvc.perform(get("/api/bookings/1/cancellation-quote")).andExpect(status().isOk());
        verify(cancellationService).quote(1L);
    }

    @Test
    @WithMockUser(authorities = "MANAGE_BOOKINGS")
    void courtCancellationRequiresNonblankReason() throws Exception {
        mockMvc.perform(
                        put("/api/owner/bookings/1/cancel")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(bookingService);
    }

    @Test
    @WithMockUser(authorities = "MANAGE_BOOKINGS")
    void courtCancellationDelegatesWithReason() throws Exception {
        mockMvc.perform(
                        put("/api/owner/bookings/1/cancel")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Maintenance\"}"))
                .andExpect(status().isOk());
        verify(bookingService).cancelByCourt(1L, "Maintenance");
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void ordinaryBookerCannotUseCourtCancellation() throws Exception {
        mockMvc.perform(
                        put("/api/owner/bookings/1/cancel")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Maintenance\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bookingService);
    }

    @TestConfiguration
    @EnableMethodSecurity
    static class TestSecurityConfiguration {
        @Bean
        SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(
                            auth ->
                                    auth.requestMatchers(HttpMethod.GET, "/api/courts/**")
                                            .permitAll()
                                            .anyRequest()
                                            .authenticated())
                    .httpBasic(withDefaults())
                    .build();
        }
    }

    @Test
    void anonymousUserCannotCreateBooking() throws Exception {
        mockMvc.perform(
                        post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BOOKING_BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(bookingService);
    }

    @Test
    @WithMockUser
    void missingCreatePermissionIsForbidden() throws Exception {
        mockMvc.perform(
                        post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BOOKING_BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bookingService);
    }

    @Test
    @WithMockUser(authorities = "CREATE_BOOKING")
    void validCreateRequestReturnsCreated() throws Exception {
        mockMvc.perform(
                        post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BOOKING_BODY))
                .andExpect(status().isCreated());
        verify(bookingService).createBooking(any());
    }

    @Test
    @WithMockUser(authorities = "CREATE_BOOKING")
    void emptySlotsAreRejectedBeforeService() throws Exception {
        mockMvc.perform(
                        post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BOOKING_BODY.replace("[1]", "[]")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(bookingService);
    }

    @Test
    @WithMockUser(authorities = "CREATE_BOOKING")
    void overlongVoucherIsRejected() throws Exception {
        mockMvc.perform(
                        post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        BOOKING_BODY.replace(
                                                "\"bookingType\"",
                                                "\"voucherCode\":\""
                                                        + "X".repeat(51)
                                                        + "\",\"bookingType\"")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(bookingService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWN_BOOKINGS")
    void ordinaryBookerCannotCallCompleteEndpoint() throws Exception {
        mockMvc.perform(put("/api/bookings/1/complete")).andExpect(status().isForbidden());
        verifyNoInteractions(bookingService);
    }

    @Test
    void dateAvailabilityIsPublicAndUsesDateService() throws Exception {
        when(availabilityService.getAvailableSlots(1L, LocalDate.of(2030, 1, 1)))
                .thenReturn(List.of());
        mockMvc.perform(get("/api/courts/1/availability").param("date", "2030-01-01"))
                .andExpect(status().isOk());
        verify(availabilityService).getAvailableSlots(1L, LocalDate.of(2030, 1, 1));
        verifyNoInteractions(weeklyAvailabilityService);
    }

    @Test
    void weeklyAvailabilityStillRoutesToExistingService() throws Exception {
        when(weeklyAvailabilityService.getAvailableSlots(1L, 2)).thenReturn(List.of());
        mockMvc.perform(get("/api/courts/1/availability").param("dayOfWeek", "2"))
                .andExpect(status().isOk());
        verify(weeklyAvailabilityService).getAvailableSlots(1L, 2);
        verifyNoInteractions(availabilityService);
    }

    @Test
    void invalidDateReturnsBadRequestNotServerError() throws Exception {
        mockMvc.perform(get("/api/courts/1/availability").param("date", "not-a-date"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(availabilityService);
    }

    @Test
    @WithMockUser(authorities = "CREATE_BOOKING")
    void invalidPaymentMethodReturnsBadRequest() throws Exception {
        mockMvc.perform(
                        post("/api/payments")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"bookingId\":1,\"paymentMethod\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(paymentService);
    }

    @Test
    @WithMockUser(authorities = "CREATE_REVIEW")
    void invalidRatingReturnsBadRequest() throws Exception {
        mockMvc.perform(
                        post("/api/reviews")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"bookingId\":1,\"courtId\":1,\"rating\":6}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(reviewService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_VOUCHERS")
    void voucherPreviewCallsBackendWithAmount() throws Exception {
        mockMvc.perform(
                        get("/api/vouchers/validate")
                                .param("code", "SAVE10")
                                .param("amount", "100000.00"))
                .andExpect(status().isOk());
        verify(voucherService).preview("SAVE10", new java.math.BigDecimal("100000.00"));
    }

    @Test
    @WithMockUser(authorities = "VIEW_VOUCHERS")
    void malformedVoucherAmountIsBadRequest() throws Exception {
        mockMvc.perform(
                        get("/api/vouchers/validate")
                                .param("code", "SAVE10")
                                .param("amount", "invalid"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(voucherService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_VOUCHERS")
    void userCannotListAdministrativeVouchers() throws Exception {
        mockMvc.perform(get("/api/admin/vouchers")).andExpect(status().isForbidden());
        verifyNoInteractions(voucherService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_VOUCHERS")
    void previewPermissionCannotReadVoucherUsageHistory() throws Exception {
        mockMvc.perform(get("/api/admin/vouchers/1/usages")).andExpect(status().isForbidden());
        verifyNoInteractions(voucherService);
    }

    @Test
    @WithMockUser(authorities = "MANAGE_VOUCHERS")
    void voucherManagerReadsUsageWithPagination() throws Exception {
        mockMvc.perform(get("/api/admin/vouchers/1/usages").param("page", "2").param("size", "5"))
                .andExpect(status().isOk());
        verify(voucherService).usages(1L, 2, 5);
    }

    @Test
    void anonymousCannotReadVoucherUsage() throws Exception {
        mockMvc.perform(get("/api/admin/vouchers/1/usages")).andExpect(status().isUnauthorized());
        verifyNoInteractions(voucherService);
    }

    @Test
    @WithMockUser(authorities = "MANAGE_VOUCHERS")
    void invalidVoucherCreatePayloadIsRejected() throws Exception {
        mockMvc.perform(
                        post("/api/admin/vouchers")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"code\":\"SAVE10\",\"discountValue\":-1}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(voucherService);
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWNER_DASHBOARD")
    void ownerDashboardHasItsOwnPermission() throws Exception {
        mockMvc.perform(get("/api/owner/dashboard")).andExpect(status().isOk());
        verify(dashboardService).ownerDashboard();
    }

    @Test
    @WithMockUser(authorities = "VIEW_OWNER_DASHBOARD")
    void ownerCannotCallAdminDashboard() throws Exception {
        mockMvc.perform(get("/api/admin/dashboard")).andExpect(status().isForbidden());
        verifyNoInteractions(dashboardService);
    }
}
