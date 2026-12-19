package com.sporthub.service;

import com.sporthub.dto.request.CreateVoucherRequest;
import com.sporthub.entity.Voucher;
import com.sporthub.enums.DiscountType;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VoucherRepository;
import com.sporthub.repository.VoucherUsageRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VoucherServiceTest {
    @Mock private VoucherRepository voucherRepository;
    @Mock private VoucherUsageRepository usageRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuthHelper authHelper;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    @InjectMocks private VoucherService voucherService;
    private Voucher voucher;

    @BeforeEach
    void setUp() {
        lenient().doReturn(NOW).when(bookingTime).now();
        lenient().when(authHelper.getCurrentUserId()).thenReturn(1L);
        voucher = new Voucher();
        voucher.setId(1L);
        voucher.setCode("SAVE10");
        voucher.setDiscountType(DiscountType.PERCENTAGE);
        voucher.setDiscountValue(new BigDecimal("10"));
        voucher.setStartAt(NOW.minusDays(1));
        voucher.setEndAt(NOW.plusDays(1));
    }

    private void preparePreview() {
        when(voucherRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(voucher));
    }

    @Test
    void normalizesCodeAndCalculatesPercentage() {
        preparePreview();
        var quote = voucherService.preview(" save10 ", new BigDecimal("100000.00"));
        assertEquals(new BigDecimal("10000.00"), quote.discountAmount());
        assertEquals(new BigDecimal("90000.00"), quote.totalAmount());
        verifyNoInteractions(userRepository);
    }

    @Test
    void appliesMaximumDiscountCap() {
        preparePreview();
        voucher.setMaxDiscountAmount(new BigDecimal("5000.00"));
        assertEquals(
                new BigDecimal("5000.00"),
                voucherService.preview("SAVE10", new BigDecimal("100000.00")).discountAmount());
    }

    @Test
    void fixedDiscountCannotMakeTotalNegative() {
        preparePreview();
        voucher.setDiscountType(DiscountType.FIXED);
        voucher.setDiscountValue(new BigDecimal("200000.00"));
        assertEquals(
                new BigDecimal("0.00"),
                voucherService.preview("SAVE10", new BigDecimal("100000.00")).totalAmount());
    }

    @Test
    void roundsPercentageHalfUp() {
        preparePreview();
        voucher.setDiscountValue(new BigDecimal("50"));
        assertEquals(
                new BigDecimal("0.51"),
                voucherService.preview("SAVE10", new BigDecimal("1.01")).discountAmount());
    }

    @Test
    void minimumOrderIsEnforced() {
        preparePreview();
        voucher.setMinOrderAmount(new BigDecimal("200000.00"));
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void expiryIsExclusive() {
        preparePreview();
        voucher.setEndAt(NOW);
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void futureVoucherIsRejected() {
        preparePreview();
        voucher.setStartAt(NOW.plusMinutes(1));
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void inactiveVoucherIsRejected() {
        preparePreview();
        voucher.setStatus("INACTIVE");
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void globalQuotaIsEnforced() {
        preparePreview();
        voucher.setUsageLimit(1);
        when(usageRepository.countReserved(
                        1L, null, NOW.minusMinutes(15), NOW.toLocalDate(), NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), bookingTime.queryTime(NOW.minusMinutes(5))))
                .thenReturn(1L);
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void perUserQuotaIsEnforced() {
        preparePreview();
        when(usageRepository.countReserved(
                        1L, 1L, NOW.minusMinutes(15), NOW.toLocalDate(), NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), bookingTime.queryTime(NOW.minusMinutes(5))))
                .thenReturn(1L);
        assertThrows(
                ConflictException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("100000.00")));
    }

    @Test
    void previewRejectsInvalidAmount() {
        assertThrows(
                IllegalArgumentException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("-1")));
        assertThrows(
                IllegalArgumentException.class,
                () -> voucherService.preview("SAVE10", new BigDecimal("1.001")));
        verifyNoInteractions(voucherRepository);
    }

    @Test
    void createRejectsPercentageOverOneHundred() {
        CreateVoucherRequest request = new CreateVoucherRequest();
        request.setCode("SAVE10");
        request.setStartAt(NOW);
        request.setEndAt(NOW.plusDays(1));
        request.setDiscountType(DiscountType.PERCENTAGE);
        request.setDiscountValue(new BigDecimal("101"));
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(request));
        verifyNoInteractions(voucherRepository);
    }
}
