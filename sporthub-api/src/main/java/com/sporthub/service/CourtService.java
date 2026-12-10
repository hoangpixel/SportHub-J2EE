package com.sporthub.service;

import com.sporthub.dto.request.CourtRequest;
import com.sporthub.dto.response.CourtResponse;
import com.sporthub.dto.response.CourtSummaryDto;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.Sport;
import com.sporthub.entity.TimeSlot;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.TimeSlotRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.security.VenueManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CourtService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RankDemoCourtGate demoGate;

    private void arbitrateDemo() {
        if (demoGate != null) demoGate.metadata();
    }

    private static final Set<String> SORT_FIELDS =
            Set.of("id", "name", "courtType", "capacity", "status", "createdAt", "updatedAt");
    private static final Comparator<BigDecimal> PRICE_COMPARATOR =
            Comparator.nullsFirst(BigDecimal::compareTo);

    private final CourtRepository courtRepository;
    private final VenueRepository venueRepository;
    private final SportRepository sportRepository;
    private final CourtScheduleRepository scheduleRepository;
    private final CourtPriceRepository priceRepository;
    private final TimeSlotRepository timeSlotRepository;

    @Transactional(readOnly = true)
    public Page<CourtResponse> searchCourts(
            String keyword,
            Long sportId,
            Long venueId,
            String status,
            int page,
            int size,
            String sortBy,
            String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository
                .search(keyword, sportId, venueId, status, pageable)
                .map(this::toCourtResponse);
    }

    @Transactional(readOnly = true)
    public Page<CourtResponse> searchActiveSportCourts(
            String keyword, Long sportId, Long venueId, String status,
            int page, int size, String sortBy, String direction) {
        var pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);
        return courtRepository.searchBySportAvailability(keyword, sportId, venueId, status, true, pageable)
                .map(this::toCourtResponse);
    }

    @Transactional(readOnly = true)
    public Page<CourtSummaryDto> searchCourtSummaries(
            String keyword,
            Long sportId,
            Long venueId,
            String status,
            int page,
            int size,
            String sortBy,
            String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository.searchSummaries(keyword, sportId, venueId, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<CourtResponse> searchCourtsByOwner(
            Long ownerId,
            String keyword,
            Long sportId,
            Long venueId,
            String status,
            int page,
            int size,
            String sortBy,
            String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository
                .searchByOwner(ownerId, keyword, sportId, venueId, status, pageable)
                .map(this::toCourtResponse);
    }

    @Transactional(readOnly = true)
    public CourtResponse getCourtById(Long id) {

        Court court =
                courtRepository
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy court có id = " + id));

        return toCourtResponse(court);
    }

    @Transactional(readOnly = true)
    public CourtSummaryDto getCourtSummary(Long id) {
        return courtRepository
                .findSummaryById(id)
                .orElseThrow(
                        () -> new ResourceNotFoundException("Không tìm thấy court có id = " + id));
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public CourtResponse createCourt(Long ownerId, CourtRequest request) {
        arbitrateDemo();

        Venue venue =
                venueRepository
                        .findById(request.getVenueId())
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy venue có id = "
                                                        + request.getVenueId()));

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền tạo court trong venue này");
        }

        Sport sport =
                sportRepository
                        .findLockedById(request.getSportId())
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy sport có id = "
                                                        + request.getSportId()));

        SportService.requireActive(sport);
        var open = venue.getOpenTime();
        var close = venue.getCloseTime();
        if (open == null || close == null || !open.isBefore(close)) {
            throw new IllegalArgumentException(
                    "Hãy cấu hình giờ mở và giờ đóng hợp lệ cho cơ sở trước khi tạo sân.");
        }

        Court court = new Court();

        court.setVenue(venue);
        if (request.getStatus() != null) applyStatus(court, request.getStatus());
        court.setSport(sport);
        court.setName(request.getName());
        court.setDescription(request.getDescription());
        court.setImageUrl(request.getImageUrl());
        court.setCourtType(request.getCourtType());
        court.setCapacity(request.getCapacity());
        if (request.getOpenPlayEnabled() != null)
            court.setOpenPlayEnabled(request.getOpenPlayEnabled());
        if (request.getOpenPlayMaxCapacity() != null)
            court.setOpenPlayMaxCapacity(request.getOpenPlayMaxCapacity());
        if (request.getOpenPlayCloseBeforeMinutes() != null)
            court.setOpenPlayCloseBeforeMinutes(request.getOpenPlayCloseBeforeMinutes());
        court.setPricePerHour(request.getPricePerHour());
        court.setPeakPricePerHour(request.getPeakPricePerHour());
        court.setPeakStartTime(request.getPeakStartTime());
        court.setPeakEndTime(request.getPeakEndTime());

        court = courtRepository.save(court);
        initializeWeeklySchedule(court, open, close);
        initializeSlotPrices(court);

        return toCourtResponse(court);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public CourtResponse updateCourt(Long ownerId, Long courtId, CourtRequest request) {
        arbitrateDemo();

        Court court =
                courtRepository
                        .findForUpdate(courtId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy court có id = " + courtId));

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền sửa court này");
        }

        if (!court.getVenue().getId().equals(request.getVenueId())) {

            Venue newVenue =
                    venueRepository
                            .findById(request.getVenueId())
                            .orElseThrow(
                                    () ->
                                            new ResourceNotFoundException(
                                                    "Không tìm thấy venue có id = "
                                                            + request.getVenueId()));

            if (!VenueManagementAccess.canManage(ownerId, newVenue.getOwner().getId())) {
                throw new ForbiddenException("Bạn không có quyền chuyển court sang venue này");
            }

            court.setVenue(newVenue);
        }

        if (!court.getSport().getId().equals(request.getSportId())) {
            Sport sport = sportRepository.findLockedById(request.getSportId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Không tìm thấy sport có id = " + request.getSportId()));
            SportService.requireActive(sport);
            court.setSport(sport);
        }
        court.setName(request.getName());
        court.setDescription(request.getDescription());
        court.setImageUrl(request.getImageUrl());
        court.setCourtType(request.getCourtType());
        court.setCapacity(request.getCapacity());
        if (request.getOpenPlayEnabled() != null)
            court.setOpenPlayEnabled(request.getOpenPlayEnabled());
        if (request.getOpenPlayMaxCapacity() != null)
            court.setOpenPlayMaxCapacity(request.getOpenPlayMaxCapacity());
        if (request.getOpenPlayCloseBeforeMinutes() != null)
            court.setOpenPlayCloseBeforeMinutes(request.getOpenPlayCloseBeforeMinutes());
        if (request.getStatus() != null) applyStatus(court, request.getStatus());
        boolean pricingChanged =
                PRICE_COMPARATOR.compare(court.getPricePerHour(), request.getPricePerHour()) != 0
                        || PRICE_COMPARATOR.compare(
                                        court.getPeakPricePerHour(), request.getPeakPricePerHour())
                                != 0
                        || !Objects.equals(court.getPeakStartTime(), request.getPeakStartTime())
                        || !Objects.equals(court.getPeakEndTime(), request.getPeakEndTime());
        if (!Boolean.FALSE.equals(request.getApplyPricing())) {
            court.setPricePerHour(request.getPricePerHour());
            court.setPeakPricePerHour(request.getPeakPricePerHour());
            court.setPeakStartTime(request.getPeakStartTime());
            court.setPeakEndTime(request.getPeakEndTime());

            var prices =
                    priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(courtId);
            if (prices.isEmpty()) {
                initializeSlotPrices(court);
            } else if (pricingChanged || Boolean.TRUE.equals(request.getApplyPricing())) {
                for (var price : prices) {
                    price.setPrice(slotPrice(court, price.getTimeSlot()));
                }
            }
        }
        court = courtRepository.save(court);

        return toCourtResponse(court);
    }

    private void initializeWeeklySchedule(Court court, LocalTime open, LocalTime close) {
        for (int day = 1; day <= 7; day++) {
            var schedule = new CourtSchedule();
            schedule.setCourt(court);
            schedule.setDayOfWeek(day);
            schedule.setOpenTime(open);
            schedule.setCloseTime(close);
            schedule.setIsActive(true);
            court.getSchedules().add(scheduleRepository.save(schedule));
        }
    }

    private void initializeSlotPrices(Court court) {
        var open = court.getVenue().getOpenTime();
        var close = court.getVenue().getCloseTime();
        if (open == null || close == null || !open.isBefore(close)) return;
        var prices =
                timeSlotRepository.findAll().stream()
                        .filter(
                                slot ->
                                        "ACTIVE".equals(slot.getStatus())
                                                && !slot.getStartTime().isBefore(open)
                                                && !slot.getEndTime().isAfter(close))
                        .filter(
                                slot ->
                                        court.getSchedules().stream()
                                                .anyMatch(
                                                        schedule ->
                                                                Boolean.TRUE.equals(
                                                                                schedule
                                                                                        .getIsActive())
                                                                        && !slot.getStartTime()
                                                                                .isBefore(
                                                                                        schedule
                                                                                                .getOpenTime())
                                                                        && !slot.getEndTime()
                                                                                .isAfter(
                                                                                        schedule
                                                                                                .getCloseTime())))
                        .map(
                                slot -> {
                                    var price = new CourtPrice();
                                    price.setCourt(court);
                                    price.setTimeSlot(slot);
                                    price.setPrice(slotPrice(court, slot));
                                    return price;
                                })
                        .toList();
        priceRepository.saveAll(prices);
    }

    private BigDecimal slotPrice(Court court, TimeSlot slot) {
        var start = slot.getStartTime();
        boolean peak =
                !start.isBefore(court.getPeakStartTime()) && start.isBefore(court.getPeakEndTime());
        var hourlyRate = peak ? court.getPeakPricePerHour() : court.getPricePerHour();
        long seconds = Duration.between(start, slot.getEndTime()).toSeconds();
        return hourlyRate
                .multiply(BigDecimal.valueOf(seconds))
                .divide(BigDecimal.valueOf(3600), 2, RoundingMode.HALF_UP);
    }

    @Transactional
    public void deleteCourt(Long ownerId, Long courtId) {
        Court court =
                courtRepository
                        .findById(courtId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy sân có id = " + courtId));

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền xóa sân này");
        }

        try {
            scheduleRepository.deleteByCourtId(courtId);
            priceRepository.deleteByCourtId(courtId);
            courtRepository.delete(court);
            courtRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new com.sporthub.exception.ConflictException(
                    "Không thể xóa sân này vì dữ liệu đã được liên kết (ví dụ: đã có lịch đặt hoặc giải đấu).");
        }
    }

    @Transactional
    public CourtResponse updateStatus(Long ownerId, Long id, String status) {
        Court court =
                courtRepository
                        .findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Court not found: " + id));
        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Only the venue owner can change court status");
        }
        applyStatus(court, status);
        return toCourtResponse(courtRepository.save(court));
    }

    private void applyStatus(Court court, String status) {
        if (status == null || !Set.of("AVAILABLE", "MAINTENANCE", "INACTIVE").contains(status)) {
            throw new IllegalArgumentException("Trạng thái sân không hợp lệ.");
        }
        court.setStatus(status);
    }

    private CourtResponse toCourtResponse(Court court) {

        return new CourtResponse(
                court.getId(),
                court.getVenue().getId(),
                court.getVenue().getName(),
                court.getSport().getId(),
                court.getSport().getName(),
                court.getName(),
                court.getDescription(),
                court.getImageUrl(),
                court.getCourtType(),
                court.getCapacity(),
                court.getPricePerHour(),
                court.getPeakPricePerHour(),
                court.getPeakStartTime(),
                court.getPeakEndTime(),
                court.getStatus(),
                court.getCreatedAt(),
                court.getUpdatedAt(),
                court.isOpenPlayEnabled(),
                court.getOpenPlayMaxCapacity(),
                court.getOpenPlayCloseBeforeMinutes(),
                court.isRecurringEnabled());
    }
}
