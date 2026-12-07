package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.dto.response.BookingResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Court;
import com.sporthub.entity.TimeSlot;
import com.sporthub.entity.User;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.BookingType;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {
    @Mock private BookingRepository bookingRepository;
    @Mock private BookingCourtRepository bookingCourtRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @Mock private UserRepository userRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private BookingAvailabilityService availabilityService;
    @Mock private VoucherService voucherService;
    @Mock private BookingCancellationService cancellationService;
    @Mock private AuthHelper authHelper;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    @Mock private BookingRefundRequestRepository refundRequests;
    @InjectMocks private BookingService bookingService;

    @BeforeEach
    void setUp() {
        lenient().doReturn(NOW).when(bookingTime).now();
        lenient().when(authHelper.getCurrentUserId()).thenReturn(1L);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private CreateBookingRequest request() {
        CreateBookingRequest request = new CreateBookingRequest();
        request.setCourtId(1L);
        request.setBookingDate(NOW.toLocalDate().plusDays(1));
        request.setTimeSlotIds(List.of(1L));
        return request;
    }

    private void prepareCreate(CreateBookingRequest request) {
        Court court = BookingTestData.court();
        TimeSlot slot = BookingTestData.slot(1L, 18, 19);
        when(bookingCourtRepository.lockById(1L)).thenReturn(Optional.of(court));
        when(availabilityService.getAvailableSlots(1L, request.getBookingDate()))
                .thenReturn(
                        List.of(
                                new AvailableSlotResponse(
                                        1L,
                                        slot.getStartTime(),
                                        slot.getEndTime(),
                                        new BigDecimal("100000.00"),
                                        true)));
        when(timeSlotRepository.findAllById(request.getTimeSlotIds())).thenReturn(List.of(slot));
    }

    @Test
    void createsPendingBookingWithServerPrice() {
        CreateBookingRequest request = request();
        prepareCreate(request);
        User user = new User();
        user.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(bookingRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        BookingResponse response = bookingService.createBooking(request);
        assertEquals(BookingStatus.PENDING, response.status());
        assertEquals(new BigDecimal("100000.00"), response.totalAmount());
        assertEquals(NOW.plusMinutes(15), response.expiresAt());
        assertEquals(1, response.details().size());
        verify(bookingCourtRepository).lockById(1L);
    }

    @Test
    void rejectsDuplicateSlotIdsBeforeWriting() {
        CreateBookingRequest request = request();
        request.setTimeSlotIds(List.of(1L, 1L));
        assertThrows(IllegalArgumentException.class, () -> bookingService.createBooking(request));
        verifyNoInteractions(bookingRepository, bookingCourtRepository);
    }

    @Test
    void rejectsUnavailableSlot() {
        CreateBookingRequest request = request();
        when(bookingCourtRepository.lockById(1L)).thenReturn(Optional.of(BookingTestData.court()));
        when(availabilityService.getAvailableSlots(1L, request.getBookingDate()))
                .thenReturn(List.of());
        when(timeSlotRepository.findAllById(request.getTimeSlotIds()))
                .thenReturn(List.of(BookingTestData.slot(1L, 18, 19)));
        assertThrows(ConflictException.class, () -> bookingService.createBooking(request));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void validatesOpenPlayCapacityAndDeadline() {
        CreateBookingRequest request = request();
        prepareCreate(request);
        request.setBookingType(BookingType.OPEN_PLAY);
        request.setMinPlayers(5);
        request.setMaxPlayers(4);
        request.setJoinDeadline(NOW.plusHours(1));
        assertThrows(IllegalArgumentException.class, () -> bookingService.createBooking(request));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void rejectsOpenPlaySettingsOnPrivateBooking() {
        CreateBookingRequest request = request();
        prepareCreate(request);
        request.setMinPlayers(2);
        assertThrows(IllegalArgumentException.class, () -> bookingService.createBooking(request));
    }

    @Test
    void onlyBookerCanCancel() {
        when(cancellationService.cancelByBooker(1L))
                .thenThrow(new ForbiddenException("Not booker"));
        assertThrows(ForbiddenException.class, () -> bookingService.cancelBooking(1L));
        verify(bookingRepository, never()).save(any());
    }

    @Test
    void cancelsUnpaidPendingBooking() {
        Booking booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.CANCELLED);
        when(cancellationService.cancelByBooker(1L)).thenReturn(booking);
        assertEquals(BookingStatus.CANCELLED, bookingService.cancelBooking(1L).status());
    }

    @Test
    void cancellationConflictsArePropagated() {
        when(cancellationService.cancelByBooker(1L))
                .thenThrow(new ConflictException("Cannot cancel"));
        assertThrows(ConflictException.class, () -> bookingService.cancelBooking(1L));
    }

    @Test
    void bookerCannotCompleteTheirOwnBookingUnlessTheyOwnCourt() {
        when(bookingRepository.lockById(1L)).thenReturn(Optional.of(BookingTestData.booking()));
        assertThrows(ForbiddenException.class, () -> bookingService.completeBooking(1L));
    }

    @Test
    void ownerCannotCompleteBeforeEndOfPlay() {
        Booking booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.CONFIRMED);
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        when(bookingRepository.lockById(1L)).thenReturn(Optional.of(booking));
        assertThrows(ConflictException.class, () -> bookingService.completeBooking(1L));
    }

    @Test
    void ownerCompletesPaidBookingAfterEnd() {
        Booking booking = finishedBooking();
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        when(bookingRepository.lockById(1L)).thenReturn(Optional.of(booking));
        when(paymentRepository.existsByBookingIdAndStatus(1L, PaymentStatus.COMPLETED))
                .thenReturn(true);
        when(bookingRepository.save(booking)).thenReturn(booking);
        assertEquals(BookingStatus.COMPLETED, bookingService.completeBooking(1L).status());
    }

    @Test
    void adminCompletesBookingWithoutOwningCourt() {
        Booking booking = finishedBooking();
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(bookingRepository.lockById(1L)).thenReturn(Optional.of(booking));
        when(paymentRepository.existsByBookingIdAndStatus(1L, PaymentStatus.COMPLETED))
                .thenReturn(true);
        when(bookingRepository.save(booking)).thenReturn(booking);
        assertEquals(BookingStatus.COMPLETED, bookingService.completeBooking(1L).status());
    }

    @Test
    void completionRequiresCompletedPayment() {
        Booking booking = finishedBooking();
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        when(bookingRepository.lockById(1L)).thenReturn(Optional.of(booking));
        assertThrows(ConflictException.class, () -> bookingService.completeBooking(1L));
    }

    @Test
    void cannotReadAnotherUsersBooking() {
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(BookingTestData.booking()));
        when(authHelper.getCurrentUserId()).thenReturn(99L);
        assertThrows(ForbiddenException.class, () -> bookingService.getBooking(1L));
    }

    @Test
    void expiredPendingBookingIsReportedAsExpired() {
        Booking booking = BookingTestData.booking();
        booking.setCreatedAt(NOW.minusMinutes(15));
        assertEquals(BookingStatus.EXPIRED, bookingService.toResponse(booking).status());
    }

    @Test
    void paginationIsBounded() {
        assertThrows(IllegalArgumentException.class, () -> BookingService.pageRequest(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> BookingService.pageRequest(0, 101));
        assertThrows(IllegalArgumentException.class, () -> BookingService.pageRequest(0, 0));
    }

    private Booking finishedBooking() {
        Booking booking = BookingTestData.booking();
        booking.setBookingDate(NOW.toLocalDate().minusDays(1));
        booking.getDetails().getFirst().setBookingDate(booking.getBookingDate());
        booking.setStatus(BookingStatus.CONFIRMED);
        return booking;
    }
}
