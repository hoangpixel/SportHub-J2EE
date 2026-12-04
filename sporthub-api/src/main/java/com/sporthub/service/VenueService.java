package com.sporthub.service;

import com.sporthub.dto.request.VenueRequest;
import com.sporthub.dto.response.VenueResponse;
import com.sporthub.dto.response.VenueRatingResponse;
import com.sporthub.repository.ReviewRepository;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.security.VenueManagementAccess;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VenueService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RankDemoCourtGate demoGate;

    private void arbitrateDemo() {
        if (demoGate != null) demoGate.metadata();
    }

    private static final Set<String> SORT_FIELDS =
            Set.of("id", "name", "city", "district", "ward", "status", "createdAt", "updatedAt");
    private static final Pattern FACILITIES_MARKER =
            Pattern.compile("\\n?<!--FACILITIES:.*?-->", Pattern.DOTALL);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final VenueRepository venueRepository;
    private final UserRepository userRepository;
    private final ContractScope contracts;
    private final ReviewRepository reviewRepository;

    @Transactional(readOnly = true)
    public Page<VenueResponse> searchVenues(
            String keyword,
            String city,
            String district,
            String ward,
            Long sportId,
            String status,
            int page,
            int size,
            String sortBy,
            String direction) {

        Pageable pageable = CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS);

        return withVenueStats(
                venueRepository.search(keyword, city, district, ward, sportId, status, pageable));
    }

    private Page<VenueResponse> withVenueStats(Page<Venue> venues) {
        if (venues.isEmpty()) return venues.map(this::toVenueResponse);
        var venueIds = venues.map(Venue::getId).getContent();
        var ratings =
                reviewRepository.venueRatings(venueIds).stream()
                        .collect(
                                Collectors.toMap(
                                        VenueRatingResponse::venueId, Function.identity()));
        var courtCounts =
                venueRepository.countCourtsByVenueIds(venueIds).stream()
                        .collect(
                                Collectors.toMap(
                                        VenueRepository.CourtCount::getVenueId,
                                        VenueRepository.CourtCount::getTotalCourts));
        return venues.map(
                venue ->
                        toVenueResponse(
                                venue,
                                ratings.get(venue.getId()),
                                courtCounts.getOrDefault(venue.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public VenueResponse getVenueById(Long id) {

        Venue venue =
                venueRepository
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy venue có id = " + id));

        return toVenueResponse(
                venue, reviewRepository.venueRating(id), venueRepository.countCourts(id));
    }

    @Transactional(readOnly = true)
    public VenueResponse getOwnedVenue(Long actorId, Long venueId) {
        Venue venue =
                venueRepository
                        .findById(venueId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        if (!VenueManagementAccess.canManage(actorId, venue.getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền quản lý cơ sở này");
        }
        return toVenueResponse(
                venue, reviewRepository.venueRating(venueId), venueRepository.countCourts(venueId));
    }

    @Transactional(readOnly = true)
    public Page<VenueResponse> getVenuesByOwner(Long ownerId, int page, int size) {

        Pageable pageable = CatalogPageRequest.of(page, size, "id", "desc", SORT_FIELDS);

        return withVenueStats(venueRepository.findByOwnerId(ownerId, pageable));
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VenueResponse createVenue(Long ownerId, VenueRequest request) {
        arbitrateDemo();

        validateHours(request);
        User owner =
                userRepository
                        .findById(resolveOwnerId(ownerId, request.getOwnerId()))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy user có id = " + ownerId));

        validateSelectedOwner(owner, request.getOwnerId());
        contracts.requireVenueCapacity(owner.getId(), null);
        Venue venue = new Venue();

        venue.setOwner(owner);
        venue.setName(request.getName());
        venue.setDescription(request.getDescription());
        venue.setImageUrl(request.getImageUrl());
        venue.setAddress(request.getAddress());
        venue.setWard(request.getWard());
        venue.setDistrict(request.getDistrict());
        venue.setCity(request.getCity());
        venue.setLatitude(request.getLatitude());
        venue.setLongitude(request.getLongitude());
        venue.setPhone(request.getPhone());
        venue.setOpenTime(request.getOpenTime());
        venue.setCloseTime(request.getCloseTime());

        venue = venueRepository.save(venue);

        return toVenueResponse(venue);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VenueResponse updateVenue(Long ownerId, Long venueId, VenueRequest request) {
        arbitrateDemo();

        validateHours(request);
        Venue venue =
                venueRepository
                        .findById(venueId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy venue có id = " + venueId));

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền sửa venue này");
        }

        if (request.getOwnerId() != null) {
            Long selectedId = resolveOwnerId(ownerId, request.getOwnerId());
            User selected =
                    userRepository
                            .findById(selectedId)
                            .orElseThrow(
                                    () -> new ResourceNotFoundException("Không tìm thấy Owner"));
            validateSelectedOwner(selected, selectedId);
            if (!selectedId.equals(venue.getOwner().getId()))
                contracts.requireVenueCapacity(selectedId, venueId);
            venue.setOwner(selected);
        }

        venue.setName(request.getName());
        venue.setDescription(request.getDescription());
        venue.setImageUrl(request.getImageUrl());
        venue.setAddress(request.getAddress());
        venue.setWard(request.getWard());
        venue.setDistrict(request.getDistrict());
        venue.setCity(request.getCity());
        venue.setLatitude(request.getLatitude());
        venue.setLongitude(request.getLongitude());
        venue.setPhone(request.getPhone());
        venue.setOpenTime(request.getOpenTime());
        venue.setCloseTime(request.getCloseTime());

        venue = venueRepository.save(venue);

        return toVenueResponse(venue);
    }

    @Transactional
    public void deleteVenue(Long ownerId, Long venueId) {
        Venue venue =
                venueRepository
                        .findById(venueId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy cơ sở có id = " + venueId));

        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền xóa cơ sở này");
        }
        if (venueRepository.countCourts(venueId) > 0) {
            throw new ConflictException(
                    "Không thể xóa cơ sở đang có sân. Hãy xử lý các sân trước.");
        }
        if (venueRepository.countTournaments(venueId) > 0) {
            throw new ConflictException("Không thể xóa cơ sở đang được sử dụng trong giải đấu.");
        }

        venueRepository.delete(venue);
        venueRepository.flush();
    }

    @Transactional
    public VenueResponse updateStatus(Long ownerId, Long id, String status) {
        if (status == null || !Set.of("ACTIVE", "INACTIVE").contains(status)) {
            throw new IllegalArgumentException("Venue status must be ACTIVE or INACTIVE");
        }
        Venue venue =
                venueRepository
                        .findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Venue not found: " + id));
        if (!VenueManagementAccess.canManage(ownerId, venue.getOwner().getId())) {
            throw new ForbiddenException("Only the venue owner can change its status");
        }
        venue.setStatus(status);
        return toVenueResponse(venueRepository.save(venue));
    }

    private Long resolveOwnerId(Long actor, Long selected) {
        if (selected == null) return actor;
        var authentication =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        boolean admin =
                authentication != null
                        && authentication.isAuthenticated()
                        && authentication.getAuthorities().stream()
                                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!admin && !actor.equals(selected))
            throw new ForbiddenException("Chỉ Admin được chọn chủ sở hữu khác");
        return selected;
    }

    private void validateSelectedOwner(User owner, Long selected) {
        if (selected != null
                && (owner.getStatus() != com.sporthub.enums.UserStatus.ACTIVE
                        || owner.getUserRoles().stream()
                                .noneMatch(r -> "OWNER".equals(r.getRole().getName())))) {
            throw new IllegalArgumentException("Chủ sở hữu phải là tài khoản Owner đang hoạt động");
        }
    }

    private void validateHours(VenueRequest request) {
        if ((request.getOpenTime() == null) != (request.getCloseTime() == null)
                || (request.getOpenTime() != null
                        && !request.getOpenTime().isBefore(request.getCloseTime()))) {
            throw new IllegalArgumentException(
                    "Opening and closing times must be provided together and opening must precede closing");
        }
    }

    private VenueResponse toVenueResponse(Venue venue) {
        return toVenueResponse(venue, null, null);
    }

    private VenueResponse toVenueResponse(
            Venue venue, VenueRatingResponse rating, Long totalCourts) {

        return new VenueResponse(
                venue.getId(),
                venue.getOwner().getId(),
                venue.getOwner().getUsername(),
                venue.getName(),
                venue.getDescription(),
                venue.getImageUrl(),
                venue.getAddress(),
                venue.getWard(),
                venue.getDistrict(),
                venue.getCity(),
                venue.getLatitude(),
                venue.getLongitude(),
                venue.getPhone(),
                venue.getOpenTime(),
                venue.getCloseTime(),
                venue.getStatus(),
                venue.getCreatedAt(),
                venue.getUpdatedAt(),
                rating == null ? null : rating.averageRating(),
                rating == null ? 0 : rating.publicReviewCount(),
                rating == null ? 0 : rating.reviewCount(),
                totalCourts);
    }

    @Transactional(readOnly = true)
    public Page<VenueResponse> searchOwnedVenues(
            Long ownerId,
            String keyword,
            String status,
            Long sportId,
            int page,
            int size,
            String sortBy,
            String direction) {
        return withVenueStats(
                venueRepository.searchOwned(
                        ownerId,
                        keyword,
                        status,
                        sportId,
                        CatalogPageRequest.of(page, size, sortBy, direction, SORT_FIELDS)));
    }

    @Transactional(readOnly = true)
    public Page<VenueResponse> searchAssignedVenues(
            Long staffId, String keyword, String status, Long sportId, int page, int size) {
        Pageable pageable = CatalogPageRequest.of(page, size, "id", "desc", SORT_FIELDS);
        var venueIds = contracts.staffVenues(staffId);
        return venueIds.isEmpty()
                ? Page.empty(pageable)
                : withVenueStats(
                        venueRepository.searchAssigned(
                                venueIds, keyword, status, sportId, pageable));
    }

    @Transactional(readOnly = true)
    public VenueResponse getAssignedVenue(Long staffId, Long venueId) {
        if (!contracts.staffVenues(staffId).contains(venueId)) {
            throw new ForbiddenException("Cơ sở không nằm trong phân công đang hiệu lực.");
        }
        return getVenueById(venueId);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VenueResponse updateFacilities(
            Long venueId, List<String> facilities, Authentication actor) {
        arbitrateDemo();
        Venue venue =
                venueRepository
                        .findForStaffUpdate(venueId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        if (!contracts.venueAllowed(actor, venueId)) {
            throw new ForbiddenException("Bạn không có quyền chỉnh tiện ích tại cơ sở này.");
        }

        var byName = new LinkedHashMap<String, String>();
        for (String facility : facilities) {
            String name = facility.strip();
            byName.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
        }
        String description = venue.getDescription() == null ? "" : venue.getDescription();
        String body = FACILITIES_MARKER.matcher(description).replaceAll("").stripTrailing();
        try {

            String json = JSON.writeValueAsString(byName.values()).replace(">", "\\u003e");
            venue.setDescription(
                    (body.isEmpty() ? "" : body + "\n") + "<!--FACILITIES:" + json + "-->");
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Không thể lưu danh sách tiện ích.", exception);
        }

        venueRepository.flush();
        return toVenueResponse(
                venue, reviewRepository.venueRating(venueId), venueRepository.countCourts(venueId));
    }
}
