package com.sporthub.service;

import com.sporthub.dto.request.CourtRequest;
import com.sporthub.dto.response.CourtResponse;
import com.sporthub.dto.response.CourtSummaryDto;
import com.sporthub.entity.Court;
import com.sporthub.entity.Sport;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.SportRepository;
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
import java.util.Comparator;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CourtService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private RankDemoCourtGate demoGate;
    private void arbitrateDemo(){if(demoGate!=null)demoGate.metadata();}


    private static final Set<String> SORT_FIELDS = Set.of("id", "name", "courtType", "capacity", "status", "createdAt", "updatedAt");
    private static final Comparator<BigDecimal> PRICE_COMPARATOR = Comparator.nullsFirst(BigDecimal::compareTo);

    private final CourtRepository courtRepository;
    private final VenueRepository venueRepository;
    private final SportRepository sportRepository;
    private final CourtScheduleRepository scheduleRepository;
    private final CourtPriceRepository priceRepository;

    @Transactional(readOnly = true)
    public Page<CourtResponse> searchCourts(
            String keyword, Long sportId, Long venueId,
            String status, int page, int size,
            String sortBy, String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository
                .search(keyword, sportId, venueId, status, pageable)
                .map(this::toCourtResponse);
    }

    @Transactional(readOnly = true)
    public Page<CourtSummaryDto> searchCourtSummaries(
            String keyword, Long sportId, Long venueId,
            String status, int page, int size,
            String sortBy, String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository
                .searchSummaries(keyword, sportId, venueId, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<CourtResponse> searchCourtsByOwner(
            Long ownerId, String keyword, Long sportId,
            Long venueId, String status, int page, int size,
            String sortBy, String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return courtRepository.searchByOwner(
                        ownerId, keyword, sportId, venueId,
                        status, pageable)
                .map(this::toCourtResponse);
    }

    @Transactional(readOnly = true)
    public CourtResponse getCourtById(Long id) {

        Court court = courtRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy court có id = " + id
                        )
                );

        return toCourtResponse(court);
    }

    @Transactional(readOnly = true)
    public CourtSummaryDto getCourtSummary(Long id) {
        return courtRepository.findSummaryById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy court có id = " + id
                        )
                );

    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public CourtResponse createCourt(
            Long ownerId, CourtRequest request) {
        arbitrateDemo();

        Venue venue = venueRepository.findById(request.getVenueId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy venue có id = "
                                        + request.getVenueId()
                        )
                );

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException(
                    "Bạn không có quyền tạo court trong venue này"
            );
        }

        Sport sport = sportRepository.findById(request.getSportId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy sport có id = "
                                        + request.getSportId()
                        )
                );

        Court court = new Court();

        court.setVenue(venue);
        court.setSport(sport);
        court.setName(request.getName());
        court.setDescription(request.getDescription());
        court.setImageUrl(request.getImageUrl());
        court.setCourtType(request.getCourtType());
        court.setCapacity(request.getCapacity());
        court.setPricePerHour(request.getPricePerHour());
        court.setPeakPricePerHour(request.getPeakPricePerHour());
        court.setPeakStartTime(request.getPeakStartTime());
        court.setPeakEndTime(request.getPeakEndTime());

        court = courtRepository.save(court);

        return toCourtResponse(court);
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public CourtResponse updateCourt(
            Long ownerId, Long courtId, CourtRequest request) {
        arbitrateDemo();

        Court court = courtRepository.findForUpdate(courtId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy court có id = " + courtId
                        )
                );

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException(
                    "Bạn không có quyền sửa court này"
            );
        }

        if (!court.getVenue().getId().equals(request.getVenueId())) {

            Venue newVenue = venueRepository
                    .findById(request.getVenueId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException(
                                    "Không tìm thấy venue có id = "
                                            + request.getVenueId()
                            )
                    );

            if (!VenueManagementAccess.canManage(ownerId, newVenue.getOwner().getId())) {
                throw new ForbiddenException(
                        "Bạn không có quyền chuyển court sang venue này"
                );
            }

            court.setVenue(newVenue);
        }

        Sport sport = sportRepository.findById(request.getSportId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy sport có id = "
                                        + request.getSportId()
                        )
                );

        court.setSport(sport);
        court.setName(request.getName());
        court.setDescription(request.getDescription());
        court.setImageUrl(request.getImageUrl());
        court.setCourtType(request.getCourtType());
        court.setCapacity(request.getCapacity());
        boolean pricingChanged = PRICE_COMPARATOR.compare(court.getPricePerHour(), request.getPricePerHour()) != 0
                || PRICE_COMPARATOR.compare(court.getPeakPricePerHour(), request.getPeakPricePerHour()) != 0
                || !Objects.equals(court.getPeakStartTime(), request.getPeakStartTime())
                || !Objects.equals(court.getPeakEndTime(), request.getPeakEndTime());
        court.setPricePerHour(request.getPricePerHour());
        court.setPeakPricePerHour(request.getPeakPricePerHour());
        court.setPeakStartTime(request.getPeakStartTime());
        court.setPeakEndTime(request.getPeakEndTime());

        if (pricingChanged) {
            updateSlotPrices(court);
        }
        court = courtRepository.save(court);

        return toCourtResponse(court);
    }

    private void updateSlotPrices(Court court) {
        for (var price : priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(court.getId())) {
            var slot = price.getTimeSlot();
            var start = slot.getStartTime();
            boolean peak = !start.isBefore(court.getPeakStartTime()) && start.isBefore(court.getPeakEndTime());
            var hourlyRate = peak ? court.getPeakPricePerHour() : court.getPricePerHour();
            long seconds = Duration.between(start, slot.getEndTime()).toSeconds();
            price.setPrice(hourlyRate.multiply(BigDecimal.valueOf(seconds))
                    .divide(BigDecimal.valueOf(3600), 2, RoundingMode.HALF_UP));
        }
    }

    @Transactional
    public void deleteCourt(Long ownerId, Long courtId) {
        Court court = courtRepository.findById(courtId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân có id = " + courtId));

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền xóa sân này");
        }

        try {
            scheduleRepository.deleteByCourtId(courtId);
            priceRepository.deleteByCourtId(courtId);
            courtRepository.delete(court);
            courtRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new com.sporthub.exception.ConflictException("Không thể xóa sân này vì dữ liệu đã được liên kết (ví dụ: đã có lịch đặt hoặc giải đấu).");
        }
    }

    @Transactional
    public CourtResponse updateStatus(Long ownerId, Long id, String status) {
        if (status == null || !Set.of("AVAILABLE", "MAINTENANCE", "INACTIVE").contains(status)) {
            throw new IllegalArgumentException("Court status must be AVAILABLE, MAINTENANCE or INACTIVE");
        }
        Court court = courtRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Court not found: " + id));
        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Only the venue owner can change court status");
        }
        court.setStatus(status);
        return toCourtResponse(courtRepository.save(court));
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
                court.getUpdatedAt()
        );
    }

}
