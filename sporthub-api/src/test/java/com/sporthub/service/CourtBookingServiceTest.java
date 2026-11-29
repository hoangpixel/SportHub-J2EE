package com.sporthub.service;

import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.entity.Court;
import com.sporthub.entity.User;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.TimeSlotRepository;
import com.sporthub.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourtBookingServiceTest {
    @Mock private CourtRepository courtRepository;
    @Mock private UserRepository userRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private BookingDetailRepository detailRepository;
    @Mock private BookingAvailabilityService availabilityService;
    @org.mockito.Spy private BookingTime bookingTime = new BookingTime(15);
    @Mock private JdbcTemplate jdbcTemplate;
    @InjectMocks private CourtBookingService service;

    private void prepareUserAndCourt() {
        when(courtRepository.findForUpdate(8L)).thenReturn(Optional.of(new Court()));
        when(userRepository.findById(3L)).thenReturn(Optional.of(new User()));
    }

    @Test
    void rejectsDuplicateSlotIdsBeforeCreatingReservation() {
        prepareUserAndCourt();
        ReserveCourtRequest request = new ReserveCourtRequest();
        request.setDate(LocalDate.now().plusDays(1));
        request.setTimeSlotIds(List.of(2L, 2L));
        request.setRequestId(UUID.randomUUID());
        request.setExpectedTotal(new BigDecimal("120000"));

        assertThrows(IllegalArgumentException.class, () -> service.reserve(3L, 8L, request));
    }

    @Test
    void rejectsPastReservationDate() {
        prepareUserAndCourt();
        ReserveCourtRequest request = new ReserveCourtRequest();
        request.setDate(LocalDate.now().minusDays(1));
        request.setTimeSlotIds(List.of(2L));
        request.setRequestId(UUID.randomUUID());
        request.setExpectedTotal(new BigDecimal("120000"));

        assertThrows(IllegalArgumentException.class, () -> service.reserve(3L, 8L, request));
    }
}
